package com.dhuers.app.ui.ujing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * U净 吹风机 BLE 客户端（Cypress 20736 协议）。
 *
 * 协议从官方 APK 的 deviceSelector.js / bleTest.js 完整解析，全部是应用层逻辑，
 * 没有 native 加密，可以完整复刻。
 *
 * ── 帧格式 ──────────────────────────────────────────────────────────────
 * 数据包（5 字节头 + 负载）：
 *   [0:2] frameNum  帧号      [2:4] total    总包数
 *   [4:6] seq       包序号    [6:8] len      负载长度
 *   [8:]  payload   负载
 *
 * ACK 包（5 字节）：
 *   hex(frameNum) + hex(total) + hex(xorOfSeq) + hex(sumLen) + ("00"未收齐 / "01"收齐)
 *
 * 异或算法 bitOperation(e, t)：t ^= (1 << e)，e 取 1..7
 *
 * ── 握手 ────────────────────────────────────────────────────────────────
 *   写 APP_DEVICE_DATA: "00010100FFFFFFFF"
 *   → 收 DEVICE_APP_DATA 组包 → 写 ACK("...01")
 *   → 状态 Init→RandomListening→RandomOver→DataListening
 *
 * ── 业务流程 ────────────────────────────────────────────────────────────
 * 关键：指令内容不由客户端构造，而是服务端下发
 *   POST controlBox/devices/commandInfoByType {type, macAddress, deviceIndex}
 *   服务端返回帧数组，客户端组包后逐条写入
 *   设备上报也会回传服务端：POST controlBox/devices/dataReport
 */
class UJingBleClient(private val ctx: Context) {

    companion object {
        /** Cypress 20736 主服务 */
        val SERVICE: UUID = UUID.fromString("6569A8E8-1C4D-A184-5C4B-3D365C6DF1F3")

        /** 设备→App 数据（notify） */
        val DEVICE_APP_DATA: UUID = UUID.fromString("27BF7B55-19B2-44B3-414B-4E37809D959E")

        /** App→设备 数据（write） */
        val APP_DEVICE_DATA: UUID = UUID.fromString("195FB501-E2ED-14B0-984C-041AE69F1A39")

        /** 设备→App ACK（notify） */
        val DEVICE_APP_ACK: UUID = UUID.fromString("239B91E2-66A0-18BF-8D44-05515BC685C4")

        /** App→设备 ACK（write） */
        val APP_DEVICE_ACK: UUID = UUID.fromString("6E2C0961-AB91-2481-BC4E-3D0DB126FDD7")

        /** 读随机数握手包 */
        const val READ_RANDOM = "00010100FFFFFFFF"

        /** 客户端配置描述符（开启 notify 用） */
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private fun hex2(v: Int): String = "%02X".format(v and 0xFF)

        /**
         * 把服务端给的 MAC 规范成带冒号的 Android 格式。
         *
         * 接口里的 macAddress 是 "ECC57F0F1315"（12 位无分隔），
         * 而 getRemoteDevice() 只认 "EC:C5:7F:0F:13:15"，
         * 不转换会抛 "is not a valid Bluetooth address"。
         */
        fun normalizeMac(mac: String): String {
            val clean = mac.replace(":", "").replace("-", "").uppercase()
            if (clean.length != 12) return mac.uppercase()
            return (0 until 6).joinToString(":") { i ->
                clean.substring(i * 2, i * 2 + 2)
            }
        }

        /** 官方 bitOperation：(e, t) → t ^= (1 << e)，e 取 1..7 */
        fun bitOp(e: Int, t: Int): Int = when (e) {
            1 -> t xor 2
            2 -> t xor 4
            3 -> t xor 8
            4 -> t xor 16
            5 -> t xor 32
            6 -> t xor 64
            7 -> t xor 128
            else -> t
        }

        /**
         * 组装 ACK 帧（对应官方 createAckFrame）。
         *
         * @param packages 已收到的分包，每项 (frameNum, total, seq, len)
         */
        fun buildAck(packages: List<Pkg>): String {
            var frameNum = 0
            var total = 0
            var xorSeq = 0
            var sumLen = 0
            packages.forEach { p ->
                frameNum = p.frameNum
                total = p.total
                xorSeq = bitOp(p.seq, xorSeq)
                sumLen += p.len
            }
            // ★ 官方语义：没收齐 → "01"，收齐 → "00"
            //
            //   createAckFrame 原文：
            //     var s = "00";
            //     e.length < n && (s = "01");     // n = packageTotal
            //     return ... + s
            //
            //   原来写反了（`size < total → "00"`）。
            //   因为当前只在收齐后才调 buildAck，碰巧输出都是 "01" 没暴露，
            //   但语义错着，一旦将来做「部分收齐也回 ACK」就会给设备错误信号。
            val finish = if (packages.size < total) "01" else "00"
            return hex2(frameNum) + hex2(total) + hex2(xorSeq) + hex2(sumLen) + finish
        }

        /** 解析一条原始通知数据。头部不完整时返回 null。 */
        fun parse(raw: ByteArray): Pkg? {
            if (raw.size < 8) return null
            val frameNum = raw[0].toInt() and 0xFF
            val total = raw[1].toInt() and 0xFF
            val seq = raw[2].toInt() and 0xFF
            var len = raw[3].toInt() and 0xFF
            // 实测机柜回的 DATA（如 0001010018ADEADF531F770A）第 4 字节是 0，
            // 长度在下一个字节上（0x18）；这里兜底，否则上报给服务端是 0 字节，
            // 服务端就认为「设备没应答」，commandInfoByType 一直回 data:null。
            if (len == 0 && raw.size > 5) {
                len = (raw[4].toInt() and 0xFF).takeIf { it in 1..(raw.size - 4) }
                    ?: (raw.size - 4)
            }
            val payload = raw.copyOfRange(4, raw.size)
            return Pkg(frameNum, total, seq, len, payload)
        }

        /** 一条分包。 */
        data class Pkg(
            val frameNum: Int,
            val total: Int,
            val seq: Int,
            val len: Int,
            val payload: ByteArray,
        ) {
            val payloadHex: String get() = payload.joinToString("") { "%02X".format(it) }
            override fun equals(other: Any?) = other is Pkg &&
                frameNum == other.frameNum && total == other.total &&
                seq == other.seq && len == other.len
            override fun hashCode() = (frameNum * 31 + total) * 31 + seq
        }
    }

    /** 连接状态回调给上层。 */
    enum class State { IDLE, SCANNING, CONNECTING, CONNECTED, HANDSHAKING, READY, FAILED }

    var onState: ((State, String) -> Unit)? = null
    var onPackets: ((List<Pkg>) -> Unit)? = null
    var onRawLog: ((String) -> Unit)? = null

    /**
     * 收到完整一组分包时的回调（在回 ACK **之前**触发）。
     *
     * ★ 顺序很重要：官方是先 dataReport 上报服务端，再回 ACK。
     *   这里用 suspend 回调让调用方能等上报完成再继续，
     *   避免 ACK 先到、服务端还在等 dataReport 的竞态。
     */
    var onPacketsBeforeAck: (suspend (List<Pkg>) -> Unit)? = null

    private var adapter: BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var gatt: BluetoothGatt? = null

    /** 收到的分包缓冲（按 seq 排序后判断是否收齐）。 */
    private val packets = ConcurrentLinkedQueue<Pkg>()

    /** 等 ACK 用：每次组包结束后完成一次。 */
    private var ackWaiter: CompletableDeferred<List<Pkg>>? = null

    fun isReady(): Pair<Boolean, String> {
        val a = adapter ?: return false to "设备不支持蓝牙"
        if (!a.isEnabled) return false to "蓝牙未打开"
        return true to ""
    }

    // ── 扫描 ──────────────────────────────────────────────────────────────

    private var scanCb: ScanCallback? = null

    /** 扫描并返回按 MAC 匹配到的设备；10 秒超时，与官方一致。 */
    @SuppressLint("MissingPermission")
    suspend fun scanFor(mac: String, timeoutMs: Long = 10_000): ScanResult? {
        val a = adapter ?: return null
        val scanner = a.bluetoothLeScanner ?: return null
        // 服务端给 12 位无分隔，Android 给带冒号，统一去掉分隔符再比
        val want = mac.replace(":", "").replace("-", "").uppercase()
        onState?.invoke(State.SCANNING, "正在搜索 $want")

        var hit: ScanResult? = null
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                val r = result ?: return
                val addr = r.device?.address?.replace(":", "")?.uppercase() ?: return
                if (hit == null && addr == want) hit = r
            }
            override fun onBatchScanResults(results: MutableList<ScanResult>?) {
                results?.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
            }
        }
        scanCb = cb
        return try {
            scanner.startScan(emptyList<ScanFilter>(), ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline && hit == null) delay(120)
            hit
        } finally {
            runCatching { scanner.stopScan(cb) }
            scanCb = null
        }
    }

    // ── 连接 ──────────────────────────────────────────────────────────────

    /** 连接并完成握手。成功后状态为 READY。 */
    @SuppressLint("MissingPermission")
    suspend fun connectAndHandshake(mac: String, timeoutMs: Long = 20_000): Boolean {
        val a = adapter ?: run { fail("无蓝牙适配器"); return false }
        // getRemoteDevice 只认带冒号的格式，服务端给的是 12 位无分隔
        val prettyMac = normalizeMac(mac)
        val target = runCatching { a.getRemoteDevice(prettyMac) }.getOrElse {
            fail("MAC 格式无效：$mac → $prettyMac"); return false
        }
        val ready = CompletableDeferred<Boolean>()
        val writable = CompletableDeferred<BluetoothGattCharacteristic>()
        // ★ 两个 notify 描述符都写完才置位 —— 不等就发握手，设备说什么都收不到
        val notifyReady = CompletableDeferred<Boolean>()
        var notifyCount = 0
        var notifyNeed = 0

        onState?.invoke(State.CONNECTING, "正在连接 $prettyMac")

        val cb = object : BluetoothGattCallback() {
            @SuppressLint("MissingPermission")
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    onRawLog?.invoke("已连接，发现服务…")
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    onRawLog?.invoke("连接断开 status=$status")
                    if (!ready.isCompleted) ready.complete(false)
                    if (!notifyReady.isCompleted) notifyReady.complete(false)
                }
            }

            @SuppressLint("MissingPermission")
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                val svc = g.getService(SERVICE)
                if (svc == null) {
                    onRawLog?.invoke("未找到服务 $SERVICE")
                    ready.complete(false); return
                }
                val devData = svc.getCharacteristic(DEVICE_APP_DATA)
                val devAck = svc.getCharacteristic(DEVICE_APP_ACK)
                val appData = svc.getCharacteristic(APP_DEVICE_DATA)
                val appAck = svc.getCharacteristic(APP_DEVICE_ACK)
                onRawLog?.invoke(
                    "特征值：读data=" + (devData != null) + " 读ack=" + (devAck != null) +
                        " 写data=" + (appData != null) + " 写ack=" + (appAck != null)
                )

                val targets = listOf(devData, devAck).filterNotNull()
                notifyNeed = targets.size
                if (notifyNeed == 0) {
                    onRawLog?.invoke("没有可用的 notify 特征值")
                    ready.complete(false); return
                }
                targets.forEach { ch ->
                    runCatching {
                        g.setCharacteristicNotification(ch, true)
                        val d = ch.getDescriptor(CCCD)
                        if (d == null) {
                            onRawLog?.invoke(ch.uuid.toString().take(8) + " 缺少 CCCD")
                            notifyCount++
                            return@runCatching
                        }
                        if (Build.VERSION.SDK_INT >= 33) {
                            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        } else {
                            @Suppress("DEPRECATION")
                            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            g.writeDescriptor(d)
                        }
                        onRawLog?.invoke("正在开启 notify " + ch.uuid.toString().take(8) + "…")
                    }.onFailure { onRawLog?.invoke("开 notify 异常：" + it.message) }
                }

                if (appData != null) writable.complete(appData) else ready.complete(false)
            }

            /** 每个 notify 描述符写完回调一次，全部完成才放行 */
            override fun onDescriptorWrite(
                g: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                notifyCount++
                onRawLog?.invoke("notify 描述符 status=" + status + " (" + notifyCount + "/" + notifyNeed + ")")
                if (notifyCount >= notifyNeed && !notifyReady.isCompleted) {
                    notifyReady.complete(status == BluetoothGatt.GATT_SUCCESS)
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                ch: BluetoothGattCharacteristic,
            ) {
                handleNotify(ch.uuid, ch.value ?: return)
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                ch: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                handleNotify(ch.uuid, value)
            }
        }

        gatt = if (Build.VERSION.SDK_INT >= 23) {
            target.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE)
        } else {
            target.connectGatt(ctx, false, cb)
        }
        if (gatt == null) { fail("connectGatt 返回空"); return false }

        val appData = try {
            withTimeout(timeoutMs) { writable.await() }
        } catch (e: TimeoutCancellationException) {
            fail("连接或发现服务超时"); return false
        }

        // ★ 关键：等 notify 真正开启再发握手
        val notifyOk = try {
            withTimeout(4000) { notifyReady.await() }
        } catch (e: TimeoutCancellationException) {
            onRawLog?.invoke("等 notify 就绪超时，仍尝试握手")
            false
        }
        onRawLog?.invoke(if (notifyOk) "notify 已就绪，可以发指令" else "notify 未确认就绪")
        delay(200)

        onState?.invoke(State.HANDSHAKING, "正在握手…")

        // 握手最多试 3 次，每次等 2.5 秒 —— 设备偶尔漏第一个包
        var handshakeOk = false
        var attempt = 0
        while (!handshakeOk && attempt < 3) {
            attempt++
            write(appData, hexToBytes(READ_RANDOM))
            onRawLog?.invoke("发送握手包（第 " + attempt + " 次）" + READ_RANDOM)
            handshakeOk = try {
                withTimeout(2500) { waitPackets() }
                true
            } catch (e: TimeoutCancellationException) {
                onRawLog?.invoke("  2.5 秒无响应")
                false
            }
        }

        if (!handshakeOk) {
            fail("握手无响应"); return false
        }
        onState?.invoke(State.READY, "已就绪")
        return true
    }

    /** 等待一批分包收齐（由 handleNotify 触发）。 */
    private suspend fun waitPackets(): List<Pkg> {
        val d = CompletableDeferred<List<Pkg>>()
        ackWaiter = d
        return d.await()
    }

    @SuppressLint("MissingPermission")
    private fun handleNotify(uuid: UUID?, value: ByteArray) {
        val hex = value.joinToString("") { "%02X".format(it) }
        onRawLog?.invoke("${if (uuid == DEVICE_APP_ACK) "ACK" else "DATA"} ← $hex")

        if (uuid == DEVICE_APP_ACK) return   // ACK 通道只记录，不参与组包

        val pkg = parse(value) ?: run {
            onRawLog?.invoke("头部不完整，忽略")
            return
        }
        packets.add(pkg)

        // 收齐判断：同 frameNum 下数量达到 total
        val group = packets.filter { it.frameNum == pkg.frameNum }.sortedBy { it.seq }
        if (group.size >= pkg.total && pkg.total > 0) {
            packets.removeAll { it.frameNum == pkg.frameNum }

            // ★ 先上报服务端，再回 ACK —— 顺序不能反。
            //
            //   官方 bleTest.js：
            //     K(O)              → POST dataReport
            //     createAckFrame(O) → 组 ACK
            //     C(device, ack)    → 写回设备
            //
            //   服务端要先收到 dataReport，才认为设备应答过；
            //   否则 startWash 永远返回 data:null（付了钱但不启动）。
            val report = onPacketsBeforeAck
            if (report != null) {
                runCatching {
                    kotlinx.coroutines.runBlocking { report(group) }
                }.onFailure {
                    onRawLog?.invoke("dataReport 失败：${it.javaClass.simpleName}")
                }
            }

            // 回 ACK
            val ackHex = buildAck(group)
            runCatching {
                gatt?.getService(SERVICE)?.getCharacteristic(APP_DEVICE_ACK)?.let { ch ->
                    write(ch, hexToBytes(ackHex))
                    onRawLog?.invoke("ACK → $ackHex")
                }
            }
            onPackets?.invoke(group)
            ackWaiter?.let { if (!it.isCompleted) it.complete(group) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun write(ch: BluetoothGattCharacteristic, data: ByteArray) {
        gatt?.let { g ->
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            } else {
                @Suppress("DEPRECATION")
                ch.value = data
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
        }
    }

    /** 按服务端下发的帧数组逐条写入，并等设备 ACK。 */
    @SuppressLint("MissingPermission")
    suspend fun sendFrames(frames: List<String>, timeoutMs: Long = 8000): Boolean {
        val ch = gatt?.getService(SERVICE)?.getCharacteristic(APP_DEVICE_DATA) ?: return false
        var ok = false
        frames.forEach { hex ->
            write(ch, hexToBytes(hex))
            onRawLog?.invoke("DATA → $hex")
            delay(120)
        }
        ok = try {
            withTimeout(timeoutMs) { waitPackets() }
            true
        } catch (e: TimeoutCancellationException) {
            false
        }
        return ok
    }

    @SuppressLint("MissingPermission")
    fun close() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        packets.clear()
        ackWaiter = null
        onState?.invoke(State.IDLE, "已断开")
    }

    private fun fail(msg: String) {
        onState?.invoke(State.FAILED, msg)
        close()
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        return ByteArray(clean.length / 2) {
            ((Character.digit(clean[it * 2], 16) shl 4) +
                Character.digit(clean[it * 2 + 1], 16)).toByte()
        }
    }
}
