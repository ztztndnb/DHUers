package com.dhuers.app.ui.ujing

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dhuers.app.data.ujing.UJingApi
import com.dhuers.app.data.ujing.UJingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** U净 顶部的四个业务栏目 */
enum class UJingTab(val label: String) {
    Water("饮水"),
    Shower("洗浴"),
    Dryer("吹风"),
    Washer("洗衣"),
}

/** 洗浴功能里的一台机器状态 */
data class ShowerInfo(
    val code8: String = "",
    val active: Boolean = false,
    val ttlSeconds: Int = 0,
    val storeId: String = "",
    val storeName: String = "",
    val free: Int = 0,
    val busy: Int = 0,
    val fault: Int = 0,
    val minHours: Int = 1,
    val defaultHours: Int = 2,
    val maxHours: Int = 6,
    val balanceFen: Long = -1L,
)

/** 吹风机左右两机 */
data class DryerUnit(
    val subDeviceId: String,
    val index: Int,
    val name: String,
    val status: Int,
    val orderId: String,
    /** 服务端给的不可用原因，例如「设备正在运行中，请使用其他设备」 */
    val reason: String = "",
) {
    val idle: Boolean get() = status == 1
    val busy: Boolean get() = status == 3

    /**
     * 服务端报「使用中」但没有关联订单 —— 设备侧状态残留。
     *
     * 正常占用时 orderId 必定有值（谁在用）。实测右机长期 status=3 且 orderId=0，
     * 机柜屏幕其实空闲，服务端却记着在用，下单会报 1213。
     * 这是机柜单侧状态没复位，属于设备端问题。
     *
     * ★ 只在「确实能连到设备」（用户就在附近）时才值得提示。
     *   不在现场时用户本来就没法启动，把这标红只会让人以为真有人在用。
     */
    val stuckBusy: Boolean
        get() = status == 3 && (orderId.isBlank() || orderId == "0")

    /**
     * 是否可以点它启动。
     *
     * 判据用 status==1（服务端说空闲）。status==-1 表示这次没查到状态
     * （常见于不在设备附近 / 网络抖动），此时不给点，但也不该标红吓人。
     */
    val canStart: Boolean get() = status == 1
}

/** 吹风机计费档位（priceYuan 单位【元】）。 */
data class DryerModel(
    val id: Int,
    val name: String,
    val minutes: Int,
    val priceYuan: Double,
)

/**
 * 服务端记着的「未完成吹风订单」（`controlBox/orders/running` 数组里的一条）。
 *
 * ★ 为什么需要它：吹风机链路原本没有任何取消/释放调用，
 *   付款后 BLE 没发成功、或人走开让单超时，服务端仍记着这单在跑，
 *   于是设备表现为「使用中」，用户连自己刚下的单都被挡住。
 *   这里把服务端的在途单捞出来，交给用户自己决定要不要取消。
 *
 * 只留界面要用的三样：订单号（取消要用）、状态、下单时间。
 */
data class DryerRunningOrder(
    val orderId: String,
    val statusText: String = "",
    /** 已转成本地时区的下单时间（MM-dd HH:mm）；服务端没给就是空串 */
    val timeText: String = "",
)

/** 店铺小票档位（priceFen 单位【分】）。 */
data class RechargeItem(
    val id: Int,
    val priceFen: Int,
    val giftFen: Int,
) {
    val yuan: String get() = "%.2f".format(priceFen / 100.0)
}

/** 洗衣机套餐 */
data class WasherProgram(
    val id: Long,
    val name: String,
    val basePriceFen: Int,
    val minutes: Int,
    val extraParams: JSONObject,
    /** 标签，例如「3/4桶」「不伤衣物」 */
    val tags: List<String> = emptyList(),
    /** 官方描述文案 */
    val desc: String = "",
    /** 加购项：洗衣液 / 除菌液 */
    val addons: List<WasherAddon> = emptyList(),
    /** 烘干机才有：可选的烘干时长（分钟），价格按每 10 分钟 basePrice 计 */
    val dryOptions: List<Int> = emptyList(),
)

/** 加购项的一个规格（「标准量 ¥1.00」这种） */
data class WasherAddonOption(
    val id: Int,
    val name: String,
    val priceFen: Int,
)

/**
 * 加购项：洗衣液 / 除菌液。
 * [key] 是官方下单体里的字段名（wp_detergentGearId / wp_disinfectantGearId），直接当字段用。
 */
data class WasherAddon(
    val key: String,
    val name: String,
    val options: List<WasherAddonOption>,
    val tags: List<String> = emptyList(),
    val tip: String = "",
)

/** 附近洗衣房卡片上的「洗 闲1/共1」 */
data class WasherStoreTag(val name: String, val idle: Int, val total: Int)

/** 饮水：一个可扫码绑定的设备槽。cd 为空表示这一格还没绑 */
data class WaterSlot(val cd: String = "", val label: String = "")

/** 洗浴：可选浴室。free/total 拿不到时为 -1 */
data class ShowerPlace(val id: String, val name: String, val free: Int = -1, val total: Int = -1)

/** loadShower 的产物 */
private data class ShowerLoad(
    val places: List<ShowerPlace>,
    val chosenId: String,
    val subjectId: Int,
    val info: ShowerInfo,
    /** 接口回执，列表为空时用来在界面上说明原因 */
    val rawCode: Int = 0,
    val rawMessage: String = "",
    val rawKeys: String = "",
)

/** 饮水会话：changeWithScan 的结果，短时间内同一台设备可复用，省一次会话重建 */
private data class WaterSession(
    val cd: String,
    val subjectId: String,
    val forceCard: Boolean,
    /** 记录时刻（SystemClock.elapsedRealtime） */
    val at: Long,
)

/** startWater 的产物：订单号 + 各段耗时，用于状态卡与日志 */
private data class WaterStart(
    val orderId: String,
    val session: WaterSession,
    val switchMs: Long,
    val orderMs: Long,
    val reused: Boolean,
    val subjectName: String,
)

/** 附近洗衣房列表项（stores/near） */
data class WasherStore(
    val id: String,
    val name: String,
    val campus: String,
    val distanceKm: Double,
    val tags: List<WasherStoreTag> = emptyList(),
)

/** 洗衣房里的设备类型（波轮机 / 烘干机 …） */
data class WasherDeviceTag(
    val deviceTypeId: Int,
    val name: String,
    val idle: Int,
    val total: Int,
)

/** 支付参数解析结果 */
private data class PayResult(
    val payInfo: String,
    val payUrl: String,
    val skipPay: Boolean,
    val jumpToQuery: Boolean,
    val channel: String = "",
)

/** 进店一次拿齐：设备类型 / 提示 / 套餐 / 等位 / 筒自洁 */
private data class StoreLoadResult(
    val deviceTags: List<WasherDeviceTag>,
    val notice: String,
    val programs: List<WasherProgram>,
    val waitMinutes: Int,
    val selfCleanId: Int,
)

/** 正在跑的洗衣订单（home/order/lastRunning，Quickwindow 那张卡的数据源） */
data class WasherRunning(
    val orderId: Long,
    val status: String,
    val statusRemark: String,
    /** 秒 */
    val remainTime: Int,
    /** 1 = 已支付 */
    val payFlag: Int,
    val workModel: String,
    val deviceNo: String,
    val storeName: String,
    val deviceTypeName: String,
    /** 本单金额（元）；服务端没给就是 null，界面上不显示价格 */
    val payPrice: Double? = null,
)

/** 进店后的详情（store/info） */
data class WasherStoreDetail(
    val id: String,
    val name: String,
    val campus: String = "",
    val deviceTags: List<WasherDeviceTag> = emptyList(),
    val notice: String = "",
)

data class UJingUiState(
    val tab: UJingTab = UJingTab.Water,

    // ── 登录 ──
    val loggedIn: Boolean = false,
    val nick: String = "",
    val mobile: String = "",
    val college: String = "",
    val subjectId: Int = UJingApi.DEFAULT_SUBJECT_ID,
    val balanceFen: Long = -1L,

    val loginDialog: Boolean = false,
    val loginPhone: String = "",
    val loginCaptcha: String = "",
    val captchaCountdown: Int = 0,
    val loginBusy: Boolean = false,
    val loginError: String? = null,

    // ── 饮水 ──
    val waterBusy: Boolean = false,
    val waterOrderId: String = "",
    val waterStatusText: String = "",
    val waterResultText: String = "",
    val waterSelectedCd: String = "",
    /** 饮水：两个可扫码绑定的设备槽（默认空，扫哪台绑哪台） */
    val waterSlots: List<WaterSlot> = listOf(WaterSlot(), WaterSlot()),
    /** 洗浴：可选的浴室列表 */
    val showerPlaces: List<ShowerPlace> = emptyList(),
    /** 洗浴：当前选中的浴室 id（持久化） */
    val showerStoreId: String = "",
    /**
     * 洗浴真正能列出浴室的服务主体。
     *
     * 账号里存的那个不一定对：实测 45269 返回 stores:[]，而 38057 有十几家。
     * 所以这里单独记一个「试出来能用」的值，取码/激活都用它。
     */
    val showerSubjectId: Int = 0,
    /** 取水链路耗时回执：切主体 / 下单 / 首个状态，各多少毫秒 */
    val waterTiming: String = "",

    // ── 洗浴 ──
    val shower: ShowerInfo = ShowerInfo(),
    val showerBusy: Boolean = false,

    // ── 吹风 ──
    val dryers: List<DryerUnit> = emptyList(),
    val dryerBusy: Boolean = false,
    /** 待支付的支付宝 orderInfo 签名串；非空时 UI 层拉起支付宝 */
    val dryerPayOrderInfo: String = "",
    /** 本次要启动哪台（subDeviceId），付款后据此决定 deviceIndex */
    val dryerPendingSubId: String = "",
    /** 启动过程的实时日志 */
    val dryerLaunchLog: String = "",
    /** 当前机柜 hubDeviceId：扫码后是扫出来的真实值，未扫码时是默认值 */
    /** 吹风机机柜：默认空，扫码绑定后才有值（左右机共用同一个码） */
    val dryerHubId: String = "",
    /** 当前机柜的蓝牙 MAC（来自 /info 的 macAddress），BLE 扫描时用来匹配 */
    val dryerMac: String = "",
    /** 最近一次 BLE 扫描的可读结果，调试与现场验证用 */
    val bleScanResult: String = "",
    /** BLE 连接状态文案 */
    val bleState: String = "",
    /** BLE 交互原始日志（现场排查用） */
    val bleLog: String = "",
    val dryerOrderId: String = "",
    val dryerModels: List<DryerModel> = emptyList(),
    val dryerModelsBusy: Boolean = false,
    /** 当前档位弹窗对应的子设备 ID；空串表示不显示弹窗 */
    val dryerModelsFor: String = "",
    /** 服务端记着的未完成吹风订单明细（进吹风页时查一次） */
    val dryerRunning: List<DryerRunningOrder> = emptyList(),
    /** 未完成吹风订单条数；> 0 时吹风页顶部出现提示条 */
    val dryerLeftover: Int = 0,

    // ── 充值（店铺小票）──
    val rechargeDialog: Boolean = false,
    val rechargeItems: List<RechargeItem> = emptyList(),
    val rechargeBusy: Boolean = false,
    val rechargeItemId: Int = 0,
    val rechargePayChannel: String = "alipay",
    /** 下单后服务端返回的支付串/跳转链接 */
    val rechargePayUrl: String = "",
    val rechargeMessage: String? = null,

    // ── 订单页 ──
    /** 订单页是否打开 */
    val ordersOpen: Boolean = false,
    /** 当前查看的业务 */
    val ordersTab: UJingTab = UJingTab.Water,
    val orders: List<UJingOrder> = emptyList(),
    val ordersBusy: Boolean = false,
    val ordersError: String? = null,
    /** 是否已经加载过一次（区分「加载中」与「确实没有记录」） */
    val ordersLoaded: Boolean = false,

    // ── 充值账单 ──
    val bills: List<RechargeBill> = emptyList(),
    val billsBusy: Boolean = false,
    val billsLoaded: Boolean = false,
    /** 余额刷新中的转圈状态 */
    val balanceRefreshing: Boolean = false,

    // ── 洗衣 ──
    val washerDeviceId: String = "",
    val washerStoreId: String = "",
    val washerDeviceTypeId: Int = 0,
    val washerEnabled: Boolean = false,
    val washerReason: String = "",
    val washerPrograms: List<WasherProgram> = emptyList(),
    val washerBusy: Boolean = false,
    val washerOrderId: String = "",

    // ── 附近洗衣房：按定位拉店铺，进店看套餐与加购 ──
    val washerStores: List<WasherStore> = emptyList(),
    val washerStoresBusy: Boolean = false,
    val washerStoresLoaded: Boolean = false,
    val washerStoreOpen: Boolean = false,
    val washerStore: WasherStoreDetail? = null,
    /** 当前选中的设备类型（波轮机=1） */
    val washerDeviceTypeIdSel: Int = 0,
    /** 当前选中的套餐 workModelId */
    val washerSelProgram: Long = 0,
    /** 加购 key → 规格 id；不在表里或 0 表示不加 */
    val washerSelAddons: Map<String, Int> = emptyMap(),
    /** 店铺等位时间（分钟，来自 devices/reserve 的 waitTime） */
    val washerWaitMinutes: Int = 0,
    /** 筒自洁（feature.selfCleanId） */
    val washerSelfCleanOn: Boolean = false,
    val washerSelfCleanId: Int = 0,
    /** 烘干时长（分钟）；0 表示不烘 */
    val washerDryMinutes: Int = 0,
    val washerDryOptions: List<Int> = emptyList(),
    /** 当前在跑的订单 */
    val washerRunning: WasherRunning? = null,
    val washerRunningBusy: Boolean = false,
    /** 洗衣订单页 */
    val washerOrderOpen: Boolean = false,
    /** 待拉起支付宝的签名串（非空时 UI 立刻拉起收银台） */
    val washerPayOrderInfo: String = "",
    /** 待打开的支付链接（alipayF2F 返回的是 alipays:// 授权页，不是 SDK 签名串） */
    val washerPayUrl: String = "",
    /** 这次支付用的渠道（回执要用） */
    val washerPayChannel: String = "",
    val washerPayOrderId: String = "",
    /** 订单页选中的支付方式：alipay（支付宝）/ ticket（店铺小票余额） */
    val washerPayMethod: String = "alipay",
    /** 附近列表翻页 */
    val washerStoresPage: Int = 1,
    val washerStoresMore: Boolean = true,
    val washerStoresLoadingMore: Boolean = false,
    /** 收藏的洗衣房（storeId） */
    val washerFavs: Set<String> = emptySet(),
    /** 正在定位（融合定位要等几秒，界面要说话） */
    val washerLocating: Boolean = false,
    /** 楼栋筛选（店名前两个字的楼栋名）；空串 = 全部 */
    val washerStoreFilter: String = "",
    /** 附近列表是否展开（默认只显示三家） */
    val washerStoresExpanded: Boolean = false,
    /** 最近一次定位距今多久（毫秒）；-1 表示不知道 */
    val washerLocationAgeMs: Long = -1,
    /** 最近一次用于查询的坐标（仅用于界面核对） */
    val washerLat: Double = 0.0,
    val washerLon: Double = 0.0,
    /** 最近一次定位的水平精度（米）；-1 未知 */
    val washerLocationAccuracyM: Float = -1f,

    // ── 扫码 ──
    /** 当前哪个栏目请求了扫码；null 表示无请求。由 UI 消费后调用 consumeScan 清空 */
    val scanFor: UJingTab? = null,
    /** 为 true 时，饮水扫码成功后直接启动取水而不绑定槽位 */
    val scanWaterDirectStart: Boolean = false,

    // ── 通用提示 ──
    val message: String? = null,
    val busy: Boolean = false,
)

/**
 * U净 四业务的状态中枢。
 *
 * 所有网络调用都在 IO 线程，异常统一转成可读文案塞进 message，
 * 避免把 okhttp 的堆栈直接抛给界面。
 */
class UJingViewModel(
    private val store: UJingStore,
    private val api: UJingApi = UJingApi(),
) : ViewModel() {

    private val _state = MutableStateFlow(UJingUiState())
    val state: StateFlow<UJingUiState> = _state.asStateFlow()

    private var token: String = ""

    /** 上次 changeWithScan 的会话，同一台设备短时间内复用 */
    private var waterSession: WaterSession? = null

    /** 吹风状态轻量刷新的在途 Job：轮询与手动刷新撞车时只跑一个 */
    private var dryerStatusJob: Job? = null

    /** 当前用户未完成的吹风订单（来自 controlBox/orders/running） */
    private var runningDryerOrders: List<DryerRunningOrder> = emptyList()

    companion object {
        private const val TAG_WATER = "UJingWater"
        private const val TAG_STORES = "UJingStores"
        /** 会话复用窗口：同设备 10 分钟内不再重复切主体 */
        private const val WATER_SESSION_TTL_MS = 10 * 60_000L
        /** 洗衣房列表缓存有效期：这段时间内进来直接吃缓存，不发请求 */
        private const val STORES_CACHE_TTL_MS = 30 * 60_000L
    }

    init {
        viewModelScope.launch {
            val acc = store.current()
            token = acc.token
            _state.update {
                it.copy(
                    washerFavs = store.favs(),
                    loggedIn = acc.loggedIn,
                    nick = acc.nick,
                    mobile = acc.mobile,
                    college = acc.college,
                    subjectId = acc.serviceSubjectId,
                    balanceFen = acc.balanceFen,
                )
            }
            loadBindings()
            if (acc.loggedIn) refreshBalance()
        }
    }

    // ── 通用 ──────────────────────────────────────────────────────────────

    fun selectTab(tab: UJingTab) {
        if (_state.value.tab == tab) return
        _state.update { it.copy(tab = tab, message = null) }
        when (tab) {
            UJingTab.Water -> if (_state.value.loggedIn) Unit
            UJingTab.Shower -> if (_state.value.loggedIn) loadShower()
            UJingTab.Dryer -> if (_state.value.loggedIn) {
                // ★ 进吹风页除了拉设备列表，还要查一次「服务端记着的未完成订单」：
                //   上次没发成功的单会一直占着设备，用户站在机器旁只会看到「使用中」。
                loadDryers()
                checkRunningDryerOrders()
            }
            UJingTab.Washer -> Unit
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    // ── 扫码 ──────────────────────────────────────────────────────────────

    /** UI 请求扫码（饮水绑定 / 吹风 / 洗衣都要，洗浴不需要） */
    fun requestScan(tab: UJingTab) {
        if (!_state.value.loggedIn) {
            _state.update { it.copy(loginDialog = true) }
            return
        }
        _state.update { it.copy(scanFor = tab, scanWaterDirectStart = false, message = null) }
    }

    /** 饮水机右上角「扫码取水」：扫码后直接启动该台饮水机取水，不占用/覆盖绑定槽位 */
    fun requestWaterDirectScan() {
        if (!_state.value.loggedIn) {
            _state.update { it.copy(loginDialog = true) }
            return
        }
        _state.update { it.copy(scanFor = UJingTab.Water, scanWaterDirectStart = true, message = null) }
    }

    /** UI 已处理完扫码（无论成功失败）后调用，避免重复触发 */
    fun consumeScan() = _state.update { it.copy(scanFor = null, scanWaterDirectStart = false) }

    /**
     * 扫码结果分发。
     *
     * 三个业务对二维码的期望格式不同：
     *   - 饮水：内容是 query 串（?cd=<设备码>&moduleId=7），也可能是纯设备码
     *   - 吹风：机柜或子设备编号
     *   - 洗衣：整段二维码原文交给 scanWasherCode 解析
     */
    fun onScanResult(raw: String) {
        val text = raw.trim()
        val tab = _state.value.scanFor
        val directWater = _state.value.scanWaterDirectStart
        _state.update { it.copy(scanFor = null, scanWaterDirectStart = false) }
        if (text.isBlank()) return

        when (tab) {
            UJingTab.Water -> {
                val parsed = parseWaterQr(text)
                if (parsed == null) {
                    if (_state.value.message.isNullOrBlank()) {
                        _state.update { it.copy(message = "这不是饮水机二维码") }
                    }
                } else if (directWater) {
                    startWater(parsed.first)
                } else {
                    bindWaterDevice(parsed.first)
                }
            }
            UJingTab.Dryer -> dryerScan(text)
            UJingTab.Washer -> washerScan(text)
            UJingTab.Shower -> Unit
            null -> Unit
        }
    }

    /**
     * 吹风机扫码。
     *
     * 官方 home.js 的 dealScanQrcode 就是把这个动作交给服务端：
     *   controlBoxScanCode({qrCode: 扫到的整条字符串})
     *   只有 createOrderEnabled === true 才继续，否则 toast reason 原文。
     *
     * 所以客户端不需要猜二维码格式 —— 是 URL 还是纯码，
     * 服务端自己会翻译成真实的 hubDeviceId。
     * 这样扫任何一个 U净 吹风机都能用，不限于某台固定设备。
     *
     * 实测二维码形如：
     *   http://q.ujing.com.cn/6d/index.html?cd=<设备码>
     * 返回：
     *   {deviceId:"3fbf9e3516f519c32d81271621d4aab6", createOrderEnabled:true, status:0, reason:""}
     */
    private fun dryerScan(raw: String) {
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(dryerBusy = true, message = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val r = api.dryerScan(token, raw)
                    if (!r.ok) throw IllegalStateException(r.message.ifBlank { "扫码失败（${r.code}）" })
                    r.obj ?: throw IllegalStateException("未识别到吹风机")
                }
            }.onSuccess { o ->
                // ★ 唯一判定条件：createOrderEnabled。不是看 status。
                val enabled = o.optBoolean("createOrderEnabled", false)
                val hub = o.optString("deviceId")
                if (!enabled) {
                    val reason = o.optString("reason").ifBlank { "该设备暂不可用" }
                    _state.update { it.copy(dryerBusy = false, message = reason) }
                    return@onSuccess
                }
                if (hub.isBlank()) {
                    _state.update { it.copy(dryerBusy = false, message = "这是洗衣机或其他设备，不是吹风机") }
                    return@onSuccess
                }
                _state.update {
                    it.copy(
                        message = "已识别设备 ${hub.takeLast(6)}",
                        dryerModelsFor = "",
                        dryerModels = emptyList(),
                    )
                }
                // 用扫出来的真实 hubDeviceId 拉这台机柜的全部子设备
                loadDryers(hub)
            }.onFailure { fail(it) }
        }
    }

    /**
     * 解析饮水机二维码。
     *
     * 交接报告 4.1：二维码解出来是 query 串而非 URL，形如 "?cd=<32位>&moduleId=7"。
     * 三道校验：
     *   含 "ka" → 水卡模块，提示去绑定
     *   不含 "cd" → 设备未开通
     *   cd 全 0 → 已解绑
     */
    private fun parseWaterQr(raw: String): Pair<String, String>? {
        if (raw.contains("ka", ignoreCase = true) && !raw.contains("cd=", ignoreCase = true)) {
            _state.update { it.copy(message = "请到水卡管理模块完成绑定") }
            return null
        }
        val map = mutableMapOf<String, String>()
        val q = if (raw.contains("?")) raw.substringAfter("?") else raw
        q.split("&").forEach { seg ->
            val kv = seg.split("=")
            if (kv.size >= 2) map[kv[0]] = kv[1]
        }
        val cd = map["cd"] ?: raw.takeIf { it.length >= 20 && it.all(Char::isLetterOrDigit) }
        if (cd.isNullOrBlank()) {
            _state.update { it.copy(message = "此设备暂未开通，请联系商家") }
            return null
        }
        if (cd.all { it == '0' }) {
            _state.update { it.copy(message = "此设备已解绑，请先在官方 App 绑定") }
            return null
        }
        return cd to (map["moduleId"] ?: "7")
    }

    private fun fail(e: Throwable) {
        _state.update { it.copy(message = e.message ?: "操作失败", busy = false) }
    }

    // ── 登录 ──────────────────────────────────────────────────────────────

    fun openLogin() = _state.update {
        it.copy(loginDialog = true, loginError = null, loginPhone = it.mobile)
    }

    fun closeLogin() = _state.update {
        it.copy(loginDialog = false, loginError = null, loginCaptcha = "")
    }

    fun setLoginPhone(v: String) = _state.update { it.copy(loginPhone = v.filter(Char::isDigit).take(11)) }
    fun setLoginCaptcha(v: String) = _state.update { it.copy(loginCaptcha = v.filter(Char::isDigit).take(6)) }

    /** 发送验证码，成功后启动 60 秒倒计时 */
    fun sendCaptcha(voice: Boolean = false) {
        val phone = _state.value.loginPhone
        if (phone.length != 11) {
            _state.update { it.copy(loginError = "请输入 11 位手机号") }
            return
        }
        if (_state.value.captchaCountdown > 0) return
        viewModelScope.launch {
            _state.update { it.copy(loginBusy = true, loginError = null) }
            runCatching { withContext(Dispatchers.IO) { api.sendCaptcha(phone, voice) } }
                .onSuccess { r ->
                    if (r.ok) {
                        _state.update { it.copy(loginBusy = false, captchaCountdown = 60) }
                        startCountdown()
                    } else {
                        _state.update { it.copy(loginBusy = false, loginError = captchaError(r.code, r.message)) }
                    }
                }
                .onFailure {
                    _state.update { it.copy(loginBusy = false, loginError = it.message ?: "发送失败") }
                }
        }
    }

    private fun startCountdown() {
        viewModelScope.launch {
            while (_state.value.captchaCountdown > 0) {
                delay(1000)
                _state.update { it.copy(captchaCountdown = (it.captchaCountdown - 1).coerceAtLeast(0)) }
            }
        }
    }

    private fun captchaError(code: Int, msg: String): String = when (code) {
        1101 -> "验证码不存在或已过期"
        1102 -> "验证码错误"
        1012 -> "验证码发送太频繁，请稍后再试"
        else -> msg.ifBlank { "登录失败（$code）" }
    }

    fun doLogin() {
        val s = _state.value
        if (s.loginPhone.length != 11) {
            _state.update { it.copy(loginError = "请输入 11 位手机号") }; return
        }
        if (s.loginCaptcha.length < 4) {
            _state.update { it.copy(loginError = "请输入验证码") }; return
        }
        viewModelScope.launch {
            _state.update { it.copy(loginBusy = true, loginError = null) }
            runCatching { withContext(Dispatchers.IO) { api.login(s.loginPhone, s.loginCaptcha) } }
                .onSuccess { r ->
                    val data = r.obj
                    if (r.ok && data != null) {
                        val tk = data.optString("token")
                        if (tk.isBlank()) {
                            _state.update { it.copy(loginBusy = false, loginError = "服务未返回登录凭据") }
                            return@onSuccess
                        }
                        token = tk
                        store.saveLogin(
                            token = tk,
                            mobile = data.optString("mobile", s.loginPhone),
                            nick = data.optString("nickName"),
                            userId = data.optLong("userId", data.optLong("id")),
                            serviceSubjectId = data.optInt("serviceSubjectId", UJingApi.DEFAULT_SUBJECT_ID),
                            college = data.optString("college"),
                        )
                        _state.update {
                            it.copy(
                                loggedIn = true,
                                nick = data.optString("nickName"),
                                mobile = data.optString("mobile", s.loginPhone),
                                college = data.optString("college"),
                                subjectId = data.optInt("serviceSubjectId", UJingApi.DEFAULT_SUBJECT_ID),
                                loginDialog = false,
                                loginBusy = false,
                                loginCaptcha = "",
                                captchaCountdown = 0,
                            )
                        }
                        refreshBalance()
                    } else {
                        _state.update { it.copy(loginBusy = false, loginError = captchaError(r.code, r.message)) }
                    }
                }
                .onFailure {
                    _state.update { it.copy(loginBusy = false, loginError = it.message ?: "登录失败") }
                }
        }
    }

    fun logout() {
        viewModelScope.launch {
            store.logout()
            token = ""
            runningDryerOrders = emptyList()
            _state.update {
                it.copy(
                    loggedIn = false, nick = "", college = "",
                    balanceFen = -1L, dryers = emptyList(),
                    dryerRunning = emptyList(), dryerLeftover = 0,
                    shower = ShowerInfo(), waterOrderId = "",
                    washerDeviceId = "", washerPrograms = emptyList(),
                )
            }
        }
    }

    /**
     * 刷新余额。
     *
     * @param showSpinner 是否在 UI 上显示转圈（账户抽屉里的刷新按钮用 true，
     *                    后台静默刷新用 false）
     *
     * ★ 充值到账是异步的：支付宝返回 9000 只代表「客户端支付成功」，
     *   服务端要等支付平台回调才入账，实测有 2~5 秒延迟。
     *   所以 [waitForRechargeSettle] 会重试几次再取，避免显示旧余额。
     */
    fun refreshBalance(showSpinner: Boolean = false) {
        if (token.isBlank()) return
        viewModelScope.launch {
            if (showSpinner) _state.update { it.copy(balanceRefreshing = true) }
            runCatching { withContext(Dispatchers.IO) { api.balance(token) } }
                .onSuccess { r ->
                    val fen = r.obj?.let { o ->
                        // bill/user/balance 的真实字段（实测）：
                        //   rechargeBalance 充值余额、giftBalance 赠送余额、channelBalance 渠道余额
                        // 都用【分】。早先按 balance/availableBalance/totalBalance 取，全部落空，
                        // 结果余额一直显示 --。这里按实际字段求和。
                        when {
                            o.has("rechargeBalance") || o.has("giftBalance") ->
                                o.optLong("rechargeBalance", 0L) + o.optLong("giftBalance", 0L)
                            o.has("channelBalance") -> o.optLong("channelBalance", -1L)
                            o.has("balance") -> o.optLong("balance", -1L)
                            o.has("availableBalance") -> o.optLong("availableBalance", -1L)
                            o.has("totalBalance") -> o.optLong("totalBalance", -1L)
                            else -> -1L
                        }
                    } ?: -1L
                    if (fen >= 0) {
                        store.saveBalance(fen)
                        _state.update { it.copy(balanceFen = fen) }
                    }
                }
            if (showSpinner) _state.update { it.copy(balanceRefreshing = false) }
        }
    }

    /**
     * 充值成功后等余额真正到账。
     *
     * 服务端入账依赖支付平台回调，客户端 9000 时余额通常还没变。
     * 这里每 1.5 秒取一次，最多 8 次（约 12 秒），
     * 只要比到账前的余额大就立刻停 —— 不做无谓等待。
     */
    private suspend fun waitForRechargeSettle(baselineFen: Long) {
        repeat(8) { attempt ->
            delay(1500)
            val r = runCatching { withContext(Dispatchers.IO) { api.balance(token) } }.getOrNull() ?: return@repeat
            val fen = r.obj?.let { o ->
                o.optLong("rechargeBalance", 0L) + o.optLong("giftBalance", 0L)
            } ?: return@repeat
            if (fen >= 0) {
                store.saveBalance(fen)
                _state.update { it.copy(balanceFen = fen) }
                if (baselineFen >= 0 && fen > baselineFen) {
                    // 到账了，顺手刷一次账单再退出
                    loadBills(silent = true)
                    return
                }
            }
        }
    }

    // ── 饮水 ──────────────────────────────────────────────────────────────

    fun selectWaterDevice(cd: String) {
        _state.update { it.copy(waterSelectedCd = cd) }
        persistBindings()
    }

    /**
     * 扫码后把设备绑到空槽里。
     *
     * 规则：先找空槽；两格都满了就替换掉「当前没被选中」的那格，
     * 避免把用户正在用的那台冲掉。
     */
    fun bindWaterDevice(cd: String, label: String = "") {
        if (cd.isBlank()) return
        val slots = _state.value.waterSlots.toMutableList()
        while (slots.size < 2) slots.add(WaterSlot())
        val chosen = WaterSlot(cd, label.ifBlank { "设备 ${cd.takeLast(4)}" })
        val emptyIdx = slots.indexOfFirst { it.cd.isBlank() }
        if (emptyIdx >= 0) {
            slots[emptyIdx] = chosen
        } else {
            val keepIdx = slots.indexOfFirst { it.cd == _state.value.waterSelectedCd }
            slots[if (keepIdx >= 0) 1 - keepIdx else slots.lastIndex] = chosen
        }
        _state.update {
            it.copy(
                waterSlots = slots,
                waterSelectedCd = cd,
                message = "已绑定 ${chosen.label}",
            )
        }
        persistBindings()
    }

    /** 改名：空串就保留原名，避免用户手抖清空 */
    fun renameWaterSlot(cd: String, label: String) {
        val next = _state.value.waterSlots.map {
            if (it.cd == cd) it.copy(label = label.trim().ifBlank { it.label }) else it
        }
        _state.update { it.copy(waterSlots = next) }
        persistBindings()
    }

    /** 两格换位置（只有两个槽，排序就是交换） */
    fun swapWaterSlots() {
        val slots = _state.value.waterSlots
        if (slots.size < 2) return
        _state.update { it.copy(waterSlots = slots.reversed()) }
        persistBindings()
    }

    fun unbindWaterSlot(cd: String) {
        if (cd.isBlank()) return
        val slots = _state.value.waterSlots.map { if (it.cd == cd) WaterSlot() else it }
        val nextSelected = if (_state.value.waterSelectedCd == cd)
            slots.firstOrNull { it.cd.isNotBlank() }?.cd.orEmpty() else _state.value.waterSelectedCd
        _state.update { it.copy(waterSlots = slots, waterSelectedCd = nextSelected) }
        persistBindings()
    }

    /** 洗浴：切换浴室后重新拉实时空闲 */
    fun selectShowerPlace(id: String) {
        if (id.isBlank() || id == _state.value.showerStoreId) return
        _state.update { it.copy(showerStoreId = id) }
        persistBindings()
        loadShower()
    }

    // ── 本地绑定（饮水两格 / 浴室 / 吹风机柜）────────────────────────────
    private fun loadBindings() {
        val raw = runCatching { store.devicesJson() }.getOrNull().orEmpty()
        if (raw.isBlank()) return
        runCatching {
            val o = JSONObject(raw)
            val arr = o.optJSONArray("water")
            val slots = MutableList(2) { WaterSlot() }
            (0 until (arr?.length() ?: 0)).take(2).forEach { i ->
                val e = arr!!.optJSONObject(i) ?: return@forEach
                slots[i] = WaterSlot(e.optString("cd"), e.optString("label"))
            }
            val savedSel = o.optString("waterSelected")
            val sel = savedSel.ifBlank { slots.firstOrNull { it.cd.isNotBlank() }?.cd.orEmpty() }
            _state.update {
                it.copy(
                    waterSlots = slots,
                    waterSelectedCd = sel,
                    showerStoreId = o.optString("showerStore"),
                    showerSubjectId = o.optInt("showerSubject", 0),
                    dryerHubId = o.optString("dryerHub"),
                )
            }
        }
    }

    private fun persistBindings() {
        runCatching {
            val st = _state.value
            val arr = JSONArray()
            st.waterSlots.forEach { arr.put(JSONObject().put("cd", it.cd).put("label", it.label)) }
            store.saveDevicesJson(
                JSONObject()
                    .put("water", arr)
                    .put("waterSelected", st.waterSelectedCd)
                    .put("showerStore", st.showerStoreId)
                    .put("showerSubject", st.showerSubjectId)
                    .put("dryerHub", st.dryerHubId)
                    .toString(),
            )
        }
    }

    /**
     * 启动饮水设备。
     *
     * 流程（交接报告 4.3~4.5）：
     *   ① changeWithScan 切主体，拿 newServiceSubjectId 与余额
     *   ② createWaterOrder 下单，deviceId 就是 cd
     *   ③ 轮询 waterOrderDetail 直到 orderStatus 进入终态
     *
     * ★ 「机器要等好久才显示可以启动」这件事，App 只能管前半段：
     *   界面「已受理」= 平台收了单；机器亮起 = 平台把指令推到了设备。
     *   这里把每段耗时算出来（日志 + 状态卡），并且同一台设备短时间内
     *   复用上次主体，省掉一次串行的会话重建。
     */
    fun startWater(cd: String = _state.value.waterSelectedCd.ifBlank {
        // 兜底与 UI 默认高亮保持一致：都指向凉水
        _state.value.waterSlots.firstOrNull { it.cd.isNotBlank() }?.cd.orEmpty()
    }) = startWaterInternal(cd, allowReuse = true)

    private fun startWaterInternal(cd: String, allowReuse: Boolean) {
        if (token.isBlank()) {
            _state.update { it.copy(loginDialog = true) }; return
        }
        if (cd.isBlank()) {
            _state.update { it.copy(message = "请先扫码绑定饮水机，或点右上角扫码取水") }; return
        }
        val reuse = if (allowReuse) {
            waterSession?.takeIf {
                it.cd == cd && SystemClock.elapsedRealtime() - it.at < WATER_SESSION_TTL_MS
            }
        } else null

        viewModelScope.launch {
            _state.update {
                it.copy(
                    waterBusy = true,
                    waterStatusText = if (reuse != null) "正在下单…" else "正在切换服务主体…",
                    waterResultText = "",
                    waterTiming = "",
                    message = null,
                )
            }
            runCatching {
                withContext(Dispatchers.IO) {
                    // ① 切主体（或复用上次会话）
                    val session: WaterSession
                    val switchMs: Long
                    var subjectName = ""
                    if (reuse != null) {
                        session = reuse
                        switchMs = 0L
                        Log.i(TAG_WATER, "复用会话，跳过 changeWithScan cd=$cd subject=${reuse.subjectId}")
                    } else {
                        val t = SystemClock.elapsedRealtime()
                        val chg = api.waterChangeSubject(token, cd, "7")
                        switchMs = SystemClock.elapsedRealtime() - t
                        if (!chg.ok) throw IllegalStateException(chg.message.ifBlank { "设备校验失败（${chg.code}）" })
                        val o = chg.obj ?: throw IllegalStateException("设备信息为空")

                        // 余额同步（单位：分）
                        val bal = o.optLong("balance", -1L)
                        if (bal >= 0) {
                            store.saveBalance(bal)
                            _state.update { it.copy(balanceFen = bal) }
                        }
                        subjectName = o.optString("newServiceSubjectName")
                        session = WaterSession(
                            cd = cd,
                            subjectId = o.optString("newServiceSubjectId", _state.value.subjectId.toString()),
                            forceCard = o.optInt("waterForceSmartCard", 0) == 1,
                            at = SystemClock.elapsedRealtime(),
                        )
                        waterSession = session
                        Log.i(
                            TAG_WATER,
                            "changeWithScan cd=$cd ${switchMs}ms subject=${session.subjectId} forceCard=${session.forceCard}",
                        )
                    }

                    // ② 下单
                    _state.update { it.copy(waterStatusText = "正在下单…") }
                    val tOrder = SystemClock.elapsedRealtime()
                    val order = api.waterCreateOrder(token, cd, "7", session.subjectId)
                    val orderMs = SystemClock.elapsedRealtime() - tOrder
                    if (!order.ok) throw IllegalStateException(order.message.ifBlank { "下单失败（${order.code}）" })
                    val orderId = order.obj?.optString("orderId").orEmpty()
                    if (orderId.isBlank()) throw IllegalStateException("服务未返回订单号")
                    Log.i(TAG_WATER, "createWaterOrder id=$orderId ${orderMs}ms（设备收到指令的时刻在平台侧，客户端看不到）")

                    WaterStart(
                        orderId = orderId,
                        session = session,
                        switchMs = switchMs,
                        orderMs = orderMs,
                        reused = reuse != null,
                        subjectName = subjectName,
                    )
                }
            }.onSuccess { r ->
                _state.update {
                    it.copy(
                        waterBusy = false,
                        waterOrderId = r.orderId,
                        waterStatusText = "已受理 · 取水已启动，请直接接水",
                        waterResultText = listOfNotNull(
                            r.subjectName.takeIf { n -> n.isNotBlank() }?.let { "服务主体：$it" },
                            "一卡通模式：机器上刷卡即出水".takeIf { r.session.forceCard },
                        ).joinToString(" · "),
                        waterTiming = buildString {
                            if (r.reused) append("复用会话") else append("切主体 ${r.switchMs}ms")
                            append(" · 下单 ${r.orderMs}ms")
                        },
                    )
                }
                pollWaterOrder(r.orderId)
            }.onFailure { e ->
                // 复用了旧会话却下单失败：丢掉缓存，老老实实切一次再来
                if (reuse != null) {
                    Log.w(TAG_WATER, "下单失败，丢弃会话缓存重试：${e.message}")
                    waterSession = null
                    startWaterInternal(cd, allowReuse = false)
                } else {
                    _state.update { it.copy(waterBusy = false, waterStatusText = "", message = e.message) }
                }
            }
        }
    }

    /**
     * 轮询取水订单。
     *
     * 首帧 0.7 秒就问一次（受理瞬间通常就能查到状态），之后 2 秒一拍、最多 45 拍。
     * 首次拿到状态的耗时也记下来 —— 那是「平台收了单」到「平台能报出状态」的间隔。
     */
    private fun pollWaterOrder(orderId: String) {
        val t0 = SystemClock.elapsedRealtime()
        var firstMs = -1L
        viewModelScope.launch {
            repeat(45) { i ->
                delay(if (i == 0) 700L else 2000L)
                val done = runCatching {
                    withContext(Dispatchers.IO) { api.waterOrderDetail(token, orderId) }
                }.getOrNull() ?: return@repeat
                val d = done.obj ?: return@repeat
                val st = d.optInt("orderStatus", 0)
                val name = d.optString("orderStatusName")
                val ml = d.optInt("warmWaterML", 0) + d.optInt("hotWaterML", 0)
                val price = d.optDouble("payPrice", 0.0)
                val justFirst = firstMs < 0
                if (justFirst) {
                    firstMs = SystemClock.elapsedRealtime() - t0
                    Log.i(TAG_WATER, "首个状态 ${firstMs}ms orderStatus=$st")
                }
                _state.update {
                    it.copy(
                        waterStatusText = if (st in listOf(50, 51, 53)) name else "取水中…（${i + 1}/45）",
                        waterResultText = if (st == 50) "取水 ${ml}ml · ￥%.2f".format(price) else it.waterResultText,
                        waterTiming = if (justFirst) "${it.waterTiming} · 首个状态 ${firstMs}ms" else it.waterTiming,
                    )
                }
                if (st in listOf(50, 51, 53)) {
                    refreshBalance()
                    return@launch
                }
            }
            _state.update { it.copy(waterStatusText = "轮询超时，请到订单列表确认结果") }
        }
    }

    // ── 洗浴 ──────────────────────────────────────────────────────────────

    fun loadShower() {
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(showerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val sid = _state.value.subjectId
                    // 门店列表：官方 App 这里就是「浴室」选择表，空闲/总数能算就算
                    // 主体不一定对：账号里存的那个可能没有任何浴室。
                    // 依次试「上次成功的 → 账号里的 → 默认」，取第一个能列出浴室的。
                    val candidates = listOf(_state.value.showerSubjectId, sid, UJingApi.DEFAULT_SUBJECT_ID)
                        .filter { it > 0 }.distinct()
                    var stores = api.showerStores(token, candidates.first())
                    var usedSid = candidates.first()
                    for (c in candidates.drop(1)) {
                        val n = stores.obj?.optJSONArray("stores")?.length() ?: 0
                        if (n > 0) break
                        val r2 = api.showerStores(token, c)
                        if ((r2.obj?.optJSONArray("stores")?.length() ?: 0) > 0) {
                            stores = r2
                            usedSid = c
                            break
                        }
                    }
                    val sidUsed = usedSid
                    // 拿不到列表时，把原始响应打进 logcat，便于按实际字段再调
                    Log.i("UJingShower", "stores raw=${stores.obj?.toString()?.take(400)}")
                    // 各家网关的字段名不统一：stores / storeList / list 都见过，
                    // id 也可能叫 storeId、name 也可能叫 storeName。逐个试，别只认一种。
                    val arr = listOf("stores", "storeList", "list", "data")
                        .mapNotNull { k -> stores.obj?.optJSONArray(k) }
                        .firstOrNull { it.length() > 0 }
                    val places = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                        val o = arr!!.optJSONObject(i) ?: return@mapNotNull null
                        val id = o.optString("id").ifBlank { o.optString("storeId") }
                        if (id.isBlank()) return@mapNotNull null
                        // 接口只给 free/busy/fault，没有 total —— 三者相加就是总位数
                        val fr = o.optInt("free", o.optInt("idle", -1))
                        val bs = o.optInt("busy", 0)
                        val ft = o.optInt("fault", 0)
                        ShowerPlace(
                            id = id,
                            name = o.optString("name").ifBlank { o.optString("storeName") }.ifBlank { "浴室" },
                            free = fr,
                            total = o.optInt("total", o.optInt("num", -1))
                                .takeIf { it > 0 } ?: ((fr + bs + ft).takeIf { fr >= 0 } ?: -1),
                        )
                    }
                    val latest = stores.obj?.optString("latestStoreId").orEmpty()
                    val remembered = _state.value.showerStoreId
                    val chosen = places.firstOrNull { it.id == remembered }?.id
                        ?: places.firstOrNull { it.id == latest }?.id
                        ?: places.firstOrNull()?.id.orEmpty()

                    // 这几个都是「有更好、没有也能用」的附加信息，任何一个挂了都不该把浴室列表带崩
                    val us = runCatching { api.showerUserStatus(token, sidUsed).obj }.getOrNull()
                    val code = runCatching {
                        api.showerCodeGet(token, sidUsed).obj?.optString("code")
                    }.getOrNull().orEmpty()

                    var free = 0; var busy = 0; var fault = 0
                    if (chosen.isNotBlank()) {
                        val rt = runCatching { api.showerRealtime(token, chosen).obj }.getOrNull()
                        free = rt?.optInt("free", 0) ?: 0
                        busy = rt?.optInt("busy", 0) ?: 0
                        fault = rt?.optInt("fault", 0) ?: 0
                    }
                    val name = places.firstOrNull { it.id == chosen }?.name.orEmpty()

                    ShowerLoad(
                        subjectId = sidUsed,
                        rawCode = stores.code,
                        rawMessage = stores.message,
                        rawKeys = stores.obj?.keys()?.asSequence()?.joinToString("/") ?: "null",
                        places = places,
                        chosenId = chosen,
                        info = ShowerInfo(
                            code8 = code,
                            active = (us?.optInt("status", 0) ?: 0).let { it != 0 && it != 3 },
                            ttlSeconds = us?.optInt("ttl", 0) ?: 0,
                            storeId = chosen,
                            storeName = name,
                            free = free, busy = busy, fault = fault,
                            minHours = us?.optInt("codeMinHours", 1) ?: 1,
                            defaultHours = us?.optInt("codeDefaultHours", 2) ?: 2,
                            maxHours = us?.optInt("codeMaxHours", 6) ?: 6,
                            balanceFen = us?.optLong("rechargeBalance", _state.value.balanceFen)
                                ?: _state.value.balanceFen,
                        ),
                    )
                }
            }.onSuccess { r ->
                _state.update {
                    it.copy(
                        shower = r.info,
                        showerPlaces = r.places,
                        showerStoreId = r.chosenId,
                        showerSubjectId = r.subjectId,
                        showerBusy = false,
                        // 列表为空时给的是「可操作」的提示，不是死路
                        // 空列表时把「接口到底回了什么」直接写在界面上 —— 这台 ROM 上
                        // 第三方应用的 logcat 会被丢掉，只能靠界面自证
                        message = if (r.places.isEmpty()) {
                            "浴室列表为空：code=${r.rawCode} msg=${r.rawMessage.ifBlank { "-" }} " +
                                "keys=${r.rawKeys} sid=${_state.value.subjectId}"
                        } else null,
                    )
                }
                persistBindings()
            }.onFailure {
                _state.update { it.copy(showerBusy = false, message = it.message) }
            }
        }
    }

    /** 设置 6 位用水码 */
    fun setShowerCode(code6: String) {
        if (token.isBlank() || code6.length != 6) {
            _state.update { it.copy(message = "用水码必须是 6 位数字") }; return
        }
        viewModelScope.launch {
            _state.update { it.copy(showerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val sid = _state.value.subjectId
                    val sidUsed = _state.value.showerSubjectId.takeIf { it > 0 } ?: sid
                    val has = _state.value.shower.code8.isNotBlank()
                    if (has) api.showerCodeUpdate(token, sidUsed, code6)
                    else api.showerCodeCreate(token, sidUsed, code6)
                }
            }.onSuccess { r ->
                if (r.ok) {
                    _state.update {
                        it.copy(showerBusy = false, message = "用水码已设置：${r.obj?.optString("code").orEmpty()}")
                    }
                    loadShower()
                } else {
                    _state.update { it.copy(showerBusy = false, message = r.message.ifBlank { "设置失败" }) }
                }
            }.onFailure { fail(it) }
        }
    }

    /** 激活洗浴（hours 小时） */
    fun activateShower(hours: Int) {
        if (token.isBlank()) return
        val s = _state.value
        if (s.shower.code8.isBlank()) {
            _state.update { it.copy(message = "请先设置用水码") }; return
        }
        if (s.shower.storeId.isBlank()) {
            _state.update { it.copy(message = "先选一个浴室") }; return
        }
        viewModelScope.launch {
            _state.update { it.copy(showerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    api.showerActivate(
                        token = token,
                        subjectId = (s.showerSubjectId.takeIf { it > 0 } ?: s.subjectId).toString(),
                        storeId = s.shower.storeId,
                        code8 = s.shower.code8,
                        hours = hours,
                    )
                }
            }.onSuccess { r ->
                // 2030223 = 已激活，按成功处理并刷新状态
                val alreadyActive = r.code == 2030223
                if (r.ok || alreadyActive) {
                    _state.update {
                        it.copy(showerBusy = false, message = if (alreadyActive) "该用水码已处于激活状态" else "已激活 $hours 小时")
                    }
                    loadShower()
                } else {
                    _state.update { it.copy(showerBusy = false, message = r.message.ifBlank { "激活失败（${r.code}）" }) }
                }
            }.onFailure { fail(it) }
        }
    }

    fun cancelShower() {
        if (token.isBlank()) return
        val s = _state.value
        viewModelScope.launch {
            _state.update { it.copy(showerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    api.showerCancel(
                            token,
                            (s.showerSubjectId.takeIf { it > 0 } ?: s.subjectId).toString(),
                            s.shower.storeId,
                            s.shower.code8,
                        )
                }
            }.onSuccess { r ->
                _state.update {
                    it.copy(showerBusy = false, message = if (r.ok) "已取消激活" else r.message.ifBlank { "取消失败" })
                }
                loadShower()
            }.onFailure { fail(it) }
        }
    }

    // ── 吹风 ──────────────────────────────────────────────────────────────

    fun loadDryers(hubId: String? = null) {
        if (token.isBlank()) return
        // 记住当前机柜：扫码后是这个扫出来的值，刷新时沿用，不再回落到默认常量
        val hub = hubId ?: _state.value.dryerHubId
        if (hub.isBlank()) {
            _state.update { it.copy(dryerBusy = false, message = "先扫一下吹风机上的码绑定") }
            return
        }
        _state.update { it.copy(dryerBusy = true, dryerHubId = hub) }
        persistBindings()
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val info = api.dryerDevices(token, hub)
                    val arr = info.obj?.optJSONArray("subDevice")
                        ?: throw IllegalStateException(info.message.ifBlank { "未获取到吹风机设备" })
                    // 记下机柜蓝牙 MAC，BLE 扫描时用来精确匹配
                    val mac = info.obj?.optString("macAddress").orEmpty()
                    if (mac.isNotBlank()) {
                        _state.update { it.copy(dryerMac = mac) }
                    }
                    // ★ 机柜 info 里的 status 不可信：实测恒为 0/1，与实际占用无关
                    //   （左机 info=0 但下单成功、右机 info=1 但下单报 1213 运行中）。
                    //   官方 placeOrder.js 的判定是 `1!==status` 才算可用，
                    //   数据来自 /controlBox/devices/<subDeviceId>/status，
                    //   所以这里对每台子设备再查一次实时状态。
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val subId = o.optString("subDeviceId")
                        val idx = o.optInt("index", i + 1)
                        val live = runCatching { api.dryerStatus(token, subId) }.getOrNull()
                        val st = live?.obj?.optInt("status", -1) ?: -1
                        val reason = live?.obj?.optString("reason").orEmpty()
                        DryerUnit(
                            subDeviceId = subId,
                            index = idx,
                            name = if (idx == 1) "左机" else "右机",
                            status = st,
                            orderId = o.optString("orderId"),
                            reason = reason,
                        )
                    }
                }
            }.onSuccess { list ->
                _state.update { it.copy(dryers = list, dryerBusy = false) }
            }.onFailure {
                _state.update { it.copy(dryerBusy = false, message = it.message) }
            }
        }
    }

    /**
     * 只刷新吹风设备状态，不重新扫 hub、不重拉设备列表。
     *
     * ★ 为什么不直接调 loadDryers()：那个会重新调 scan + info 两个接口，
     *   15 秒一轮太重；状态只需要逐台打 /status。
     * ★ 加 in-flight 守卫：轮询和用户手动刷新可能撞在一起。
     */
    fun refreshDryerStatuses() {
        if (token.isBlank()) return
        if (dryerStatusJob?.isActive == true) return
        dryerStatusJob = viewModelScope.launch {
            val st = _state.value
            if (!st.loggedIn || st.dryers.isEmpty()) return@launch
            // 逐台打 /status。单台失败保留旧值，不要让一次网络抖动把界面清空。
            val updated = withContext(Dispatchers.IO) {
                st.dryers.map { unit ->
                    if (unit.subDeviceId.isBlank()) return@map unit
                    val live = runCatching { api.dryerStatus(token, unit.subDeviceId) }.getOrNull()
                    if (live?.ok == true) {
                        val s = live.obj?.optInt("status", unit.status) ?: unit.status
                        val reason = live.obj?.optString("reason").orEmpty()
                        unit.copy(status = s, reason = reason)
                    } else unit
                }
            }
            _state.update { it.copy(dryers = updated) }
        }
    }

    /**
     * 查一次服务端记着的未完成吹风订单（`controlBox/orders/running`）。
     *
     * ★ 以前吹风链路没有任何「查残留 / 取消」的入口，
     *   付款后 BLE 没发成功的那一单会永远挂在服务端，设备表现为「使用中」。
     */
    fun checkRunningDryerOrders() {
        if (token.isBlank()) return
        viewModelScope.launch {
            val r = runCatching {
                withContext(Dispatchers.IO) { api.dryerRunningOrders(token) }
            }.getOrNull()
            runningDryerOrders = if (r?.ok == true) parseRunningDryers(r) else emptyList()
            _state.update {
                it.copy(dryerRunning = runningDryerOrders, dryerLeftover = runningDryerOrders.size)
            }
        }
    }

    /**
     * 解析 `controlBox/orders/running`。
     *
     * 实测 data 就是数组；这里同时兜 {list/rows/orders} 对象包一层的写法。
     * orderId 为空或 "0" 的记录直接丢掉 —— 那种行没法取消，列出来只会误导。
     */
    private fun parseRunningDryers(r: UJingApi.Result): List<DryerRunningOrder> {
        val arr = r.arr
            ?: r.obj?.optJSONArray("list")
            ?: r.obj?.optJSONArray("rows")
            ?: r.obj?.optJSONArray("orders")
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val oid = o.optString("orderId").ifBlank { o.optString("id") }.trim()
            if (oid.isBlank() || oid == "0") return@mapNotNull null
            DryerRunningOrder(
                orderId = oid,
                statusText = o.optString("statusRemark").ifBlank { o.optString("status") },
                // createAt 是 UTC，必须转本地时区（UJingTime 已经处理了三种格式）
                timeText = UJingTime.format(
                    o.optString("createAt").ifBlank {
                        o.optString("createTime").ifBlank { o.optString("createdAt") }
                    },
                ),
            )
        }
    }

    /**
     * 取消一笔残留的吹风订单。
     *
     * ★ 必须二次确认：这是已付费或已锁设备的订单，误点会毁掉用户正在用的服务。
     *   确认对话框在 UI 层（UJingSections 的「未完成订单」），这里只负责发请求。
     */
    fun cancelDryerOrder(orderId: String, onDone: (Boolean, String) -> Unit) {
        if (token.isBlank()) return
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { api.dryerCancelOrder(token, orderId) } }
            r.onSuccess { res ->
                // 1783 = 该用户下没有这笔有效订单；等同「已经不存在了」，按已取消处理
                val ok = res.code == 0 || res.code == 1783
                if (ok) {
                    runningDryerOrders = runningDryerOrders.filterNot { it.orderId == orderId }
                }
                val text = when {
                    !ok -> res.message.ifBlank { "取消失败（${res.code}）" }
                    res.code == 1783 -> "这笔订单服务端已不存在（多半已到期），已从列表移除"
                    else -> "已取消订单"
                }
                _state.update {
                    it.copy(
                        dryerRunning = runningDryerOrders,
                        dryerLeftover = runningDryerOrders.size,
                        message = text,
                    )
                }
                onDone(ok, text)
                // 取消完立刻刷一次设备状态：占用标记通常要等设备侧复位
                refreshDryerStatuses()
            }.onFailure { e ->
                val text = e.message ?: "取消失败"
                _state.update { it.copy(message = text) }
                onDone(false, text)
            }
        }
    }

    /** 读取某台吹风机的计费档位（快速 3min / 普通 5min / 超长 10min）。 */    fun loadDryerModels(unit: DryerUnit) {
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(dryerModelsBusy = true, dryerModelsFor = unit.subDeviceId) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val r = api.dryerModels(token, unit.subDeviceId)
                    if (!r.ok) throw IllegalStateException(r.message.ifBlank { "档位获取失败" })
                    val arr = r.obj?.optJSONArray("workModels")
                        ?: throw IllegalStateException("该设备未返回计费档位")
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        DryerModel(
                            id = o.optInt("id", 0),
                            name = o.optString("workModel"),
                            minutes = o.optInt("time", 0),
                            // 单位【元】，保留两位
                            priceYuan = o.optDouble("washPrice", 0.0),
                        )
                    }
                }
            }.onSuccess { list ->
                _state.update { it.copy(dryerModelsBusy = false, dryerModels = list) }
            }.onFailure {
                _state.update { it.copy(dryerModelsBusy = false, dryerModels = emptyList(), message = it.message) }
            }
        }
    }

    fun dismissDryerModels() =
        _state.update { it.copy(dryerModels = emptyList(), dryerModelsFor = "") }

    // ── BLE 现场诊断 ──────────────────────────────────────────────────────

    /**
     * 一步跑完整条链路，把每一步的结果都写进 bleLog，现场直接看。
     *
     * 步骤：
     *   ① 扫描找机柜
     *   ② 连接 + 发现服务 + 开 notify
     *   ③ 发握手包
     *   ④ 取 queryDeviceStatus 指令帧
     *   ⑤ 写入并等 ACK
     *
     * 任何一步失败都停在那一步，并把原因显示出来。
     */
    fun runBleDiagnose(context: android.content.Context) {
        val (ready, why) = UJingBle.isReady(context)
        if (!ready) {
            _state.update { it.copy(bleLog = "蓝牙不可用：$why") }
            return
        }
        val mac = _state.value.dryerMac.ifBlank { "ECC57F0F1315" }
        viewModelScope.launch {
            val log = StringBuilder()
            fun append(s: String) {
                log.append(s).append('\n')
                _state.update { it.copy(bleLog = log.toString()) }
            }

            append("=== 目标机柜 $mac（连接用 ${UJingBleClient.normalizeMac(mac)}）===")

            val client = UJingBleClient(context)
            client.onState = { st, msg ->
                _state.update { it.copy(bleState = "$st $msg") }
                append("[$st] $msg")
            }
            client.onRawLog = { line -> append("  $line") }
            client.onPackets = { pkgs ->
                append("  ↳ 收到一批 ${pkgs.size} 包，合计 ${pkgs.sumOf { it.len }} 字节")
            }
            // ★ 与 DryerLauncher 一致：设备回的包要先上报服务端，
            //   服务端才认「设备在线」，commandInfoByType 才会给帧。
            //   诊断页此前漏了这一步，所以握手成功但取帧恒为 data:null。
            client.onPacketsBeforeAck = { pkgs ->
                runCatching {
                    val arr = org.json.JSONArray()
                    pkgs.forEach { p ->
                        arr.put(
                            org.json.JSONObject()
                                .put("packagePayload", p.payloadHex)
                                .put("packagePayloadLen", p.len)
                                .put("packageSerialNum", p.seq)
                        )
                    }
                    val list = (0 until arr.length()).map { arr.getJSONObject(it) }
                    val r = kotlinx.coroutines.runBlocking {
                        withContext(Dispatchers.IO) { api.dryerDataReport(token, mac, list) }
                    }
                    append("  上报 ${pkgs.size} 包 → ${if (r.ok) "成功" else "失败(${r.code})"}")
                }.onFailure { append("  上报失败：${it.javaClass.simpleName}") }
            }

            try {
                // ① 扫描
                append("① 扫描中…")
                val found = client.scanFor(mac, 10_000)
                if (found == null) {
                    append("❌ 扫不到 $mac，请靠近机柜后重试")
                    return@launch
                }
                append("✅ 扫到 RSSI=${found.rssi}dBm")

                // ②③ 连接 + 握手
                append("② 连接并握手…")
                val ok = client.connectAndHandshake(mac)
                if (!ok) {
                    append("❌ 握手失败")
                    return@launch
                }
                append("✅ 握手完成")

                // ④ 取帧（逐台试，先把两台都问一遍看服务端给不给）
                for (idx in listOf(1, 2)) {
                    append("④ 取 deviceIndex=$idx 的状态帧…")
                    val r = withContext(Dispatchers.IO) {
                        api.dryerCommandFrames(token, "queryDeviceStatus", mac, idx)
                    }
                    if (!r.ok) {
                        append("  ❌ 接口失败 code=${r.code} ${r.message}")
                        continue
                    }
                    val frames = parseFrames(r.obj)
                    if (frames.isEmpty()) {
                        append("  ⚠️ 服务端返回空帧（data=${r.obj}）")
                        continue
                    }
                    append("  ✅ 拿到 ${frames.size} 帧：${frames.joinToString(",").take(120)}")

                    // ⑤ 写入并等 ACK
                    val sent = client.sendFrames(frames, 8000)
                    append(if (sent) "  ✅ 设备已响应" else "  ⚠️ 等 ACK 超时")

                    // 顺手上报服务端
                    runCatching {
                        withContext(Dispatchers.IO) { api.dryerBleReport(token, mac, frames) }
                    }
                }
                append("=== 诊断结束 ===")
            } catch (e: Throwable) {
                append("💥 异常：${e.message}")
            } finally {
                runCatching { client.close() }
            }
        }
    }

    /** 从接口返回里抽帧数组，兼容 data / data.data / 直接数组三种形态。 */
    private fun parseFrames(o: org.json.JSONObject?): List<String> {
        if (o == null) return emptyList()
        val arr = o.optJSONArray("data")
            ?: o.optJSONObject("data")?.optJSONArray("data")
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            when (val v = arr.opt(i)) {
                is String -> v
                is org.json.JSONObject -> v.optString("packagePayload").ifBlank {
                    v.optString("frame").ifBlank { v.optString("value") }
                }
                else -> null
            }?.takeIf { it.isNotBlank() }
        }
    }

    /**
     * BLE 扫描测试：扫附近蓝牙设备，看能否匹配到当前机柜。
     *
     * 目的只有一个 —— 验证在机柜旁边能不能扫到它。
     * 官方是纯 BLE 设备，服务端的「使用中」状态也来自 BLE 上报，
     * 所以能不能连上 BLE 决定了吹风机功能能否真正可用。
     *
     * 结果用 message 直接展示，方便现场看。
     */
    fun scanBleAround(context: android.content.Context) {
        val (ready, why) = UJingBle.isReady(context)
        if (!ready) {
            _state.update { it.copy(message = "蓝牙不可用：$why") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(message = "正在扫描蓝牙（10 秒）…") }
            val found = runCatching { UJingBle.scan(context, 10_000) }.getOrElse { emptyList() }
            if (found.isEmpty()) {
                _state.update { it.copy(message = "扫描不到任何蓝牙设备") }
                return@launch
            }
            // 优先按当前机柜 MAC 精确匹配（下发给 /info 的 macAddress）
            val mac = _state.value.dryerMac.ifBlank { "ECC57F0F1315" }
            val hit = UJingBle.matchByMac(found, mac)
            val text = buildString {
                if (hit != null) {
                    append("✅ 找到机柜 $mac  RSSI=${hit.rssi}dBm")
                    if (hit.uuids.isNotEmpty()) append("  uuid=${hit.uuids.first()}")
                } else {
                    append("❌ 未匹配到 $mac。附近 ${found.size} 个设备：")
                    found.take(6).forEach { append("\n${it.address}  ${it.rssi}dBm  ${it.name}") }
                }
            }
            _state.update { it.copy(message = text, bleScanResult = text) }
        }
    }

    /**
     * 启动吹风机。
     *
     * 官方流程：placeOrder 选档 → controlBox/orders/create 建单 →
     * cashierNew 收银付款 → 付款成功后设备端自动通电。
     * 这里先按档位建单，再交给充值/收银流程。
     */
    /**
     * 启动吹风机 —— 完整流程。
     *
     * ① 选档（tag=0 时先拉档位让用户选）
     * ② 建单 controlBox/orders/create → 拿 orderId
     * ③ 取支付参数 payment/arguments?channel=alipay → 拿 orderInfo
     * ④ 拉起支付宝（由 UI 层 LaunchedEffect 监听 dryerPayOrderInfo 触发）
     * ⑤ 付款成功后由 [onDryerPaid] 取 BLE 启动帧并写入设备
     *
     * ★ 之前只做到 ② 就停了，注释写「等待支付」但根本没发起支付，
     *   所以点了只弹一句提示、没有支付弹窗 —— 这是主人反馈的 bug。
     */
    fun startDryer(unit: DryerUnit, model: DryerModel? = null) {
        if (token.isBlank()) return
        // stuckBusy（服务端记占用但无订单）允许尝试下单：
        // 机柜侧状态未复位时它其实空闲，真占用会由服务端报 1213 拦下。
        if (!unit.idle && !unit.stuckBusy) {
            // ★ 原来直接弹「正在使用中」就 return。但 status 来自 /status、
            //   orderId 来自 /info，两个快照不一致时会「自己的单挡住自己」。
            //   这里至少把两种可能说清楚，并把人引导到「未完成订单」去取消，
            //   而不是让他站在机器旁死等一个永远不会变的状态。
            //   （本轮不做「续用已有订单重放 BLE 指令」：重放有可能重复扣费 /
            //     重复启动，风险比收益大。）
            val mine = unit.orderId.isNotBlank() &&
                unit.orderId != "0" &&
                unit.orderId == _state.value.dryerOrderId
            _state.update {
                it.copy(
                    message = if (mine) {
                        "${unit.name} 有未完成的订单，可在上方「未完成订单」里取消后再启动"
                    } else {
                        "${unit.name} 正在使用中（可能由他人占用）"
                    },
                )
            }
            return
        }
        val tag = model?.id ?: 0
        if (tag == 0) {
            // 还没选档：先拉档位，让用户选
            loadDryerModels(unit)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(dryerBusy = true, message = "正在创建订单…") }
            runCatching {
                withContext(Dispatchers.IO) {
                    val create = api.dryerCreateOrder(
                        token = token,
                        subDeviceId = unit.subDeviceId,
                        // ★ 必须带 hubDeviceId：官方 placeOrder.js 的请求体是
                        //   {hubDeviceId, subDeviceId, hubDeviceModelId, hubPriceTagId}，
                        //   少这一个字段服务端就回「请求参数验证失败」。
                        hubDeviceId = _state.value.dryerHubId,
                        priceTagId = tag,
                    )
                    if (!create.ok) throw IllegalStateException(
                        create.message.ifBlank { "建单失败（${create.code}）" }
                    )
                    val oid = create.obj?.optString("orderId").orEmpty()
                    if (oid.isBlank()) throw IllegalStateException("未拿到订单号")

                    // 建单成功后立刻取支付参数
                    val args = api.dryerPayArgs(token, oid)
                    if (!args.ok) {
                        // 常见是 100001 订单不存在（订单已超时作废）
                        throw IllegalStateException(
                            args.message.ifBlank { "获取支付参数失败（${args.code}）" }
                        )
                    }
                    // ★ 返回结构是 data.payInfo.orderInfo，少取一层 payInfo 会拿到空串
                    // 实测：{"code":0,"data":{"payInfo":{"orderInfo":"alipay_sdk=..."}}}
                    val payInfo = args.obj?.optJSONObject("payInfo") ?: args.obj
                    val orderInfo = payInfo?.optString("orderInfo").orEmpty()
                    if (orderInfo.isBlank()) {
                        throw IllegalStateException(
                            "支付参数为空（data=${args.obj?.toString()?.take(120)}）"
                        )
                    }
                    oid to orderInfo
                }
            }.onSuccess { (oid, orderInfo) ->
                _state.update {
                    it.copy(
                        dryerBusy = false,
                        dryerOrderId = oid,
                        dryerModels = emptyList(),
                        dryerModelsFor = "",
                        // 记下要启动哪台，付款后据此算 deviceIndex
                        dryerPendingSubId = unit.subDeviceId,
                        // UI 层监听这个字段，非空就拉起支付宝
                        dryerPayOrderInfo = orderInfo,
                        message = "${unit.name}已建单（${model?.name ?: "默认档"} ${
                            "%.2f".format(model?.priceYuan ?: 0.0)
                        } 元），正在唤起支付宝…",
                    )
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(dryerBusy = false, message = e.message ?: "启动失败")
                }
                loadDryers()
            }
        }
    }

    /**
     * 支付宝返回后的回调。
     *
     * 付款成功后立刻走完整启动链路：
     *   连 BLE → 握手 → 取 startWash 指令 → 写入设备
     *
     * @param context 启动 BLE 需要 Context，由 UI 层传入
     */
    fun onDryerPaid(ok: Boolean, msg: String, context: android.content.Context) {
        val oid = _state.value.dryerOrderId
        if (!ok) {
            _state.update { it.copy(dryerPayOrderInfo = "", message = msg) }
            return
        }
        _state.update {
            it.copy(dryerPayOrderInfo = "", message = "支付成功，正在连接设备…")
        }
        if (oid.isBlank()) return

        val appCtx = context.applicationContext
        val st = _state.value
        val mac = st.dryerMac.ifBlank { "ECC57F0F1315" }
        val unit = st.dryers.firstOrNull { it.subDeviceId == st.dryerPendingSubId }
            ?: st.dryers.firstOrNull()
        val idx = unit?.index ?: 1

        viewModelScope.launch {
            val launcher = DryerLauncher(appCtx, api, token)
            launcher.onProgress = { line ->
                _state.update { it.copy(dryerLaunchLog = (it.dryerLaunchLog + line + "\n").takeLast(2000)) }
            }
            val (success, text) = launcher.launch(mac, idx, oid)
            _state.update {
                it.copy(
                    message = if (success) "✅ $text" else "❌ $text",
                    dryerBusy = false,
                )
            }
            loadDryers()
        }
    }

    // ── 充值（店铺小票）────────────────────────────────────────────────────

    /** 打开充值弹窗并拉取档位。 */
    fun openRecharge() {
        if (!_state.value.loggedIn) {
            _state.update { it.copy(loginDialog = true) }
            return
        }
        _state.update { it.copy(rechargeDialog = true, rechargeMessage = null, rechargePayUrl = "") }
        loadRechargeItems()
        loadBills()
    }

    fun closeRecharge() =
        _state.update { it.copy(rechargeDialog = false, rechargeMessage = null, rechargePayUrl = "") }

    fun selectPayChannel(ch: String) =
        _state.update { it.copy(rechargePayChannel = ch, rechargeMessage = null) }

    /**
     * 支付宝 SDK 回调。
     *
     * resultStatus=9000 只代表客户端支付成功，服务端入账要等支付平台回调，
     * 实测有 2~5 秒延迟。所以这里不能立刻刷余额 —— 会拿到旧值，
     * 表现为「提示充值成功但余额没变」。
     *
     * 改成：先记下当前余额作基线，再轮询等待入账，到账才更新 UI。
     */
    fun onPayResult(ok: Boolean, msg: String) {
        val baseline = _state.value.balanceFen
        _state.update {
            it.copy(
                // 清掉支付参数，避免 LaunchedEffect 重复拉起
                rechargePayUrl = if (ok) "" else it.rechargePayUrl,
                rechargeMessage = if (ok) "支付成功，正在确认到账…" else msg,
            )
        }
        if (ok) {
            viewModelScope.launch {
                waitForRechargeSettle(baseline)
                loadBills(silent = true)
                _state.update { st ->
                    st.copy(
                        rechargeMessage = if (st.balanceFen > baseline && baseline >= 0) {
                            "充值成功，余额已更新"
                        } else {
                            "支付成功，余额稍后刷新"
                        },
                    )
                }
            }
        }
    }

    fun loadRechargeItems() {
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(rechargeBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val r = api.rechargeItems(token)
                    if (!r.ok) throw IllegalStateException(r.message.ifBlank { "档位获取失败（${r.code}）" })
                    val arr = r.obj?.optJSONArray("list")
                        ?: throw IllegalStateException("未返回充值档位")
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        RechargeItem(
                            id = o.optInt("id", 0),
                            priceFen = (o.optDouble("price", 0.0)).toInt(),
                            giftFen = (o.optDouble("giftAmount", 0.0)).toInt(),
                        )
                    }
                }
            }.onSuccess { list ->
                _state.update {
                    it.copy(
                        rechargeBusy = false,
                        rechargeItems = list,
                        rechargeItemId = it.rechargeItemId.takeIf { id -> list.any { it.id == id } }
                            ?: list.firstOrNull()?.id ?: 0,
                    )
                }
            }.onFailure {
                _state.update { it.copy(rechargeBusy = false, rechargeMessage = it.message) }
            }
        }
    }

    fun selectRechargeItem(id: Int) =
        _state.update { it.copy(rechargeItemId = id, rechargeMessage = null) }

    /**
     * 购买店铺小票。
     *
     * 官方链路（water/buyticket.js → goPay → buyTicketsReq）：
     *   POST bill/recharge/create 拿 payInfo → 交给收银台 SDK
     *
     * 支付宝走 payInfo.orderInfo（alipay.trade.app.pay 的完整签名串），
     * 拿到后由 UI 层调支付宝 SDK 拉起客户端付款。
     * 银联/抖音/微信只把参数展示出来，实际拉起需要各自的 SDK。
     */
    fun buyRecharge() {
        if (token.isBlank()) return
        val item = _state.value.rechargeItems.firstOrNull { it.id == _state.value.rechargeItemId }
            ?: run {
                _state.update { it.copy(rechargeMessage = "请先选择充值档位") }
                return
            }
        val channel = _state.value.rechargePayChannel
        viewModelScope.launch {
            _state.update { it.copy(rechargeBusy = true, rechargeMessage = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    api.rechargeCreate(
                        token = token,
                        // ★ totalFee 单位是【分】，档位 price 直接透传
                        totalFeeFen = item.priceFen,
                        channel = channel,
                    )
                }
            }.onSuccess { r ->
                if (r.ok) {
                    val payInfo = r.obj?.optJSONObject("payInfo")
                    val orderInfo = payInfo?.optString("orderInfo").orEmpty()
                    val msg = if (orderInfo.isNotBlank()) {
                        "已建单 ${item.yuan} 元 · 正在唤起支付宝"
                    } else {
                        "已建单 ${item.yuan} 元 · 但未拿到支付参数（${r.message}）"
                    }
                    _state.update {
                        it.copy(
                            rechargeBusy = false,
                            rechargePayUrl = orderInfo,
                            rechargeMessage = msg,
                        )
                    }
                    loadBills(silent = true)
                } else {
                    _state.update {
                        it.copy(
                            rechargeBusy = false,
                            rechargeMessage = r.message.ifBlank { "下单失败（${r.code}）" },
                        )
                    }
                }
            }.onFailure {
                _state.update { it.copy(rechargeBusy = false, rechargeMessage = it.message) }
            }
        }
    }

    /** 轮询最近一笔充值单状态，成功后刷新余额。 */
    /**
     * 加载充值账单（只显示充值记录，不含消费）。
     *
     * @param silent 静默刷新时不改 busy 状态，避免界面闪
     */
    fun loadBills(silent: Boolean = false) {
        if (token.isBlank()) return
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(billsBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val r = api.rechargeList(token, _state.value.subjectId, 0, 30)
                    if (!r.ok) throw IllegalStateException(r.message.ifBlank { "账单加载失败（${r.code}）" })
                    val arr = r.arr ?: return@withContext emptyList<RechargeBill>()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        RechargeBill(
                            orderNo = o.optString("orderNo"),
                            totalFen = o.optInt("totalFee", 0),
                            actualFen = o.optInt("actualIncome", 0),
                            giftFen = o.optInt("giftAmount", 0),
                            // 时间字段名是 CreatedAt，首字母大写
                            timeText = UJingTime.format(
                                o.optString("CreatedAt").ifBlank { o.optString("createdAt") },
                            ),
                            channelName = o.optString("rechargeChannelName"),
                            // 实测 payFlag=2 表示已支付
                            paid = o.optInt("payFlag", 0) == 2,
                        )
                    }
                }
            }.onSuccess { list ->
                _state.update { it.copy(billsBusy = false, bills = list, billsLoaded = true) }
            }.onFailure {
                _state.update { it.copy(billsBusy = false, billsLoaded = true) }
            }
        }
    }

    fun pollRechargeStatus() {
        if (token.isBlank()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.rechargeLastStatus(token) }
            }.onSuccess { r ->
                if (r.ok) {
                    // 实测 status=2 才是已支付；1/20/50 一并视为终态，避免漏判
                    val st = r.obj?.optInt("status", -1) ?: -1
                    if (st == 2 || st == 1 || st == 20 || st == 50) {
                        _state.update { it.copy(rechargeMessage = "支付成功") }
                        refreshBalance()
                        loadBills(silent = true)
                    }
                }
            }
        }
    }

    // ── 订单页 ────────────────────────────────────────────────────────────

    /** 从某个业务页打开订单列表。 */
    fun openOrders(tab: UJingTab) {
        if (!_state.value.loggedIn) {
            _state.update { it.copy(loginDialog = true) }
            return
        }
        // 洗浴不需要扫码，其余三个都要，但订单页与扫码无关
        _state.update { it.copy(ordersOpen = true, ordersTab = tab, orders = emptyList(), ordersError = null, ordersLoaded = false) }
        loadOrders(tab)
    }

    fun closeOrders() =
        _state.update { it.copy(ordersOpen = false, orders = emptyList(), ordersError = null) }

    fun switchOrdersTab(tab: UJingTab) {
        if (_state.value.ordersTab == tab && _state.value.ordersLoaded) return
        _state.update { it.copy(ordersTab = tab, orders = emptyList(), ordersError = null, ordersLoaded = false) }
        loadOrders(tab)
    }

    /**
     * 拉取指定业务的订单。
     *
     * 四个业务接口结构完全不同，这里分别解析并统一成 [UJingOrder]：
     *
     * · 饮水 POST CA/water/waterOrderList  → data 是顶层数组，金额单位【元】
     * · 洗浴 POST shower/order/list         → data.orders，金额单位【分】，
     *                                        ★ 记录全在 orderType=2（密码），1/3 恒空，
     *                                        必须三个都查再合并，只查 1 会一直空
     * · 吹风 GET  controlBox/orders/history → 顶层数组，固定 10 条无分页，
     *                                        列表 payPrice 恒 0，按需求不查详情所以不显示金额
     * · 洗衣 GET  orders/history            → 顶层数组，该账号可能为空
     */
    fun loadOrders(tab: UJingTab) {
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(ordersBusy = true, ordersError = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    when (tab) {
                        UJingTab.Water -> loadWaterOrders()
                        UJingTab.Shower -> loadShowerOrders()
                        UJingTab.Dryer -> loadDryerOrders()
                        UJingTab.Washer -> loadWasherOrders()
                    }
                }
            }.onSuccess { list ->
                _state.update {
                    it.copy(ordersBusy = false, orders = list, ordersLoaded = true, ordersError = null)
                }
            }.onFailure {
                _state.update {
                    it.copy(ordersBusy = false, ordersLoaded = true, ordersError = it.message ?: "加载失败")
                }
            }
        }
    }

    private fun loadWaterOrders(): List<UJingOrder> {
        val r = api.waterOrderList(token, page = 1, limit = 20)
        if (!r.ok) throw IllegalStateException(r.message.ifBlank { "饮水订单加载失败（${r.code}）" })
        // data 是顶层数组，不是对象
        val arr = r.arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            UJingOrder(
                kind = UJingTab.Water,
                orderId = o.optString("id"),
                storeName = o.optString("storeName"),
                deviceNo = o.optString("no"),
                // createAt 是 UTC，必须转本地时区
                timeText = UJingTime.format(o.optString("createAt")),
                // 饮水 payment / payPrice 单位是【元】
                amountText = yuanText(o.optDouble("payment", o.optDouble("payPrice", 0.0))),
                statusText = if (o.optInt("payFlag", 0) == 1) "已支付" else "",
            )
        }
    }

    private fun loadShowerOrders(): List<UJingOrder> {
        // 必须合并 1/2/3 三种 orderType：实测记录全在 2（密码）
        val all = mutableListOf<UJingOrder>()
        var lastError = ""
        for (ot in listOf(1, 2, 3)) {
            val r = api.showerOrders(token, orderType = ot, skip = 0, limit = 20)
            if (!r.ok) {
                lastError = r.message
                continue
            }
            val orders = r.obj?.optJSONArray("orders") ?: continue
            for (i in 0 until orders.length()) {
                val o = orders.optJSONObject(i) ?: continue
                all += UJingOrder(
                    kind = UJingTab.Shower,
                    orderId = o.optString("orderNo").ifBlank { o.optString("id") },
                    storeName = o.optString("storeName"),
                    deviceNo = o.optString("deviceNo"),
                    timeText = UJingTime.format(o.optString("createdAt")),
                    // 洗浴 payment 单位是【分】
                    amountText = fenToYuan(o.optInt("payment", 0)),
                    statusText = o.optString("statusRemark"),
                    waterMl = o.optInt("waterAmount", 0),
                    durationText = UJingTime.duration(o.optInt("busySeconds", 0)),
                )
            }
            // 接口限流，三连查之间稍等
            Thread.sleep(120)
        }
        if (all.isEmpty() && lastError.isNotBlank()) {
            throw IllegalStateException(lastError)
        }
        return all
    }

    private fun loadDryerOrders(): List<UJingOrder> {
        val r = api.dryerHistory(token)
        if (!r.ok) throw IllegalStateException(r.message.ifBlank { "吹风机订单加载失败（${r.code}）" })
        val arr = r.arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            UJingOrder(
                kind = UJingTab.Dryer,
                orderId = o.optString("orderId"),
                storeName = o.optString("storeName"),
                // 列表接口没有设备编号，详情才有；按需求不查详情
                deviceNo = "",
                timeText = UJingTime.format(o.optString("createAt")),
                // 列表 payPrice 恒为 0，不查详情所以不给金额
                amountText = "",
                statusText = o.optString("statusRemark"),
            )
        }
    }

    private fun loadWasherOrders(): List<UJingOrder> {
        val r = api.washerHistory(token)
        if (!r.ok) throw IllegalStateException(r.message.ifBlank { "洗衣机订单加载失败（${r.code}）" })
        val arr = r.arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            UJingOrder(
                kind = UJingTab.Washer,
                orderId = o.optString("orderId").ifBlank { o.optString("orderNo") },
                storeName = o.optString("storeName"),
                deviceNo = o.optString("deviceNo"),
                timeText = UJingTime.format(o.optString("createAt")),
                amountText = yuanText(o.optDouble("payPrice", 0.0)),
                statusText = o.optString("statusRemark"),
            )
        }
    }



    // ── 洗衣 ──────────────────────────────────────────────────────────────

    fun washerScan(qr: String) {
        if (token.isBlank()) {
            _state.update { it.copy(loginDialog = true) }; return
        }
        if (qr.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val r = api.washerScan(token, qr)
                    if (!r.ok) throw IllegalStateException(r.message.ifBlank { "扫码失败（${r.code}）" })
                    val res = r.obj?.optJSONObject("result")
                        ?: throw IllegalStateException("未识别到洗衣机")
                    Triple(
                        res.optString("deviceId"),
                        res.optInt("deviceTypeId", 0),
                        res.optBoolean("createOrderEnabled", false) to res.optString("reason"),
                    )
                }
            }.onSuccess { (deviceId, typeId, pair) ->
                val (enabled, reason) = pair
                _state.update {
                    it.copy(
                        washerBusy = false, washerDeviceId = deviceId,
                        washerDeviceTypeId = typeId, washerEnabled = enabled, washerReason = reason,
                    )
                }
                if (enabled) loadWasherPrograms(deviceId) else
                    _state.update { it.copy(message = reason.ifBlank { "该设备暂不可用" }) }
            }.onFailure {
                _state.update { it.copy(washerBusy = false, message = it.message) }
            }
        }
    }

    private fun loadWasherPrograms(deviceId: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val r = api.washerPrograms(token, deviceId)
                    val arr = r.obj?.optJSONArray("deviceWashModel")
                        ?: throw IllegalStateException("未获取到套餐")
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        WasherProgram(
                            id = o.optLong("workModelId"),
                            name = o.optString("workModelName"),
                            basePriceFen = o.optInt("basePrice", 0),
                            minutes = o.optInt("time", 0),
                            extraParams = o,
                        )
                    }
                }
            }.onSuccess { list ->
                _state.update { it.copy(washerPrograms = list) }
                if (list.isEmpty()) _state.update { it.copy(message = "该设备暂无可用套餐") }
            }.onFailure {
                _state.update { it.copy(message = it.message) }
            }
        }
    }

    // ── 附近洗衣房 ────────────────────────────────────────────────────────

    /** 只弹一条提示，不改业务状态 */
    fun note(msg: String) = _state.update { it.copy(message = msg) }

    /**
     * 按经纬度拉附近洗衣房。
     *
     * 官方页面固定 scope=2000（米）、size=10；这里 size 给 20，
     * 校园里一楼一个店，10 个不够翻。
     */
    fun loadNearbyStores(lat: Double, lont: Double) {
        if (token.isBlank()) {
            note("先登录 U净")
            return
        }
        _state.update { it.copy(washerLat = lat, washerLon = lont) }
        viewModelScope.launch {
            _state.update { it.copy(washerStoresBusy = true) }
            runCatching {
                val r = withContext(Dispatchers.IO) { api.nearStores(token, lat, lont) }
                if (r.code != 0) error(r.message.ifBlank { "附近洗衣房拉取失败" })
                val arr = (r.data as? JSONObject)?.optJSONArray("storeList") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val tags = o.optJSONArray("storeInfo")?.let { a ->
                        (0 until a.length()).mapNotNull { j ->
                            a.optJSONObject(j)?.let { t ->
                                WasherStoreTag(
                                    name = t.optString("name"),
                                    idle = t.optInt("access"),
                                    total = t.optInt("num"),
                                )
                            }
                        }
                    }.orEmpty()
                    WasherStore(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        campus = o.optJSONObject("serviceSubject")?.optString("name").orEmpty(),
                        distanceKm = o.optDouble("distance", 0.0),
                        tags = tags,
                    )
                }
            }.onSuccess { list ->
                _state.update {
                    it.copy(
                        washerStores = list,
                        washerStoresBusy = false,
                        washerStoresLoaded = true,
                        message = if (list.isEmpty()) "附近 2 公里内没有洗衣房" else null,
                    )
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        washerStoresBusy = false,
                        washerStoresLoaded = true,
                        message = e.message ?: "定位或网络失败",
                    )
                }
            }
        }
    }

    /** 进店：先拿店铺详情（设备类型/提示），再按第一个设备类型拿套餐 */
    fun openWasherStore(store: WasherStore) {
        if (token.isBlank()) return
        _state.update {
            it.copy(
                washerStoreOpen = true,
                washerStore = WasherStoreDetail(id = store.id, name = store.name, campus = store.campus),
                washerPrograms = emptyList(),
                washerSelProgram = 0,
                washerSelAddons = emptyMap(),
                washerDeviceTypeIdSel = 0,
                washerBusy = true,
            )
        }
        viewModelScope.launch {
            runCatching {
                val info = withContext(Dispatchers.IO) { api.washerStoreInfo(token, store.id) }
                val d = info.data as? JSONObject
                val deviceTags = d?.optJSONArray("deviceTags")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        a.optJSONObject(i)?.let { t ->
                            WasherDeviceTag(
                                deviceTypeId = t.optInt("deviceTypeId"),
                                name = t.optString("deviceTypeName"),
                                idle = t.optInt("idleNum"),
                                total = t.optInt("totalNum"),
                            )
                        }
                    }
                }.orEmpty()
                val notice = d?.optJSONObject("notification")?.optString("content").orEmpty()
                val firstType = deviceTags.firstOrNull()?.deviceTypeId ?: 1
                val prog = withContext(Dispatchers.IO) {
                    api.washerProgramsByStore(token, store.id, firstType)
                }
                val programs = parseWasherPrograms(prog.data as? JSONObject)
                // 等位时间 / 筒自洁在 devices/reserve 里，program/info 不带
                val reserve = runCatching {
                    withContext(Dispatchers.IO) { api.washerReserve(token, store.id, firstType) }
                }.getOrNull()
                val (waitMinutes, selfCleanId) = parseReserve(reserve?.data as? JSONObject)
                StoreLoadResult(deviceTags, notice, programs, waitMinutes, selfCleanId)
            }.onSuccess { (deviceTags, notice, programs, waitMinutes, selfCleanId) ->
                _state.update {
                    it.copy(
                        washerStore = WasherStoreDetail(
                            id = store.id,
                            name = store.name,
                            campus = store.campus,
                            deviceTags = deviceTags,
                            notice = notice,
                        ),
                        washerDeviceTypeIdSel = deviceTags.firstOrNull()?.deviceTypeId ?: 1,
                        washerPrograms = programs,
                        washerSelProgram = programs.firstOrNull()?.id ?: 0,
                        washerBusy = false,
                        washerWaitMinutes = waitMinutes,
                        washerSelfCleanId = selfCleanId,
                        washerSelfCleanOn = false,
                        washerDryMinutes = 0,
                        message = if (programs.isEmpty()) "这家店暂时没有可下单的套餐" else null,
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "店铺信息拉取失败") }
            }
        }
    }

    fun closeWasherStore() = _state.update {
        it.copy(washerStoreOpen = false, washerStore = null, washerSelAddons = emptyMap())
    }

    /** 切换设备类型（波轮机 / 烘干机）后重新拉套餐 */
    fun selectWasherDeviceType(deviceTypeId: Int) {
        val storeId = _state.value.washerStore?.id ?: return
        if (token.isBlank() || deviceTypeId == _state.value.washerDeviceTypeIdSel) return
        _state.update { it.copy(washerDeviceTypeIdSel = deviceTypeId, washerBusy = true, washerSelAddons = emptyMap()) }
        viewModelScope.launch {
            runCatching {
                val prog = withContext(Dispatchers.IO) {
                    api.washerProgramsByStore(token, storeId, deviceTypeId)
                }
                parseWasherPrograms(prog.data as? JSONObject)
            }.onSuccess { programs ->
                _state.update {
                    it.copy(
                        washerPrograms = programs,
                        washerSelProgram = programs.firstOrNull()?.id ?: 0,
                        washerBusy = false,
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "套餐拉取失败") }
            }
        }
    }

    fun selectWasherProgram(id: Long) = _state.update { it.copy(washerSelProgram = id) }

    /** 筒自洁开关（部分店的机器支持，optionId 来自 devices/reserve 的 feature） */
    fun setWasherSelfClean(on: Boolean) = _state.update { it.copy(washerSelfCleanOn = on) }

    /** 烘干时长切换 */
    fun setWasherDryMinutes(minutes: Int) = _state.update { it.copy(washerDryMinutes = minutes) }

    /** 加购：同一个 key 再点一次同一档 = 取消 */
    fun toggleWasherAddon(key: String, optionId: Int) = _state.update { st ->
        val cur = st.washerSelAddons[key] ?: 0
        val next = if (cur == optionId) 0 else optionId
        st.copy(washerSelAddons = st.washerSelAddons + (key to next))
    }

    /**
     * 店铺下单。
     *
     * 请求体来自官方 reservation.js 的「立即下单」：
     *   {type, deviceTypeId, deviceId, deviceWashModelId, storeId, <加购 key>: <规格 id>}
     * 店铺下单时 deviceId 传空串，由服务端挑一台空闲机器。
     */
    fun submitWasherStoreOrder() {
        val s = _state.value
        val store = s.washerStore ?: return
        val prog = s.washerPrograms.firstOrNull { it.id == s.washerSelProgram }
            ?: s.washerPrograms.firstOrNull() ?: return
        if (token.isBlank()) {
            note("先登录 U净")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            runCatching {
                val body = JSONObject()
                    .put("type", 1)
                    .put("deviceTypeId", s.washerDeviceTypeIdSel)
                    .put("deviceId", "")
                    .put("deviceWashModelId", prog.id)
                    .put("storeId", store.id)
                s.washerSelAddons.forEach { (k, v) -> if (v > 0) body.put(k, v) }
                // 筒自洁与烘干：官方下单体里就是这两个字段名
                if (s.washerSelfCleanOn && s.washerSelfCleanId > 0) body.put("selfCleanId", s.washerSelfCleanId)
                if (s.washerDryMinutes > 0) body.put("dryTime", s.washerDryMinutes / 10)
                withContext(Dispatchers.IO) { api.washerCreateOrder(token, body) }
            }.onSuccess { r ->
                if (r.code == 0) {
                    val d = r.data as? JSONObject
                    val oid = d?.optString("orderId").orEmpty().ifBlank { d?.optString("id").orEmpty() }
                    _state.update {
                        it.copy(
                            washerBusy = false,
                            washerOrderId = oid,
                            washerOrderOpen = true,
                            message = "已下单",
                        )
                    }
                    // ★ 建单后不再自动拉支付参数：由用户自己点「去支付」
                    loadWasherRunning()
                } else {
                    _state.update { it.copy(washerBusy = false, message = r.message.ifBlank { "下单失败" }) }
                }
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "下单失败") }
            }
        }
    }

    /**
     * 拉「全校」洗衣房：按楼栋关键字（东苑/西苑/北苑/南苑）枚举，每个词分页拉满。
     *
     * 一次要打 4 个关键字 × 若干页，每次进来都重拉就是几秒白屏。
     * 所以先落一份本地缓存（files/ujing_washer_stores.json）：
     *   · 进页面先把缓存铺上去，立刻能看到、能点；
     *   · 缓存 30 分钟内、且不是手动刷新 → 一个请求都不发；
     *   · 过期或手动刷新 → 后台拉一次，回来替换列表并覆盖缓存。
     */
    fun loadCampusStores(force: Boolean = false) {
        if (token.isBlank()) {
            note("先登录 U净")
            return
        }

        val empty = _state.value.washerStores.isEmpty()
        var cachedCount = 0
        if (empty) {
            val (cached, at) = readStoresCache()
            cachedCount = cached.size
            if (cached.isNotEmpty()) {
                _state.update {
                    it.copy(
                        washerStores = cached,
                        washerStoresLoaded = true,
                        washerStoresBusy = false,
                    )
                }
                Log.i(TAG_STORES, "缓存铺列表 ${cached.size} 家（${(System.currentTimeMillis() - at) / 1000}s 前拉的）")
                if (!force && System.currentTimeMillis() - at < STORES_CACHE_TTL_MS) return
            }
        } else if (!force) {
            // 已经有一份（内存或刚铺的缓存），不强制刷新就不再打网络
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(washerStoresBusy = true, washerStoresExpanded = false) }
            val lat = _state.value.washerLat.takeIf { it != 0.0 } ?: 39.060886
            val lon = _state.value.washerLon.takeIf { it != 0.0 } ?: 117.107388
            val merged = LinkedHashMap<String, WasherStore>()
            val t0 = SystemClock.elapsedRealtime()
            runCatching {
                for (block in listOf("东苑", "西苑", "北苑", "南苑")) {
                    var page = 1
                    while (page <= 6) {
                        val r = withContext(Dispatchers.IO) {
                            api.nearStores(token, lat, lon, page = page, size = 50, scope = 20000, keyword = block)
                        }
                        if (r.code != 0) break
                        val arr = (r.data as? JSONObject)?.optJSONArray("storeList") ?: break
                        val n = arr.length()
                        for (i in 0 until n) {
                            val o = arr.optJSONObject(i) ?: continue
                            val tags = o.optJSONArray("storeInfo")?.let { a ->
                                (0 until a.length()).mapNotNull { j ->
                                    a.optJSONObject(j)?.let { tg ->
                                        WasherStoreTag(tg.optString("name"), tg.optInt("access"), tg.optInt("num"))
                                    }
                                }
                            }.orEmpty()
                            val st = WasherStore(
                                id = o.optString("id"),
                                name = o.optString("name"),
                                campus = o.optJSONObject("serviceSubject")?.optString("name").orEmpty(),
                                distanceKm = o.optDouble("distance", 0.0),
                                tags = tags,
                            )
                            merged[st.id] = st
                        }
                        if (n < 50) break
                        page++
                    }
                }
            }.onFailure { e ->
                _state.update { it.copy(washerStoresBusy = false, message = e.message ?: "校园门店拉取失败") }
                return@launch
            }
            val list = merged.values.sortedBy { s2 -> s2.name }
            Log.i(TAG_STORES, "全网拉取 ${list.size} 家，耗时 ${SystemClock.elapsedRealtime() - t0}ms（缓存命中时这里不会执行）")
            if (list.isNotEmpty()) saveStoresCache(list)
            _state.update {
                it.copy(
                    washerStores = if (list.isEmpty()) it.washerStores else list,
                    washerStoresBusy = false,
                    washerStoresLoaded = true,
                    washerStoresMore = false,
                    message = if (list.isEmpty()) {
                        if (cachedCount > 0) null else "没拉到门店，稍后再试"
                    } else null,
                )
            }
        }
    }

    /** 读缓存：返回列表与写入时间（毫秒） */
    private fun readStoresCache(): Pair<List<WasherStore>, Long> = runCatching {
        val raw = store.storesCacheRaw()
        if (raw.isBlank()) return@runCatching emptyList<WasherStore>() to 0L
        val o = JSONObject(raw)
        val arr = o.optJSONArray("stores") ?: JSONArray()
        val list = (0 until arr.length()).mapNotNull { i ->
            val st = arr.optJSONObject(i) ?: return@mapNotNull null
            val tags = st.optJSONArray("tags")?.let { a ->
                (0 until a.length()).mapNotNull { j ->
                    a.optJSONObject(j)?.let { t ->
                        WasherStoreTag(t.optString("name"), t.optInt("idle"), t.optInt("total"))
                    }
                }
            }.orEmpty()
            WasherStore(
                id = st.optString("id"),
                name = st.optString("name"),
                campus = st.optString("campus"),
                distanceKm = st.optDouble("distance", 0.0),
                tags = tags,
            )
        }
        list to o.optLong("at", 0L)
    }.getOrDefault(emptyList<WasherStore>() to 0L)

    private fun saveStoresCache(list: List<WasherStore>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { st ->
                val tags = JSONArray()
                st.tags.forEach { t ->
                    tags.put(JSONObject().put("name", t.name).put("idle", t.idle).put("total", t.total))
                }
                arr.put(
                    JSONObject()
                        .put("id", st.id)
                        .put("name", st.name)
                        .put("campus", st.campus)
                        .put("distance", st.distanceKm)
                        .put("tags", tags),
                )
            }
            store.saveStoresCacheRaw(
                JSONObject().put("at", System.currentTimeMillis()).put("stores", arr).toString(),
            )
        }
    }

    /** 附近列表翻页：page+1 追加 */
    /** 收藏 / 取消收藏某家店 */
    fun toggleWasherFav(storeId: String) {
        if (storeId.isBlank()) return
        val next = _state.value.washerFavs.let { if (storeId in it) it - storeId else it + storeId }
        store.saveFavs(next)
        _state.update { it.copy(washerFavs = next) }
    }

    /** 附近列表：默认只显示三家，展开看全部 */
    fun setWasherStoreFilter(name: String) = _state.update {
        it.copy(washerStoreFilter = if (it.washerStoreFilter == name) "" else name)
    }

    fun toggleWasherStoresExpanded() = _state.update { it.copy(washerStoresExpanded = !it.washerStoresExpanded) }

    /** 记录这次定位有多旧（界面用来提示「定位偏旧」） */
    fun setWasherLocating(b: Boolean) = _state.update { it.copy(washerLocating = b) }

    fun noteLocation(ageMs: Long, accuracyM: Float) = _state.update {
        it.copy(washerLocationAgeMs = ageMs, washerLocationAccuracyM = accuracyM)
    }

    fun loadMoreWasherStores(lat: Double, lont: Double) {
        val st = _state.value
        if (token.isBlank() || st.washerStoresLoadingMore || !st.washerStoresMore) return
        val nextPage = st.washerStoresPage + 1
        _state.update { it.copy(washerStoresLoadingMore = true) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.nearStores(token, lat, lont, page = nextPage) }
            }.onSuccess { r ->
                val arr = (r.data as? JSONObject)?.optJSONArray("storeList") ?: JSONArray()
                val more = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val tags = o.optJSONArray("storeInfo")?.let { a ->
                        (0 until a.length()).mapNotNull { j ->
                            a.optJSONObject(j)?.let { t ->
                                WasherStoreTag(t.optString("name"), t.optInt("access"), t.optInt("num"))
                            }
                        }
                    }.orEmpty()
                    WasherStore(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        campus = o.optJSONObject("serviceSubject")?.optString("name").orEmpty(),
                        distanceKm = o.optDouble("distance", 0.0),
                        tags = tags,
                    )
                }
                _state.update {
                    it.copy(
                        washerStores = it.washerStores + more.filter { m -> it.washerStores.none { s2 -> s2.id == m.id } },
                        washerStoresPage = nextPage,
                        washerStoresMore = more.isNotEmpty(),
                        washerStoresLoadingMore = false,
                    )
                }
            }.onFailure {
                _state.update { it.copy(washerStoresLoadingMore = false, washerStoresMore = false) }
            }
        }
    }

    // ── 洗衣订单：进度 / 控制 / 支付 / 取消 ──────────────────────────────

    fun openWasherOrder() {
        _state.update { it.copy(washerOrderOpen = true) }
        loadWasherRunning()
    }

    fun closeWasherOrder() = _state.update { it.copy(washerOrderOpen = false) }

    /** 订单页支付方式单选：alipay / ticket */
    fun selectWasherPayMethod(method: String) =
        _state.update { it.copy(washerPayMethod = method, message = null) }

    /** 拉「最近一台在跑的机器」；没有订单时服务端返回全空字段，这里归一成 null */
    fun loadWasherRunning() {
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerRunningBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) { api.washerLastRunning(token) }
            }.onSuccess { r ->
                val d = r.data as? JSONObject ?: JSONObject()
                val oid = d.optLong("orderId", 0L)
                val running = if (oid <= 0L) null else WasherRunning(
                    orderId = oid,
                    status = d.optString("status"),
                    statusRemark = d.optString("statusRemark"),
                    remainTime = d.optInt("remainTime", 0),
                    payFlag = d.optInt("payFlag", 0),
                    workModel = d.optString("workModel"),
                    deviceNo = d.optString("deviceNo"),
                    storeName = d.optString("storeName"),
                    deviceTypeName = d.optString("deviceTypeName"),
                    // 金额字段各店不一样，按优先级捞一个能用的；都没有就 null
                    payPrice = listOf("payPrice", "orderPrice", "price", "totalPrice")
                        .firstNotNullOfOrNull { k ->
                            when (val v = d.opt(k)) {
                                is Number -> v.toDouble()
                                is String -> v.toDoubleOrNull()
                                else -> null
                            }
                        }?.takeIf { it > 0.0 },
                )
                _state.update { it.copy(washerRunning = running, washerRunningBusy = false) }
            }.onFailure {
                _state.update { it.copy(washerRunningBusy = false) }
            }
        }
    }

    /**
     * 控制订单：start / stop / continue / restart / selfClean。
     * 成功后立刻刷新一次状态，按钮文案跟着服务端状态走。
     */
    fun washerControl(action: String) {
        val oid = _state.value.washerRunning?.orderId ?: return
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) { api.washerControl(token, oid.toString(), action) }
            }.onSuccess { r ->
                _state.update {
                    it.copy(
                        washerBusy = false,
                        message = if (r.code == 0) controlDoneText(action) else r.message.ifBlank { "操作失败" },
                    )
                }
                loadWasherRunning()
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "操作失败") }
            }
        }
    }

    /** 取消订单（未支付 / 待启动都走这里） */
    fun cancelWasherOrder() {
        val oid = _state.value.washerRunning?.orderId?.toString()
            ?: _state.value.washerOrderId.takeIf { it.isNotBlank() }
            ?: return
        if (token.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) { api.washerCancelOrder(token, oid) }
            }.onSuccess { r ->
                _state.update {
                    it.copy(
                        washerBusy = false,
                        washerOrderId = "",
                        // 服务端成功时通常不带文案；万一回的是纯文本，就把它原样显示出来，
                        // 免得我们替它编一句「已取消」把真实结果盖掉
                        message = if (r.code == 0) r.message.ifBlank { "已取消订单" }
                        else r.message.ifBlank { "取消失败（${r.code}）" },
                    )
                }
                loadWasherRunning()
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "取消失败") }
            }
        }
    }

    /** 已支付回调：刷新状态即可（服务端 payFlag 会变 1） */
    /**
     * 用店铺小票余额付这单（channel=ticketPay）。
     *
     * 服务端行为：
     *   余额不足 → 2317「店铺小票余额不足，请先充值」
     *   余额够   → 直接扣，返回 skipPay / jumpToQuery（不需要拉起外部 App）
     */
    fun payWasherByTicket() {
        val oid = (_state.value.washerRunning?.orderId?.toString()?.takeIf { it != "0" }
            ?: _state.value.washerOrderId).orEmpty()
        if (token.isBlank() || oid.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) { api.washerPayArgs(token, oid, "ticketPay", branchType = 0) }
            }.onSuccess { r ->
                when {
                    r.code == 2317 -> _state.update {
                        it.copy(washerBusy = false, message = r.message.ifBlank { "店铺小票余额不足，请先充值" })
                    }
                    r.code != 0 -> _state.update {
                        it.copy(washerBusy = false, message = r.message.ifBlank { "小票支付失败（${r.code}）" })
                    }
                    else -> {
                        val d = r.data as? JSONObject
                        val pi = d?.optJSONObject("payInfo")
                        val url = pi?.optString("url").orEmpty().ifBlank { d?.optString("url").orEmpty() }
                        val info = pi?.optString("orderInfo").orEmpty().ifBlank { d?.optString("orderInfo").orEmpty() }
                        val skip = d?.optBoolean("skipPay", false) ?: false
                        val jump = d?.optBoolean("jumpToQuery", false) ?: false
                        when {
                            info.isNotBlank() -> _state.update {
                                it.copy(washerBusy = false, washerPayOrderInfo = info, washerPayOrderId = oid)
                            }
                            url.isNotBlank() -> _state.update {
                                it.copy(washerBusy = false, washerPayUrl = url, washerPayOrderId = oid)
                            }
                            skip || jump -> {
                                _state.update { it.copy(washerBusy = false, message = "小票支付成功") }
                                loadWasherRunning()
                                refreshBalance()
                            }
                            else -> _state.update {
                                it.copy(washerBusy = false, message = "小票支付未返回结果，稍后刷新看看")
                            }
                        }
                    }
                }
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "小票支付失败") }
            }
        }
    }

    fun onWasherPaid() {
        val oid = _state.value.washerPayOrderId.ifBlank {
            _state.value.washerRunning?.orderId?.toString().orEmpty()
        }
        val ch = _state.value.washerPayChannel.ifBlank { "alipay" }
        _state.update {
            it.copy(washerPayOrderInfo = "", washerPayUrl = "", washerPayOrderId = "", message = "支付成功")
        }
        // 向服务端回执（失败不影响本地判断）
        viewModelScope.launch {
            if (oid.isNotBlank() && token.isNotBlank()) {
                runCatching { withContext(Dispatchers.IO) { api.payStatusCommon(token, oid, ch) } }
            }
            loadWasherRunning()
        }
    }

    fun consumeWasherPayUrl() = _state.update { it.copy(washerPayUrl = "") }

    fun onWasherPayFailed(msg: String) {
        _state.update { it.copy(washerPayOrderInfo = "", washerPayOrderId = "", message = msg) }
    }

    /**
     * 拉支付参数（未支付时补付用），链路对齐官方收银台 / UjingMini：
     *   1. payment/methods 带 orderId → 拿「这一单」的渠道列表，取默认渠道 + branchType；
     *   2. payment/arguments(channel, orderId, payVersion, branchType, chooseSign)；
     *   3. 响应三分支：payInfo.orderInfo（App 支付串）/ url（授权页）/ skipPay / jumpToQuery。
     * jumpToQuery 时轮询 app/payment/{id}/lastPayStatus，status=="3" 即成功。
     */
    fun fetchWasherPayArgs(orderId: String) {
        if (token.isBlank() || orderId.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            val outcome = runCatching {
                val methods = withContext(Dispatchers.IO) { api.payMethods(token, orderId) }
                val channels = (methods.data as? JSONObject)?.optJSONArray("channels")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                        .filter { !it.optBoolean("needUpgrade") }
                }.orEmpty()
                // 渠道不是「默认」最好：官方收银台默认 unionPay（云闪付），
                // 那玩意要自己的 SDK，而且服务端对它根本不签 orderInfo ——
                // 只回一个空 payInfo，界面就变成
                // 「服务端没有签发支付串（渠道 unionPay）」。
                // 按「点了能直接拉起」的顺序挑：支付宝（F2F 优先）→ 小票余额。
                val preferred = listOf("alipayF2F", "alipay", "ticketPay")
                val chosen = preferred.firstNotNullOfOrNull { p ->
                    channels.firstOrNull { it.optString("channel").equals(p, ignoreCase = true) }
                } ?: channels.firstOrNull { it.optString("channel") in preferred }
                if (chosen == null) error(
                    "这单没有能直接付款的渠道（服务端只给了 " +
                        channels.joinToString(" / ") { it.optString("channel") } + "）"
                )
                val channel = chosen.optString("channel").ifBlank { "alipayF2F" }
                val branch = chosen?.optInt("branchType", 0) ?: 0
                val signed = chosen?.optBoolean("isPaymentSignAgreen", false) == true ||
                    chosen?.optBoolean("paymentSigned", false) == true
                val r = withContext(Dispatchers.IO) {
                    api.washerPayArgs(
                        token = token,
                        orderId = orderId,
                        channel = channel,
                        branchType = branch,
                        chooseSign = if (signed) 1 else 0,
                    )
                }
                if (r.code != 0) error(r.message.ifBlank { "渠道 $channel 返回 ${r.code}" })
                val d = r.data as? JSONObject
                val pi = d?.optJSONObject("payInfo")
                PayResult(
                    payInfo = pi?.optString("orderInfo").orEmpty().ifBlank { d?.optString("orderInfo").orEmpty() },
                    payUrl = pi?.optString("url").orEmpty().ifBlank { d?.optString("url").orEmpty() },
                    skipPay = d?.optBoolean("skipPay", false) ?: false,
                    jumpToQuery = d?.optBoolean("jumpToQuery", false) ?: false,
                    channel = channel,
                )
            }
            outcome.onSuccess { res ->
                _state.update { it.copy(washerBusy = false, washerPayChannel = res.channel) }
                when {
                    res.payInfo.isNotBlank() -> _state.update {
                        it.copy(washerPayOrderInfo = res.payInfo, washerPayOrderId = orderId)
                    }
                    res.payUrl.isNotBlank() -> _state.update {
                        it.copy(washerPayUrl = res.payUrl, washerPayOrderId = orderId)
                    }
                    res.skipPay -> {
                        _state.update { it.copy(message = "这单已免密扣款，正在刷新订单") }
                        loadWasherRunning()
                    }
                    res.jumpToQuery -> pollWasherPayStatus(orderId)
                    else -> _state.update {
                        it.copy(message = "渠道 ${res.channel} 没回支付串，换小票余额试试")
                    }
                }
            }.onFailure { e ->
                _state.update { it.copy(washerBusy = false, message = e.message ?: "取支付参数失败") }
            }
        }
    }

    /** 轮询支付结果：最多 5 次 × 1.5 秒，status=="3" 即成功 */
    private fun pollWasherPayStatus(orderId: String) {
        viewModelScope.launch {
            repeat(5) {
                delay(1500)
                val st = runCatching {
                    withContext(Dispatchers.IO) { api.lastPayStatus(token, orderId) }
                }.getOrNull()?.let { (it.data as? JSONObject)?.optString("status") }
                if (st == "3") {
                    _state.update { it.copy(message = "支付成功") }
                    loadWasherRunning()
                    return@launch
                }
            }
            _state.update { it.copy(message = "支付结果还没确认，稍后刷新看看") }
            loadWasherRunning()
        }
    }

    private fun controlDoneText(action: String): String = when (action) {
        "start" -> "已启动洗衣"
        "stop" -> "已暂停"
        "continue" -> "已继续"
        "restart" -> "已重新启动"
        "selfClean" -> "已开始筒自洁"
        else -> "已提交"
    }

    /** devices/reserve → (等位分钟, 筒自洁 optionId) */
    private fun parseReserve(data: JSONObject?): Pair<Int, Int> {
        val dev = data?.optJSONArray("devices")?.optJSONObject(0) ?: return 0 to 0
        val wait = dev.optJSONObject("device")?.optInt("waitTime", 0) ?: 0
        var selfCleanId = 0
        dev.optJSONArray("feature")?.let { arr ->
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                if (f.optString("key") == "selfCleanId") {
                    val os = f.optJSONArray("options")
                    if (os != null) {
                        for (k in 0 until os.length()) {
                            val id = os.optJSONObject(k)?.optInt("id", 0) ?: 0
                            if (id > 0) { selfCleanId = id; break }
                        }
                    }
                }
            }
        }
        return wait to selfCleanId
    }

    /** 解析 deviceWashModel[]：套餐 + 加购（洗衣液/除菌液） */
    private fun parseWasherPrograms(data: JSONObject?): List<WasherProgram> {
        val arr = data?.optJSONArray("deviceWashModel") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (o.optInt("hide", 0) == 1) return@mapNotNull null
            val addons = o.optJSONObject("additionDevices")
                ?.optJSONArray("washingPartnerFeature")?.let { a ->
                    (0 until a.length()).mapNotNull { j ->
                        val f = a.optJSONObject(j) ?: return@mapNotNull null
                        val opts = f.optJSONArray("options")?.let { os ->
                            (0 until os.length()).mapNotNull { k ->
                                os.optJSONObject(k)?.let { op ->
                                    WasherAddonOption(
                                        id = op.optInt("id"),
                                        name = op.optString("name"),
                                        priceFen = op.optInt("price"),
                                    )
                                }
                            }
                        }.orEmpty()
                        WasherAddon(
                            key = f.optString("key"),
                            name = f.optString("name"),
                            options = opts,
                            tags = f.optJSONArray("tags")?.let { ts ->
                                (0 until ts.length()).map { ts.optString(it) }
                            }.orEmpty(),
                            tip = f.optString("tip"),
                        )
                    }
                }.orEmpty()
            // 烘干机才有：additionDryTime.options 是可选分钟数
            val dryOptions = o.optJSONObject("additionDryTime")?.optJSONArray("options")?.let { arr ->
                (0 until arr.length()).mapNotNull { k -> arr.optInt(k, 0).takeIf { it > 0 } }
            }.orEmpty()
            WasherProgram(
                id = o.optLong("workModelId"),
                name = o.optString("workModelName"),
                basePriceFen = o.optInt("basePrice"),
                minutes = o.optInt("time"),
                extraParams = JSONObject(),
                tags = o.optJSONArray("tags")?.let { ts ->
                    (0 until ts.length()).map { ts.optString(it) }
                }.orEmpty(),
                desc = o.optString("description"),
                addons = addons,
                dryOptions = dryOptions,
            )
        }
    }

    fun startWasher(program: WasherProgram) {
        val s = _state.value
        if (token.isBlank() || s.washerDeviceId.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(washerBusy = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    val body = JSONObject()
                        .put("type", 1)
                        .put("deviceTypeId", s.washerDeviceTypeId)
                        .put("deviceId", s.washerDeviceId)
                        .put("deviceWashModelId", program.id)
                        .put("storeId", s.washerStoreId)
                    // additionParams 的 key 直接作为字段名（如 washTemperatureId）
                    program.extraParams.optJSONArray("additionParams")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val p = arr.optJSONObject(i) ?: continue
                            val key = p.optString("key")
                            val opt = p.optJSONArray("options")?.optJSONObject(0)
                            val id = opt?.optLong("id") ?: continue
                            if (key.isNotBlank()) body.put(key, id)
                        }
                    }
                    api.washerCreateOrder(token, body)
                }
            }.onSuccess { r ->
                if (r.accepted) {
                    val oid = (r.obj?.optString("orderId")).orEmpty()
                    _state.update {
                        it.copy(washerBusy = false, washerOrderId = oid, message = "已下单，请在设备上确认")
                    }
                } else {
                    _state.update { it.copy(washerBusy = false, message = r.message.ifBlank { "下单失败" }) }
                }
            }.onFailure { fail(it) }
        }
    }

    class Factory(private val store: UJingStore) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            UJingViewModel(store) as T
    }
}
