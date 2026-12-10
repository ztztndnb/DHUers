@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.schedule.rachelding.ui.freeclassroom

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.local.AppSettings
import com.schedule.rachelding.ui.study.CaptchaDialog
import com.schedule.rachelding.ui.study.UrpLoader
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.BrandGreenSoft
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import com.schedule.rachelding.ui.theme.appBackground
import com.schedule.rachelding.ui.theme.cds.CdsBrand
import com.schedule.rachelding.ui.theme.cds.CdsBorder
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsLayout
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File

private data class Campus(val no: String, val name: String)

private val CAMPUSES = listOf(
    Campus("02", "东区"),
    Campus("01", "西区"),
    Campus("03", "北区"),
    Campus("04", "师范大学校区"),
)
private val DAY_OPTIONS = listOf(0 to "今天", 1 to "明天", 2 to "后天")

/** 节次按两节一组，最多 10 节 */
private val SECTION_GROUPS = listOf(1..2, 3..4, 5..6, 7..8, 9..10)

private const val TAB_CAMPUS = 0
private const val TAB_DAY = 1
private const val TAB_SECTION = 2

/**
 * 骨架屏兜底时间点。
 *
 * ★ 为什么要单独计时：骨架屏的显示条件只有 loader.loading，
 *   而 loading 只能由「Chaquopy 那次阻塞调用返回」来复位。教务侧一次抓取要走
 *   POST 切校区 + GET 取数据（各自还可能回落成 urlopen 再走一遍），全是最长 10s
 *   的 socket 超时；旧代码还在外层串行补两次重试 —— 失败路径最坏能拖到几分钟，
 *   期间界面就是一块永远脉动的灰块（实测一次 NEED_CAPTCHA 判定本身就要 11~23s）。
 *   阻塞的 JNI 调用无法被协程中断，所以 UI 兜底必须独立于它计时。
 */
private const val SLOW_HINT_MS = 6_000L

/** 18s 一定给结论：撤骨架屏 + 错误卡（重试 / 重新登录）。 */
private const val LOAD_TIMEOUT_MS = 18_000L

/** 兜底之后再过 1s 才让 withTimeoutOrNull 取消尝试序列，保证看门狗的文案先落地。 */
private const val LOAD_CANCEL_MS = LOAD_TIMEOUT_MS + 1_000L

/**
 * 磁盘缓存的保鲜期。
 *
 * 内存 cache 只在进程内有效，退出即销毁，冷启动进页面永远是一块灰骨架。
 * 空闲教室的口径是「这一节有没有空」，6 小时内的数据基本还对得上；
 * 更旧的直接不显示，免得把过期空教室当成现在有空。
 */
private const val DISK_CACHE_TTL_MS = 6 * 60 * 60 * 1000L

/**
 * 把抓取异常翻成能区分的文案。
 *
 * 旧代码 `catch (e: Exception) { null }` 把所有异常吞成同一句「读取失败，请重试」，
 * 用户分不清是网断了、教务超时，还是会话失效该重新登录。
 */
private fun classroomErrorText(e: Throwable): String {
    val m = e.message.orEmpty()
    val low = m.lowercase()
    return when {
        low.contains("need_captcha") -> "教务会话已失效，请重新登录"
        low.contains("timed out") || low.contains("timeout") || low.contains("timed_out") ->
            "连接教务超时，请重试"
        e is java.net.SocketTimeoutException -> "连接教务超时，请重试"
        e is java.net.UnknownHostException || e is java.net.ConnectException -> "网络不可用，请检查网络后重试"
        low.contains("unreachable") || low.contains("refused") -> "连接教务失败，请重试"
        m.isBlank() -> "读取失败，请重试"
        else -> "读取失败：" + m.take(60)
    }
}

private fun buildingKey(b: UrpRepository.FreeBuilding): String = b.no + "|" + b.name

/** 楼内教室：先按区（A/B/C…，无字母的排最后），区内按楼层从低到高，再按教室号升序 */
private fun sortRoomRows(rooms: List<UrpRepository.FreeRoom>): List<UrpRepository.FreeRoom> =
    rooms.sortedWith(
        compareBy(
            { r -> r.classroom.takeWhile { it.isLetter() }.uppercase().ifEmpty { "~" } }, // 区：A→B→C…，无字母最后
            { r -> r.floor.toIntOrNull() ?: 0 },                                            // 楼层 1→2→3→4
            { r -> r.classroom },                                                          // 同区同层按教室号
        )
    )

/** 整个列表逐栋排序（全量路径用；单栋懒加载用 [sortRoomRows]） */
private fun sortRooms(list: List<UrpRepository.FreeBuilding>): List<UrpRepository.FreeBuilding> =
    list.map { b -> b.copy(rooms = sortRoomRows(b.rooms)) }

/** 单栋教室缓存键：校区|楼栋|节次|日期（任一维度变了都得重新拉） */
private fun roomCacheKey(campusNo: String, buildingNo: String, sections: String, dayplus: Int) =
    "$campusNo|$buildingNo|$sections|$dayplus"

/**
 * 展开到第几栋就回落「一次拉全量」。
 *
 * ★ 为什么不是一直按栋拉：单栋 188~246ms 确实比全量便宜，但那是第一栋；
 *   用户要是挨个展开十几栋，累计就是三四秒，反而不如一次全量（实测全量 966ms）。
 */
private const val LAZY_EXPAND_LIMIT = 4
private fun dayLabel(dayplus: Int): String = DAY_OPTIONS.firstOrNull { it.first == dayplus }?.second ?: "今天"
private fun groupShort(r: IntRange): String = "${r.first}-${r.last}"

/** 选中的组区间（end<start 视为只选一组） */
private fun groupsRange(start: Int, end: Int): IntRange =
    if (end < start) start..start else start..end

/** 组区间 -> 节次字符串，如 组0..2 => "1,2,3,4,5,6" */
private fun buildSections(start: Int, end: Int): String =
    groupsRange(start, end).flatMap { SECTION_GROUPS[it].toList() }.joinToString(",")

/** 组区间 -> 展示，如 "1-6节" / 单组 "1-2节" */
private fun rangeLabel(start: Int, end: Int): String {
    val r = groupsRange(start, end)
    val a = SECTION_GROUPS[r.first].first
    val b = SECTION_GROUPS[r.last].last
    return "$a-${b}节"
}

/**
 * 空闲教室（原生）。
 * 顶栏（标题，右上角刷新）+ 一行筛选胶囊（点哪个弹对应选择）+ 满屏可拖动楼栋列表。
 * 节次：两节一组（1-2/3-4/…/9-10），**抄座位预约的时间段选择**——点开始组、再点结束组选一段连续组。
 * 切筛选时显示骨架屏，避免「等待→突然改变」。楼栋默认折叠，长按整块拖动排序。
 */
@Composable
fun FreeClassroomScreen(
    urp: UrpRepository?,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val loader = remember(urp) { UrpLoader(urp, scope, context.applicationContext) }

    val effectiveBase = remember(settings.studyBaseUrl, settings.baseUrl) {
        settings.studyBaseUrl.ifBlank { settings.baseUrl }
    }
    val isTgu = effectiveBase.contains("tiangong", ignoreCase = true)
    val schoolName = when {
        effectiveBase.contains("dhu.edu.cn", ignoreCase = true) -> "东华大学"
        effectiveBase.contains("tiangong", ignoreCase = true) -> "天津工业大学"
        effectiveBase.contains("222.217.195.24") || effectiveBase.contains("wzzy", true) -> "梧州职业学院"
        else -> "当前学校"
    }

    var campus by remember { mutableStateOf(CAMPUSES[0]) }
    var dayplus by remember { mutableIntStateOf(0) }
    var gStart by remember { mutableIntStateOf(0) }
    var gEnd by remember { mutableIntStateOf(-1) }
    val sections = remember(gStart, gEnd) { buildSections(gStart, gEnd) }

    var shown by remember { mutableStateOf<List<UrpRepository.FreeBuilding>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    /** 骨架屏已经等了 6s 还没结果（提示「教务响应较慢」） */
    var slowHint by remember { mutableStateOf(false) }
    /**
     * 正在刷新，但屏幕上已经有上一次的结果。
     *
     * ★ 为什么不复用 [UrpLoader.loading]：loading = true 会盖骨架屏，用户切个节次
     *   就被清屏重等一次；而旧数据（同校区、同一天）其实还能看。改成保留列表 +
     *   顶部一行「正在刷新…」，体验上连续得多。
     * ★ 切校区不适用：旧数据是别的校区的教室，保留会误导，仍然清空并盖骨架屏。
     */
    var refreshing by remember { mutableStateOf(false) }
    /**
     * 抓取序号守卫。
     *
     * ★ Chaquopy 那次阻塞调用无法被协程取消，旧请求一定会跑完并「晚到」；
     *   没有守卫时，晚到的旧结果会把新筛选的结果覆盖掉（真机日志里同一时刻
     *   有多条并发抓取互相踩 session）。每次进入抓取 ++，回来时对不上就只写缓存、
     *   不碰任何界面状态。
     */
    var fetchSeq by remember { mutableIntStateOf(0) }
    var totalRooms by remember { mutableIntStateOf(0) }
    var actualCampus by remember { mutableStateOf("") }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val cache = remember { mutableStateMapOf<String, UrpRepository.Result<*>>() }
    var lastCampusNo by remember { mutableStateOf<String?>(null) }

    /** 楼栋占位缓存：校区号 -> 只有编号名字、没有教室的楼栋（切节次/日期不用重拉这张表） */
    val buildingCache = remember { mutableStateMapOf<String, List<UrpRepository.FreeBuilding>>() }
    /** 单栋教室缓存，键见 [roomCacheKey] */
    val roomCache = remember { mutableStateMapOf<String, List<UrpRepository.FreeRoom>>() }
    /** 正在拉取的楼栋编号（该栋内部显示一个小 loading，不影响其它栋） */
    val loadingBuildings = remember { mutableStateMapOf<String, Boolean>() }
    /** 本次 (校区,节次,日期) 下展开过的楼栋；达到 [LAZY_EXPAND_LIMIT] 就用一次全量替换整个列表 */
    val expandedBuildings = remember { mutableStateMapOf<String, Boolean>() }
    /** true = 屏幕上只有楼栋占位、教室按栋懒加载；false = 已经拿过全量 */
    var lazyMode by remember { mutableStateOf(true) }
    /** 当前 shown 的楼栋表属于哪个校区（null = 没有楼栋表，或已经是全量结果） */
    var listCampus by remember { mutableStateOf<String?>(null) }

    var sheetOpen by remember { mutableStateOf(false) }
    var sheetTab by remember { mutableIntStateOf(TAB_CAMPUS) }

    BackHandler(enabled = true) { onBack() }

    fun orderFile(no: String) = File(context.filesDir, "free_classroom_order_$no.txt")

    fun sortBySaved(list: List<UrpRepository.FreeBuilding>, no: String): List<UrpRepository.FreeBuilding> {
        val order = runCatching {
            orderFile(no).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()
        }.getOrDefault(emptyList())
        if (order.isEmpty()) return list
        val idx = order.withIndex().associate { it.value to it.index }
        return list.sortedBy { idx[buildingKey(it)] ?: Int.MAX_VALUE }
    }

    fun persistOrder() {
        runCatching { orderFile(campus.no).writeText(shown.joinToString("\n") { buildingKey(it) }) }
    }

    fun cacheFile(key: String) =
        File(context.filesDir, "free_classroom_cache_" + key.replace('|', '_') + ".json")

    /**
     * 读磁盘缓存。文件不存在 / 超过 6 小时 / JSON 坏掉，一律返回 null。
     *
     * 缓存只是加速手段，解析失败绝不能把异常抛到主流程里去（否则冷启动直接白屏）。
     */
    fun readDiskCache(key: String): UrpRepository.Result<*>? {
        return try {
            val f = cacheFile(key)
            if (!f.exists()) return null
            val obj = JSONObject(f.readText())
            if (System.currentTimeMillis() - obj.optLong("ts", 0L) > DISK_CACHE_TTL_MS) return null
            val arr = obj.optJSONArray("buildings") ?: return null
            val list = buildList<UrpRepository.FreeBuilding> {
                for (i in 0 until arr.length()) {
                    val b = arr.optJSONObject(i) ?: continue
                    val rArr = b.optJSONArray("rooms") ?: JSONArray()
                    val rooms = buildList<UrpRepository.FreeRoom> {
                        for (j in 0 until rArr.length()) {
                            val r = rArr.optJSONObject(j) ?: continue
                            add(
                                UrpRepository.FreeRoom(
                                    classroom = r.optString("classroom"),
                                    seats = r.optString("seats"),
                                    floor = r.optString("floor"),
                                )
                            )
                        }
                    }
                    if (rooms.isNotEmpty()) {
                        add(
                            UrpRepository.FreeBuilding(
                                no = b.optString("no"),
                                name = b.optString("name"),
                                rooms = rooms,
                            )
                        )
                    }
                }
            }
            if (list.isEmpty()) return null
            UrpRepository.Result(list, note = obj.optString("campus"))
        } catch (e: Exception) {
            null
        }
    }

    /** 写磁盘缓存；任何异常静默吞掉（写失败只影响「下次能不能秒出」，不该影响本次展示）。 */
    fun writeDiskCache(key: String, list: List<UrpRepository.FreeBuilding>, note: String) {
        runCatching {
            val arr = JSONArray()
            for (b in list) {
                val rooms = JSONArray()
                for (r in b.rooms) {
                    rooms.put(
                        JSONObject().put("classroom", r.classroom)
                            .put("seats", r.seats).put("floor", r.floor)
                    )
                }
                arr.put(JSONObject().put("no", b.no).put("name", b.name).put("rooms", rooms))
            }
            val obj = JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("campus", note)
                .put("buildings", arr)
            cacheFile(key).writeText(obj.toString())
        }
    }

    suspend fun apply(r: UrpRepository.Result<*>) {
        @Suppress("UNCHECKED_CAST")
        val list = r.items as List<UrpRepository.FreeBuilding>
        // 教室排序 + 读取本地拖拽顺序都要读盘，挪到 IO 线程，只把结果赋值回主线程
        val no = campus.no
        val note = r.note.ifBlank { campus.name }
        val diskKey = "$no|$sections|$dayplus"
        val sorted = withContext(Dispatchers.IO) {
            val s = sortBySaved(sortRooms(list), no)
            // 顺手落一份磁盘缓存：下次进页面（含 App 重启后）先秒出旧数据再刷新
            writeDiskCache(diskKey, s, note)
            s
        }
        shown = sorted
        totalRooms = list.sumOf { it.rooms.size }
        actualCampus = note
        loadedOnce = true
        expanded.clear()
        lastCampusNo = campus.no
        // 全量结果铺下来了：懒加载状态清干净，后续切节次/日期走原来的全量路径
        lazyMode = false
        listCampus = null
        expandedBuildings.clear()
        loadingBuildings.clear()
    }

    /**
     * 拉**全量**（该校区所有教学楼的空闲教室）。
     *
     * 老路径原样保留：切校区不再走它，但它仍是三条路线的兜底 ——
     *   ① 楼栋表拿不到（会话半失效 / 接口异常）时回落它，避免把用户丢在空列表上；
     *   ② 用户在同一筛选下展开到第 [LAZY_EXPAND_LIMIT] 栋时，用它一次性替换整个列表；
     *   ③ 已经处于全量模式时，切节次/日期仍走它。
     */
    suspend fun loadFull(force: Boolean) {
        if (urp == null || !isTgu) {
            slowHint = false
            refreshing = false
            loader.loading = false
            return
        }
        val key = "${campus.no}|$sections|$dayplus"
        // ★ 序号守卫：本次抓取的编号。阻塞的 Chaquopy 调用取消不掉，旧请求一定会晚到；
        //   回来时 seq != fetchSeq 就说明用户已经换了筛选，结果只写缓存、不碰界面。
        val seq = ++fetchSeq
        if (!force) {
            cache[key]?.let { hit ->
                // 缓存命中：先把骨架屏撤掉再铺数据，绝不让用户对着灰块等第二轮
                slowHint = false
                loader.error = null
                loader.loading = false
                refreshing = false
                apply(hit)
                return
            }
        }
        // ★ 切校区判定必须在任何 apply() 之前算好：apply 会把 lastCampusNo 改成
        //   当前校区，之后再算就永远是 false —— 而服务端会话其实还停在上一个校区。
        var needSwitch = campus.no != lastCampusNo

        // ★ 切校区：旧数据是别的校区的教室，保留会误导（真机上就出现过「请求东区
        //   却看到北区楼栋」），所以清空、走骨架屏。只换节次/日期时不动 shown。
        if (needSwitch) {
            shown = emptyList()
            totalRooms = 0
            actualCampus = ""
            expanded.clear()
        }

        // 磁盘缓存：进程重启后内存 cache 是空的，这里先秒出旧数据，再在后台静默刷新。
        // force（用户主动点刷新）不读缓存，保持「点刷新就是真的去拿新的」。
        if (!force) {
            readDiskCache(key)?.let { cached ->
                slowHint = false
                loader.error = null
                loader.loading = false
                apply(cached)
            }
        }
        // ★ 有旧数据（上一次的结果 / 磁盘缓存）就保留它，只在顶部提示「正在刷新…」；
        //   真的没有东西可显示时才盖骨架屏，避免「切个节次就清屏重等」。
        if (shown.isEmpty()) {
            loader.loading = true
            refreshing = false
        } else {
            loader.loading = false
            refreshing = true
        }
        loader.error = null
        slowHint = false

        // ★ 先花 3 秒探活：会话失效时立刻弹验证码，不用等完整抓取的两跳超时。
        //   只在首次抓取（非 force 重试）时探活，重试路径不再多等 3 秒。
        //   ★ 三种结论分开处理：只有 NEED_LOGIN（确实被打回登录页）才弹验证码；
        //     ERROR（网络不通 / 超时 / 探活自身异常）继续抓，让抓取自己失败走重试卡。
        //     旧版把 Boolean=false 一律当会话失效，网络抖一下就误弹验证码框。
        if (!force) {
            val state = try {
                urp.probeFreeClassroom()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                UrpRepository.ProbeState.ERROR
            }
            if (state == UrpRepository.ProbeState.NEED_LOGIN) {
                if (seq != fetchSeq) return
                loader.loading = false
                refreshing = false
                sheetOpen = false
                loader.beginLogin()
                return
            }
        }
        var lastErr: String? = null
        val attempt: suspend () -> UrpRepository.Result<*>? = {
            try {
                urp.fetchFreeClassroom(campus.no, campus.name, sections, dayplus, needSwitch)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                // 不再把异常吞成裸 null：留下最后一次的文案，超时卡才能说清是哪种失败
                lastErr = classroomErrorText(e)
                null
            }
        }
        // ★ 看门狗：和阻塞调用并行计时，6s 出「教务响应较慢」，18s 必给结论。
        //   阻塞的 Chaquopy 调用不能被中断，所以 UI 的兜底不能只靠 withTimeoutOrNull。
        //   ★ 判定条件带上 refreshing：保留旧数据刷新时 loader.loading 是 false，
        //     只看 loading 会让「正在刷新…」永远转下去、18s 也给不出结论。
        //   ★ 每次都先比 seq：用户已经换了筛选时，旧请求的看门狗不许去改界面。
        var timedOut = false
        val watchdog = scope.launch {
            delay(SLOW_HINT_MS)
            if (seq == fetchSeq && (loader.loading || refreshing)) slowHint = true
            delay(LOAD_TIMEOUT_MS - SLOW_HINT_MS)
            if (seq == fetchSeq && (loader.loading || refreshing)) {
                timedOut = true
                loader.loading = false
                refreshing = false
                loader.error = lastErr ?: "连接教务超时，请重试"
                slowHint = false
            }
        }
        var r: UrpRepository.Result<*>? = null
        try {
            // 到点取消整个尝试序列：不许「一次失败又补两次」把等待拖成几分钟
            r = withTimeoutOrNull(LOAD_CANCEL_MS) {
                var res: UrpRepository.Result<*>? = null
                // 0 / 600 / 1500：会话有效时第一次就能拿到；网络抖动最多再补两次。
                // 会话失效（needsLogin）不再盲重试，直接交给下面的验证码流程。
                val delays = longArrayOf(0L, 600L, 1500L)
                for (i in delays.indices) {
                    if (delays[i] > 0) delay(delays[i])
                    res = attempt()
                    if (res != null && !res.needsLogin) break
                    if (res?.needsLogin == true) break
                    needSwitch = true
                }
                res
            }
        } finally {
            watchdog.cancel()
        }
        val res = r
        if (timedOut) {
            // 已经给过「超时」结论。阻塞调用拦不住，结果晚到时只要还有用就补上，别再点亮骨架屏。
            if (res != null) {
                if (res.needsLogin) {
                    if (seq == fetchSeq) {
                        loader.loading = false
                        refreshing = false
                        sheetOpen = false
                        loader.beginLogin()
                    }
                } else {
                    // 缓存永远写（旧 key 的缓存同样有价值），界面状态只在仍是最新请求时改
                    cache[key] = res
                    if (seq == fetchSeq) {
                        apply(res)
                        loader.error = null
                        slowHint = false
                        refreshing = false
                        loader.loading = false
                    }
                }
            }
            return
        }
        slowHint = false
        if (seq != fetchSeq) {
            // ★ 旧请求晚到：不碰 loading / refreshing / shown / error，只把结果塞进自己的缓存
            if (res != null && !res.needsLogin) cache[key] = res
            return
        }
        when {
            res == null -> { loader.error = lastErr ?: "读取失败，请重试"; loader.loading = false; refreshing = false }
            res.needsLogin -> { loader.loading = false; refreshing = false; sheetOpen = false; loader.beginLogin() }
            else -> { loader.error = null; cache[key] = res; apply(res); loader.loading = false; refreshing = false }
        }
    }

    /** 把楼栋占位表铺到屏幕上：只有编号和名字，每栋「点击展开」才去查教室。 */
    fun installBuildings(list: List<UrpRepository.FreeBuilding>, note: String) {
        shown = list
        totalRooms = 0
        actualCampus = note
        loadedOnce = true
        expanded.clear()
        expandedBuildings.clear()
        loadingBuildings.clear()
        lazyMode = true
        listCampus = campus.no
        // ★ 这一步**没有 POST**（楼栋表是纯 GET，xqh 参数直接生效），所以服务端会话
        //   还停在上一个校区 / 上一栋楼：把 lastCampusNo 清掉，保证下一次单栋查询
        //   一定重新 POST 一次 position，而不是假设会话已经切好了。
        lastCampusNo = null
    }

    /**
     * 只拉楼栋列表（实测约 70ms / 2KB），铺成「点击展开」的占位列表。
     *
     * 拿不到楼栋表时回落 [loadFull]：宁可慢一次，也别让用户对着空列表，
     * 更不能把「楼栋表接口挂了」显示成「该校区没有空闲教室」。
     */
    suspend fun loadBuildingsNow(force: Boolean) {
        if (urp == null || !isTgu) {
            slowHint = false
            refreshing = false
            loader.loading = false
            return
        }
        val seq = ++fetchSeq
        val no = campus.no
        val name = campus.name
        val cached = buildingCache[no]
        if (!force && cached != null) {
            slowHint = false
            loader.error = null
            loader.loading = false
            refreshing = false
            installBuildings(cached, name)
            return
        }
        // 有东西可看就只说「正在刷新…」，什么都没有才盖骨架屏（与全量路径一致）
        if (shown.isEmpty()) {
            loader.loading = true
            refreshing = false
        } else {
            loader.loading = false
            refreshing = true
        }
        loader.error = null
        slowHint = false

        // 3 秒探活：会话失效时直接弹验证码，不用等这一跳自己失败
        val state = try {
            urp.probeFreeClassroom()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            UrpRepository.ProbeState.ERROR
        }
        if (state == UrpRepository.ProbeState.NEED_LOGIN) {
            if (seq != fetchSeq) return
            loader.loading = false
            refreshing = false
            sheetOpen = false
            loader.beginLogin()
            return
        }
        val refs = try {
            urp.fetchFreeClassroomBuildings(no)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            emptyList()
        }
        if (seq != fetchSeq) return
        if (refs.isEmpty()) {
            loadFull(true)
            return
        }
        val list = withContext(Dispatchers.IO) {
            sortBySaved(
                refs.map { UrpRepository.FreeBuilding(no = it.no, name = it.name, rooms = emptyList()) },
                no,
            )
        }
        buildingCache[no] = list
        installBuildings(list, name)
        loader.loading = false
        refreshing = false
    }

    /** 把一栋的教室写回 shown：只动这一栋，其它栋、整体顺序都不变 */
    fun mergeRooms(buildingNo: String, rooms: List<UrpRepository.FreeRoom>) {
        shown = shown.map { b -> if (b.no == buildingNo) b.copy(rooms = rooms) else b }
        totalRooms = shown.sumOf { it.rooms.size }
    }

    /**
     * 拉**单栋**教室（实测 188~246ms / 1.9~5KB），只替换这一栋，其它栋保持原样。
     *
     * ★ 每次都显式 needSwitch=true：楼栋号只能靠 POST 的 position 表达，而楼栋表
     *   那一跳是纯 GET、没有 POST，服务端会话停在哪一栋不可知。
     * ★ 该栋没有空闲教室不算错误：Python 返回 spareroomObjList=[]，这里缓存空表，
     *   卡片里显示「该楼栋这一节次没有空闲教室」。
     */
    suspend fun loadOne(buildingNo: String, force: Boolean = false) {
        if (urp == null || !isTgu || buildingNo.isBlank()) return
        val ck = roomCacheKey(campus.no, buildingNo, sections, dayplus)
        if (!force) {
            roomCache[ck]?.let { rooms ->
                mergeRooms(buildingNo, rooms)
                return
            }
        }
        if (!lazyMode) {
            // 已经是全量结果：该栋在这份全量里就是没有空教室，不必再单独请求
            loadingBuildings.remove(buildingNo)
            return
        }
        val seq = fetchSeq          // 不自增：单栋加载不抢界面主序号，晚到也不会覆盖别人
        loadingBuildings[buildingNo] = true
        val res = try {
            urp.fetchFreeClassroom(campus.no, campus.name, sections, dayplus, true, buildingNo)
        } catch (ce: CancellationException) {
            loadingBuildings.remove(buildingNo)
            throw ce
        } catch (e: Exception) {
            loadingBuildings.remove(buildingNo)
            if (seq == fetchSeq) {
                // 失败也要落一个空结果，否则这一栋会永远停在「正在读取该楼栋…」
                roomCache[ck] = emptyList()
                loader.error = classroomErrorText(e)
            }
            return
        }
        loadingBuildings.remove(buildingNo)
        if (seq != fetchSeq) return
        if (res.needsLogin) {
            sheetOpen = false
            loader.beginLogin()
            return
        }
        val rooms = sortRoomRows(res.items.firstOrNull()?.rooms ?: emptyList())
        roomCache[ck] = rooms
        mergeRooms(buildingNo, rooms)
        lastCampusNo = campus.no    // 这次 POST 已经把服务端会话切到本校区
    }

    /** 懒加载模式下切节次/日期：楼栋表不动，把已经展开的那几栋按新筛选重新拉一遍。 */
    suspend fun reloadOpened() {
        val open = expandedBuildings.keys.toList()
        loadingBuildings.clear()
        // 旧教室数据与新节次/日期对不上，先清空（楼栋卡片结构不变，界面不会闪）
        shown = shown.map { it.copy(rooms = emptyList()) }
        totalRooms = 0
        for (no in open) loadOne(no, force = true)
    }

    /** 右上角刷新 / 错误卡重试：按当前模式决定重拉「楼栋表 + 已展开的几栋」还是重拉全量。 */
    suspend fun refreshNow() {
        if (!lazyMode || listCampus != campus.no) {
            loadFull(true)
            return
        }
        val open = expandedBuildings.keys.toList()
        for (no in open) roomCache.remove(roomCacheKey(campus.no, no, sections, dayplus))
        loadBuildingsNow(true)
        for (no in open) loadOne(no, force = true)
    }

    LaunchedEffect(campus.no, sections, dayplus, isTgu) {
        if (urp == null || !isTgu) return@LaunchedEffect
        // ★ 筛选变化防抖 250ms：只有「这条路径没有内存缓存」时才等。期间用户再改筛选，
        //   LaunchedEffect 的 key 变化会自动 cancel 本协程，delay 被打断，于是只有最后一次
        //   会真正发出请求（连点 5 次只发 1 次）。
        // ★ 有缓存则立刻走：缓存命中路径必须保持「秒出」，不能被防抖拖慢。
        // ★ 磁盘缓存不参与这个判断：读盘要 IO，仍在 loadFull / loadOne 内部处理。
        val key = "${campus.no}|$sections|$dayplus"
        val reusingMemCache = if (lazyMode && listCampus == campus.no) {
            // 重拉已展开楼栋走的是 loadOne(force = true)，本来就没有「缓存秒出」可言
            false
        } else {
            // 楼栋表是校区级的（与节次/日期无关）；全量结果按 key 命中
            buildingCache.containsKey(campus.no) || cache.containsKey(key)
        }
        if (!reusingMemCache) delay(250L)
        if (lazyMode && listCampus == campus.no) {
            // 只换了节次/日期：楼栋表是校区级的，不用重拉，重新拉已展开的那几栋
            reloadOpened()
        } else {
            // 换校区（或还没拿过楼栋表）：先只列楼栋，点开哪栋再查哪栋
            loadBuildingsNow(false)
        }
    }

    val lazyState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(lazyState) { from, to ->
        if (from.index in shown.indices && to.index in shown.indices) {
            shown = shown.toMutableList().apply { add(to.index, removeAt(from.index)) }
        }
    }

    Column(
        Modifier.fillMaxSize().background(appBackground()).statusBarsPadding(),
    ) {
        // ── 顶栏（右上角刷新）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(CdsRadius.xl)).clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(CdsIcons.AutoMirroredArrowBack, contentDescription = "返回", tint = InkDark, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(CdsSpace.xs))
            Column(Modifier.weight(1f)) {
                Text("空闲教室", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = InkDark)
                Text(
                    if (isTgu) "教务公共教学楼 · 实时空位" else "仅限天津工业大学教务",
                    fontSize = CdsType.caption, color = InkGray,
                )
            }
            if (isTgu) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(CdsRadius.pill))
                        .clickable { scope.launch { refreshNow() } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(CdsIcons.Refresh, contentDescription = "刷新", tint = InkMid, modifier = Modifier.size(20.dp))
                }
            }
        }

        // ── 一行筛选胶囊
        if (isTgu) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = CdsLayout.gutter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterPill("校区 · ${campus.name}") { sheetTab = TAB_CAMPUS; sheetOpen = true }
                    FilterPill("日期 · ${dayLabel(dayplus)}") { sheetTab = TAB_DAY; sheetOpen = true }
                    FilterPill("节次 · ${rangeLabel(gStart, gEnd)}") { sheetTab = TAB_SECTION; sheetOpen = true }
                }
            }
            Spacer(Modifier.height(CdsSpace.sm))
            // ★ 切换节次/日期时保留上一次的列表，只在这里说一句「正在刷新…」，
            //   不再整屏盖骨架；样式与下面骨架屏里的「教务响应较慢」一致。
            if (refreshing) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = CdsLayout.gutter),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("正在刷新…", fontSize = CdsType.caption, color = InkGray)
                }
            }
        }

        // ── 列表区（切筛选时骨架屏，避免「等待→突然改变」）
        when {
            !isTgu -> Box(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) { BlockedCard(schoolName) }

            loader.loading -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { SkeletonList() }
                // 6s 还没结果就明说「还在等」，而不是让灰块无声脉动
                if (slowHint) {
                    Box(
                        Modifier.fillMaxWidth().padding(top = CdsSpace.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("教务响应较慢，正在重试…", fontSize = CdsType.caption, color = InkGray)
                    }
                }
            }

            loader.error != null && shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) {
                ErrorCard(
                    message = loader.error!!,
                    onRetry = { scope.launch { refreshNow() } },
                    onRelogin = { sheetOpen = false; loader.beginLogin() },
                )
            }

            shown.isEmpty() -> EmptyHint(if (loadedOnce) "该校区这一节次没有空闲教室" else "正在读取教务系统…")

            else -> {
                Column(Modifier.fillMaxSize()) {
                    if (loader.error != null) {
                        Box(Modifier.padding(horizontal = CdsLayout.gutter)) {
                            ErrorCard(
                                message = loader.error!!,
                                onRetry = { scope.launch { refreshNow() } },
                                onRelogin = { sheetOpen = false; loader.beginLogin() },
                            )
                        }
                        Spacer(Modifier.height(CdsSpace.sm))
                    }
                    Text(
                        if (lazyMode) {
                            // 懒加载：教室是点开一栋查一栋的，别报一个看着像「全都 0 间」的总数
                            "${actualCampus.ifBlank { campus.name }} · ${rangeLabel(gStart, gEnd)} · " +
                                "${shown.size} 栋 · 点楼栋展开（已加载 $totalRooms 间）"
                        } else {
                            "${actualCampus.ifBlank { campus.name }} · ${rangeLabel(gStart, gEnd)} · 共 $totalRooms 间 · 长按楼栋可拖动排序"
                        },
                        fontSize = CdsType.caption, color = InkGray,
                        modifier = Modifier.padding(horizontal = CdsLayout.gutter, vertical = CdsSpace.xs),
                    )
                    // 列表里只放可拖动的楼栋项（不要再塞摘要/错误 item，否则拖动索引会错位乱跳甚至越界闪退）
                    LazyColumn(
                        state = lazyState,
                        modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = CdsLayout.gutter),
                        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                        contentPadding = PaddingValues(bottom = CdsSpace.xxl),
                    ) {
                        itemsIndexed(shown, key = { _, b -> buildingKey(b) }) { index, b ->
                            val key = buildingKey(b)
                            val isOpen = expanded[key] == true
                            val busy = loadingBuildings[b.no] == true
                            val loaded = roomCache.containsKey(
                                roomCacheKey(campus.no, b.no, sections, dayplus)
                            )
                            val interactionSource = remember { MutableInteractionSource() }
                            ReorderableItem(reorder, key) { dragging ->
                                BuildingBlock(
                                    building = b,
                                    index = index,
                                    open = isOpen,
                                    dragging = dragging,
                                    busy = busy,
                                    loaded = loaded,
                                    onToggle = {
                                        if (isOpen) {
                                            expanded[key] = false
                                        } else {
                                            expanded[key] = true
                                            expandedBuildings[b.no] = true
                                            // 同一 (校区,节次,日期) 下已展开的栋数：到第 4 栋就改走一次全量
                                            val expandedCount = expandedBuildings.size
                                            scope.launch {
                                                if (lazyMode && expandedCount >= LAZY_EXPAND_LIMIT) {
                                                    // 逐个拉已经比一次全量贵了：直接拉全量替换整个列表
                                                    loader.error = null
                                                    slowHint = false
                                                    if (shown.isEmpty()) {
                                                        loader.loading = true
                                                        refreshing = false
                                                    } else {
                                                        loader.loading = false
                                                        refreshing = true
                                                    }
                                                    loadFull(true)
                                                } else {
                                                    loadOne(b.no)
                                                }
                                            }
                                        }
                                    },
                                    handleModifier = Modifier.longPressDraggableHandle(
                                        interactionSource = interactionSource,
                                        onDragStarted = {
                                            // 拖动前先全部收起，卡片高度统一，拖动才不跳
                                            expanded.clear()
                                            runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                                        },
                                        onDragStopped = { persistOrder() },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 底部筛选 sheet（按点击的胶囊只显示对应一组）
    if (isTgu && sheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = sheetState,
            containerColor = CardWhite,
        ) {
            FilterSheet(
                tab = sheetTab,
                campus = campus,
                dayplus = dayplus,
                gStart = gStart,
                gEnd = gEnd,
                onCampus = { campus = it },
                onDay = { dayplus = it },
                onGroup = { idx ->
                    // 抄座位预约：先点开始组，再点结束组选连续一段；再点重来
                    when {
                        gEnd == -1 && idx == gStart -> { /* 保持单组 */ }
                        gEnd == -1 -> { if (idx > gStart) gEnd = idx else gStart = idx }
                        else -> { gStart = idx; gEnd = -1 }
                    }
                },
                onDone = { sheetOpen = false },
            )
        }
    }

    // ── 验证码
    if (isTgu && loader.captchaVisible) {
        /**
         * ★ 验证码登录成功后的「首次取数」也走懒加载。
         *
         * submitCaptcha 的约定是：验证码通过后调一次 [fetch]，成功后把 items 交给 onItems 铺屏。
         * 老代码这一跳是 fetchFreeClassroom(...)（整个校区一次拉全量），于是刚做好的
         * 「切校区只列楼栋、点开才查该栋」在登录成功的瞬间被抹掉：用户只想看楼栋表，
         * 却等了一次全校教室的大查询，懒加载等于白做。
         *
         * 现在 [fetch] 不再查教室，只负责把懒加载的当前状态补齐：
         *   · 已经是本校区的懒加载列表 → reloadOpened()，只重拉已展开的那几栋；
         *   · 其它（首次进本校区 / 还没有楼栋表）→ loadBuildingsNow(true)，只拉楼栋表。
         * 返回空结果是刻意的：shown 由上面两条路径自己铺，onItems 只做收尾。
         */
        val fetch: suspend () -> UrpRepository.Result<*> = {
            if (lazyMode && listCampus == campus.no) {
                reloadOpened()
            } else {
                loadBuildingsNow(true)
            }
            UrpRepository.Result(
                emptyList<UrpRepository.FreeBuilding>(),
                note = campus.name,
                needsLogin = false,
            )
        }
        /**
         * 收尾回调：数据已由 reloadOpened / loadBuildingsNow 铺好，这里只复位读取态。
         * ★ 不要在这里回写 cache / shown / lazyMode / expandedBuildings：
         *   一写就成了「全量结果」，懒加载状态会被再次重置。
         */
        val applyCb: (List<*>) -> Unit = { _ ->
            loader.loading = false
            slowHint = false
        }
        CaptchaDialog(
            image = loader.captchaImage,
            busy = loader.loginBusy,
            error = loader.error,
            onRefresh = { loader.refreshCaptcha() },
            onCancel = { loader.cancelLogin() },
            onSubmit = { code -> loader.submitCaptcha(code, fetch, applyCb) },
        )
    }
}

@Composable
private fun FilterPill(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.pill))
            .background(CardWhite)
            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.pill))
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = CdsType.bodySm, fontWeight = FontWeight.Medium, color = InkDark)
        Spacer(Modifier.width(2.dp))
        Icon(CdsIcons.ChevronRight, contentDescription = null, tint = InkGray, modifier = Modifier.size(16.dp).rotate(90f))
    }
}

@Composable
private fun FilterSheet(
    tab: Int,
    campus: Campus,
    dayplus: Int,
    gStart: Int,
    gEnd: Int,
    onCampus: (Campus) -> Unit,
    onDay: (Int) -> Unit,
    onGroup: (Int) -> Unit,
    onDone: () -> Unit,
) {
    val title = when (tab) {
        TAB_CAMPUS -> "选择校区"
        TAB_DAY -> "选择日期"
        else -> "选择节次（点开始组，再点结束组）"
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = CdsSpace.xl).navigationBarsPadding(),
    ) {
        Text(title, fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
        Spacer(Modifier.height(CdsSpace.lg))

        when (tab) {
            TAB_CAMPUS -> {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                ) {
                    CAMPUSES.forEach { c -> Chip(c.name, c.no == campus.no) { onCampus(c) } }
                }
            }

            TAB_DAY -> {
                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                    DAY_OPTIONS.forEach { (v, l) -> Chip(l, v == dayplus) { onDay(v) } }
                }
            }

            else -> {
                val r = groupsRange(gStart, gEnd)
                SECTION_GROUPS.withIndex().toList().chunked(2).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = CdsSpace.sm),
                        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    ) {
                        row.forEach { (idx, grp) ->
                            val on = idx in r
                            Box(
                                Modifier
                                    .weight(1f).height(46.dp)
                                    .clip(RoundedCornerShape(CdsRadius.panel))
                                    .background(if (on) CdsBrand.fill else CardWhite)
                                    .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.panel))
                                    .clickable { onGroup(idx) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(groupShort(grp), fontSize = CdsType.body, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                                    color = if (on) Color.White else InkMid)
                            }
                        }
                        repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Text("已选 ${rangeLabel(gStart, gEnd)}", fontSize = CdsType.caption, color = InkGray)
            }
        }

        Spacer(Modifier.height(CdsSpace.md))
        Box(
            Modifier
                .fillMaxWidth().height(48.dp)
                .clip(RoundedCornerShape(CdsRadius.pill))
                .background(BrandGreen)
                .clickable { onDone() },
            contentAlignment = Alignment.Center,
        ) {
            Text("完成", fontSize = CdsType.title, fontWeight = FontWeight.Medium, color = Color.White)
        }
        Spacer(Modifier.height(CdsSpace.md))
    }
}

/** 切换筛选时的骨架屏：几条脉动灰块，避免「等待→突然改变」 */
@Composable
private fun SkeletonList() {
    val t = rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(
        initialValue = 0.35f, targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a",
    )
    Column(
        Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter),
        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
    ) {
        repeat(9) {
            Row(
                Modifier.fillMaxWidth().height(64.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(CardWhite.copy(alpha = a))
                    .padding(horizontal = CdsSpace.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(CdsRadius.md)).background(InkDark.copy(alpha = 0.06f)))
                Spacer(Modifier.width(CdsSpace.sm))
                Box(Modifier.height(14.dp).width(170.dp).clip(RoundedCornerShape(CdsRadius.pill)).background(InkDark.copy(alpha = 0.06f)))
                Spacer(Modifier.weight(1f))
                Box(Modifier.height(12.dp).width(46.dp).clip(RoundedCornerShape(CdsRadius.pill)).background(InkDark.copy(alpha = 0.06f)))
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        targetValue = if (selected) BrandGreen else InkDark.copy(alpha = 0.05f),
        animationSpec = tween(180),
        label = "chipBg",
    )
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.pill))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            label,
            fontSize = CdsType.bodySm,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) Color.White else InkMid,
        )
    }
}

/** 一个楼栋块：表头（长按整块拖动，无手柄）+ 展开后的教室行 */
@Composable
private fun BuildingBlock(
    building: UrpRepository.FreeBuilding,
    index: Int,
    open: Boolean,
    dragging: Boolean,
    busy: Boolean,
    loaded: Boolean,
    onToggle: () -> Unit,
    handleModifier: Modifier,
) {
    // 箭头随展开平滑旋转（iOS 风格，无回弹）
    val chev by animateFloatAsState(if (open) 90f else 0f, tween(240, easing = FastOutSlowInEasing), label = "chev")
    // 右侧小字：懒加载下「还没查过」和「查过但是 0 间」是两件事，必须分开显示
    val trailing = when {
        busy -> "读取中…"
        building.rooms.isNotEmpty() -> "${building.rooms.size} 间"
        loaded -> "无空闲教室"
        else -> "点击展开"
    }
    Column(
        Modifier.fillMaxWidth()
            .animateContentSize(animationSpec = tween(240, easing = FastOutSlowInEasing))
            .clipToBounds()
            .alpha(if (dragging) 0.92f else 1f)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(CardWhite)
                .then(handleModifier)
                .clickable { onToggle() }
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(CdsIcons.Apartment, contentDescription = null, tint = BrandGreen, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(CdsSpace.sm))
            Text(building.name, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = InkDark)
            Spacer(Modifier.weight(1f))
            Text(trailing, fontSize = CdsType.caption, color = InkGray)
            Spacer(Modifier.width(CdsSpace.xs))
            Icon(CdsIcons.ChevronRight, contentDescription = if (open) "收起" else "展开", tint = InkGray,
                modifier = Modifier.size(18.dp).rotate(chev))
        }
        if (open) {
            Column {
                Spacer(Modifier.height(CdsSpace.xs))
                when {
                    // 单栋加载中：一行居中提示，不引入新的视觉样式
                    busy -> CenteredHint("正在读取该楼栋…")
                    building.rooms.isEmpty() -> CenteredHint(
                        if (loaded) "该楼栋这一节次没有空闲教室" else "正在读取该楼栋…"
                    )
                    else -> building.rooms.forEach { room ->
                        RoomRow(room)
                        Spacer(Modifier.height(CdsSpace.xs))
                    }
                }
            }
        }
    }
}

/** 楼栋块内的一行居中提示（复用现有 caption 样式，不新增样式） */
@Composable
private fun CenteredHint(text: String) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = CdsSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = CdsType.caption, color = InkGray)
    }
}

@Composable
private fun RoomRow(room: UrpRepository.FreeRoom) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.lg))
            .background(CardWhite)
            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.lg))
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(CdsRadius.md)).background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (room.floor.isNotBlank()) "${room.floor}F" else "—",
                fontSize = CdsType.caption, fontWeight = FontWeight.SemiBold, color = BrandGreen)
        }
        Spacer(Modifier.width(CdsSpace.md))
        Column(Modifier.weight(1f)) {
            Text(room.classroom, fontSize = CdsType.title, fontWeight = FontWeight.Medium, color = InkDark)
            Text("${room.seats} 座", fontSize = CdsType.caption, color = InkGray)
        }
        Icon(CdsIcons.EventSeat, contentDescription = null, tint = InkGray, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun EmptyHint(text: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = CdsSpace.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(CdsIcons.EventSeat, contentDescription = null, tint = InkGray, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(CdsSpace.md))
        Text(text, fontSize = CdsType.bodySm, color = InkGray)
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit, onRelogin: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(CdsRadius.xl)).background(Color(0xFFFDECEC)).padding(CdsSpace.md),
    ) {
        Text(message, fontSize = CdsType.bodySm, color = Color(0xFFB3261E))
        Spacer(Modifier.height(CdsSpace.sm))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(CdsRadius.lg)).background(Color(0xFFB3261E))
                    .clickable { onRetry() }.padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
            ) { Text("重试", fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium) }
            // 会话过期时「重试」只会再失败一次，这里直接给一条走验证码的路
            if (onRelogin != null) {
                Box(
                    Modifier.clip(RoundedCornerShape(CdsRadius.lg)).background(CardWhite)
                        .border(0.5.dp, Color(0xFFB3261E), RoundedCornerShape(CdsRadius.lg))
                        .clickable { onRelogin() }.padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                ) { Text("重新登录", fontSize = CdsType.bodySm, color = Color(0xFFB3261E), fontWeight = FontWeight.Medium) }
            }
        }
    }
}

@Composable
private fun BlockedCard(schoolName: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = CdsSpace.xxl, start = CdsSpace.lg, end = CdsSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(CdsRadius.xxl)).background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) { Icon(CdsIcons.School, contentDescription = null, tint = BrandGreen, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.height(CdsSpace.md))
        Text("空闲教室仅支持天津工业大学教务", fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = InkDark)
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "当前学习教务是「$schoolName」。该功能读取的是天津工业大学（URP）教务，暂不支持其他教务系统。" +
                "到「我的」把学习教务切回天大账号后再进来即可。",
            fontSize = CdsType.bodySm, lineHeight = 19.sp, color = InkMid,
            modifier = Modifier.padding(top = CdsSpace.xs),
        )
    }
}
