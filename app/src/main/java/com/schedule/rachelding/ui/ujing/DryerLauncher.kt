package com.schedule.rachelding.ui.ujing

import android.content.Context
import com.schedule.rachelding.data.ujing.UJingApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 吹风机启动编排器。
 *
 * 完整链路（按官方 orderDetail.js 的顺序）：
 *
 *   ① 扫码 → hubDeviceId + macAddress
 *   ② 建单 controlBox/orders/create → orderId
 *   ③ 付款 payment/arguments → orderInfo → 支付宝
 *   ④ **BLE 连接 + 握手**（关键：设备要在服务端看来“在线”）
 *   ⑤ POST controlBox/devices/startWash {macAddress, deviceIndex, orderId}
 *        → 服务端下发 orderCommand / washCommand 两个指令帧
 *   ⑥ 把帧写入 APP_DEVICE_DATA，等设备 ACK
 *   ⑦ 保持连接若干秒，等机器真正转起来
 *
 * ★ 为什么必须第 ④ 步在 ⑤ 之前：
 *   实测密码：只调 startWash 不连 BLE，返回
 *   {"code":0,"data":{"orderCommand":{"data":null},"washCommand":{"data":null}}}
 *   —— 接口成功但指令为空，因为服务端通过 MQTT 看不到设备在线。
 *   只有蓝牙真连上、握手完成后，服务端才肯生成指令。
 */
class DryerLauncher(
    private val ctx: Context,
    private val api: UJingApi,
    private val token: String,
) {

    /** 进度回调，UI 直接展示。 */
    var onProgress: ((String) -> Unit)? = null

    private var client: UJingBleClient? = null

    /**
     * 帧序号计数器。
     *
     * 官方 bleTest.js 里是 `v`：每发一轮帧 ++v，到 255 归零。
     * 设备按这个序号判断是不是新帧，固定值会被当重复帧丢弃。
     */
    private var frameNum = 0

    /** 取下一个帧号并自增。 */
    private fun nextFrameNum(): Int {
        val v = frameNum
        frameNum = (frameNum + 1) and 0xFF   // 255 之后归零
        return v
    }

    /**
     * 执行启动。
     *
     * @param mac 机柜蓝牙 MAC（/info 的 macAddress，如 ECC57F0F1315）
     * @param deviceIndex 1=左机 2=右机
     * @param orderId 已支付的订单号
     * @return 成功与否 + 说明
     */
    suspend fun launch(mac: String, deviceIndex: Int, orderId: String): Pair<Boolean, String> {
        val log = { msg: String -> onProgress?.invoke(msg) }

        // ④ 连接 + 握手
        log("正在连接机柜蓝牙…")
        val ble = UJingBleClient(ctx).also { client = it }
        ble.onRawLog = { line -> log("  $line") }
        ble.onPackets = { pkgs -> log("  ↳ 收到 ${pkgs.size} 包") }

        // ★ 核心修复：把收到的包上报服务端（对应官方 hairdryerBleReport）。
        //
        //   官方顺序是 dataReport → createAckFrame → 写 ACK。
        //   服务端要先收到 dataReport，才认为「设备真的应答了」，
        //   startWash 才会返回非空的 orderCommand / washCommand。
        //
        //   之前 Tgu 只回 ACK 不上报，服务端一直以为设备没响应，
        //   startWash 返回 data:null，于是「付了钱、连上了、机器不动」。
        ble.onPacketsBeforeAck = { pkgs ->
            // 这个回调在 BLE 线程里同步等结果：必须阻塞到上报完成，
            // 否则 ACK 会先发出去、服务端还在等 dataReport，形成竞态。
            runCatching {
                val reportData = org.json.JSONArray()
                pkgs.forEach { p ->
                    reportData.put(
                        org.json.JSONObject()
                            .put("packagePayload", p.payloadHex)
                            .put("packagePayloadLen", p.len)
                            .put("packageSerialNum", p.seq)
                    )
                }
                val list = (0 until reportData.length()).map { reportData.getJSONObject(it) }
                val r = kotlinx.coroutines.runBlocking {
                    withContext(Dispatchers.IO) { api.dryerDataReport(token, mac, list) }
                }
                log("  上报 ${pkgs.size} 包 → ${if (r.ok) "成功" else "失败(${r.code})"}")
            }.onFailure {
                log("  上报失败：${it.javaClass.simpleName}")
            }
        }

        val found = ble.scanFor(mac, 10_000)
            ?: return false to "扫不到机柜 $mac，请靠近设备后重试"
        log("已扫到 RSSI=${found.rssi}dBm")

        val handshaked = ble.connectAndHandshake(mac)
        if (!handshaked) return false to "蓝牙握手失败"
        log("握手完成")

        // ⑤★ 关键：官方在握手后会先同步「订单状态」和「设备状态」，
        //      设备收到这两条指令并回 ACK 后，服务端才认为设备真正在线。
        //      只握手不查询的话，startWash 会一直返回 {data: null}。
        //
        //      官方 bleTest.js 的完整顺序（从混淆代码还原）：
        //        BLE_RANDOM_OVER       → q("queryOrder")
        //        BLE_ORDER_STATUS_ACK  → q("queryDevice")
        //        BLE_DEVICE_STATUS_ACK → delay(2s) → getSubDeviceStatus
        //                              → startWash({orderId})
        //
        //      我们按同样顺序走，但不依赖事件回调，改为「发指令→等 ACK」同步推进。
        log("同步订单状态…")
        val orderOk = syncByType(ble, mac, deviceIndex, "queryOrderStatus")
        log(if (orderOk) "订单状态已同步" else "订单状态未收到 ACK（继续尝试）")

        log("同步设备状态…")
        val deviceOk = syncByType(ble, mac, deviceIndex, "queryDeviceStatus")
        log(if (deviceOk) "设备状态已同步" else "设备状态未收到 ACK（继续尝试）")

        // 官方这里固定等 2 秒再拉设备详情
        delay(2000)

        // ⑥ 取启动指令
        log("正在获取启动指令…")
        var frames = fetchStartFrames(mac, deviceIndex, orderId)
        // 服务端有时第一次仍是空帧（MQTT 状态还没同步到），重试几次
        var retry = 0
        while (frames.first.isEmpty() && frames.second.isEmpty() && retry < 3) {
            retry++
            log("指令为空，${retry * 2} 秒后重试（$retry/3）…")
            delay(2000)
            // 重试前再同步一次状态，帮助服务端刷新在线标记
            syncByType(ble, mac, deviceIndex, "queryDeviceStatus")
            frames = fetchStartFrames(mac, deviceIndex, orderId)
        }

        if (frames.first.isEmpty() && frames.second.isEmpty()) {
            ble.close()
            return false to "服务端未下发指令（设备可能未在服务端上线）"
        }

        // ⑦ 先写 orderCommand（订单号），再写 washCommand（启动）
        //
        // ★ 原来这里是 okCount > 0 就算成功：只要两组帧里任一组 ACK 过，
        //   就对外报「已启动」，会出现 orderCommand 空、只有 washCommand 过
        //   也算成功的情况 —— 而服务端仍记着设备在跑（订单没绑定上），
        //   用户切到官方 App 就撞「设备已占用」。
        //   两组帧（orderCommand / washCommand）必须都 ACK 成功才算启动成功。
        //   变量名带 frame：上面 `orderOk` 已经是「订单状态查询帧有没有 ACK」的意思，
        //   两者含义不同，不能混用一个名字。
        val orderFrameOk = if (frames.first.isNotEmpty()) {
            log("写入订单指令 ${frames.first.size} 帧…")
            ble.sendFrames(frames.first, 6000)
        } else {
            log("服务端未下发订单指令帧")
            false
        }
        val washFrameOk = if (frames.second.isNotEmpty()) {
            log("写入启动指令 ${frames.second.size} 帧…")
            ble.sendFrames(frames.second, 6000)
        } else {
            log("服务端未下发启动指令帧")
            false
        }

        if (!orderFrameOk || !washFrameOk) {
            ble.close()
            return false to "指令下发不完整（order=$orderFrameOk wash=$washFrameOk），" +
                "设备可能没有启动；可在吹风页「未完成订单」里取消后重试"
        }

        // ⑧ 保持连接，等机器启动
        log("已下发启动指令，保持连接…")
        delay(3000)
        ble.close()
        return true to "已启动，吹风机会在几秒内运行"
    }

    /**
     * 发一条状态查询指令并等设备 ACK。
     *
     * 对应官方 q(type)：POST commandInfoByType 拿帧 → 逐帧写入 APP_DEVICE_DATA。
     * 返回是否收到设备回包（收不到不算致命，继续走后续流程）。
     */
    private suspend fun syncByType(
        ble: UJingBleClient,
        mac: String,
        deviceIndex: Int,
        type: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val r = runCatching {
            api.dryerCommandFrames(token, type, mac, deviceIndex)
        }.getOrNull()
        if (r == null || !r.ok) return@withContext false

        val arr: JSONArray = r.obj?.optJSONArray("data") ?: return@withContext false
        if (arr.length() == 0) return@withContext false

        // commandInfoByType 返回的是包对象数组：
        //   {packageSerialNum, packagePayLength, packagePayload, ...}
        // 官方 B(frameNum, packages) 的组帧规则：
        //   toString16(frameNum) + toString16(packages.length)
        //     + toString16(pkg.packageSerialNum) + toString16(pkg.packagePayLength)
        //     + pkg.packagePayload
        //
        // ★ 同一批的所有包共用**同一个 frameNum**。
        //   原来在循环里调 nextFrameNum()，导致 2 个包拿到 2 个不同的帧号，
        //   设备会把它们当成两批不同的数据，组包永远收不齐 → 不回 ACK
        //   → 服务端认为设备没响应 → startWash 返回 data:null。
        val frames = ArrayList<String>()
        val total = arr.length()
        val frameNum = nextFrameNum()
        for (i in 0 until total) {
            val o = arr.optJSONObject(i) ?: continue
            // seq 必须按数值处理（官方 parseInt 后 toString16）
            val seqNum = o.optInt("packageSerialNum", i + 1)
            // 长度字段官方用 packagePayLength，兜底才看 packageLength
            val lenNum = if (o.has("packagePayLength")) {
                o.optInt("packagePayLength", 0)
            } else {
                o.optInt("packageLength", 0)
            }
            val payload = o.optString("packagePayload")
            if (payload.isBlank()) continue
            frames += buildFrame(frameNum, total, seqNum.toString(), lenNum.toString(), payload)
        }
        if (frames.isEmpty()) return@withContext false

        ble.sendFrames(frames, 6000)
    }

    /**
     * 按官方 B() 的规则组帧：
     *   toString16(frameNum) + toString16(total) + toString16(seq)
     *     + toString16(len) + payload
     *
     * ★ frameNum 必须是**每轮自增**的 1 字节计数（官方 v 从 0 开始，
     *   每发一轮 ++v，到 255 归零）。用固定值会让设备认为是重复帧而丢包。
     */
    private fun buildFrame(
        frameNum: Int,
        total: Int,
        seq: String,
        len: String,
        payload: String,
    ): String {
        fun h2(v: Int) = v.toString(16).padStart(2, '0').uppercase()
        val seqByte = seq.toIntOrNull()?.let { h2(it) }
            ?: seq.padStart(2, '0').uppercase()
        val lenByte = len.toIntOrNull()?.let { h2(it) }
            ?: run {
                // len 可能是十六进制串（"1F"），直接用
                len.padStart(2, '0').uppercase()
            }
        return h2(frameNum) + h2(total) + seqByte + lenByte + payload.uppercase()
    }

    /** 解析 startWash 返回的两个指令帧数组。 */
    private suspend fun fetchStartFrames(
        mac: String,
        deviceIndex: Int,
        orderId: String,
    ): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        val r = runCatching {
            api.dryerStartWash(token, mac, deviceIndex, orderId)
        }.getOrNull() ?: return@withContext emptyList<String>() to emptyList()

        if (!r.ok) return@withContext emptyList<String>() to emptyList()

        val data = r.obj ?: return@withContext emptyList<String>() to emptyList()
        val orderCmd = parseFrameList(data.optJSONObject("orderCommand"))
        val washCmd = parseFrameList(data.optJSONObject("washCommand"))
        orderCmd to washCmd
    }

    /**
     * 从 {"data": [...]} 或 {"data": {"data":[...]}} 里抽帧。
     * 服务端结构不统一，两种都兜。
     */
    private fun parseFrameList(o: JSONObject?): List<String> {
        if (o == null) return emptyList()
        val arr: JSONArray = o.optJSONArray("data")
            ?: o.optJSONObject("data")?.optJSONArray("data")
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            when (val v = arr.opt(i)) {
                is String -> v
                is JSONObject -> v.optString("packagePayload").ifBlank {
                    v.optString("frame").ifBlank { v.optString("value") }
                }
                else -> null
            }?.takeIf { it.isNotBlank() }
        }
    }

    fun cancel() {
        runCatching { client?.close() }
        client = null
    }
}
