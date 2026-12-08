@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.schedule.rachelding.ui.seat

import androidx.compose.foundation.background
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsBrand
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsLayout
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.schedule.rachelding.ui.theme.cds.CdsRole
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.xuexitong.DayPlan
import com.schedule.rachelding.data.xuexitong.SeatInterval
import com.schedule.rachelding.data.xuexitong.SeatSlot
import com.schedule.rachelding.data.xuexitong.SeatRepository
import com.schedule.rachelding.data.xuexitong.SeatRoom
import com.schedule.rachelding.ui.common.emilTap
import com.schedule.rachelding.ui.xuexitong.XuexitongWebActivity
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.schedule.rachelding.ui.common.rememberEmilEnter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.graphics.graphicsLayer
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.Hairline
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import com.schedule.rachelding.ui.theme.appBackground
import com.schedule.rachelding.ui.theme.cds.CdsMotion
import com.schedule.rachelding.ui.theme.cds.CdsReduceMotion
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 让 emilTap 在这里能用尾随 lambda（onTap 不是最后一个参数，包一层） */
@Composable
private fun Modifier.seatTap(enabled: Boolean = true, onTap: () -> Unit): Modifier =
    this.emilTap(enabled = enabled, onTap = onTap)

/**
 * 某一格所在的「连续可选块」边界（含两端）。
 *
 * 灰格（SeatSlot.unavailable：约满或被暂停）是硬断点，不能跨过去：
 * 向前扩到「前一格不可选」为止，向后扩到「后一格不可选」为止。
 * idx 本身不可选或越界时返回 null。
 */
private fun blockOf(slots: List<SeatSlot>, idx: Int): IntRange? {
    if (idx !in slots.indices) return null
    if (slots[idx].unavailable) return null
    var a = idx
    while (a - 1 >= 0 && !slots[a - 1].unavailable) a--
    var b = idx
    while (b + 1 < slots.size && !slots[b + 1].unavailable) b++
    return a..b
}

/**
 * 座位预约（原生）。
 *
 * 数据全部走 reserve.chaoxing.com 的接口，登录态复用的是
 * 「我的 → 学习通账户」里那套 cookie，不用再登一次。
 */
@Composable
fun SeatScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { SeatRepository(ctx) }
    val today = remember { LocalDate.now() }

    var dayIndex by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var rooms by remember { mutableStateOf<List<SeatRoom>>(emptyList()) }
    var room by remember { mutableStateOf<SeatRoom?>(null) }
    var intervals by remember { mutableStateOf<List<SeatInterval>>(emptyList()) }
    /** 当日选座数据：30 分钟切片 + 每个座位的占用区间 */
    var plan by remember { mutableStateOf(DayPlan.EMPTY) }
    /** 时段面板是否展开 */
    var slotsExpanded by remember { mutableStateOf(false) }
    /** 座位面板是否展开 */
    var seatsExpanded by remember { mutableStateOf(false) }
    /** 提交前的确认弹窗；默认关，绝不会自己点出去 */
    var confirmOpen by remember { mutableStateOf(false) }
    /** 待扫码的预约 + 签到类型（1=签到 2=回座） */
    /** 我的预约提示文案（扫码/操作结果） */
    var mineMsg by remember { mutableStateOf<String?>(null) }
    var pendingScan by remember { mutableStateOf<SeatRepository.MyReserve?>(null) }
    var pendingSignType by remember { mutableIntStateOf(1) }

    // 桌上二维码：扫到 front/apps/seatengine/code 后拼上 num/reserveId/room/signType 再打开
    val scanLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        com.schedule.rachelding.ui.scan.ScanContract(),
    ) { raw ->
        val r = pendingScan
        when {
            raw.isNullOrBlank() || r == null -> mineMsg = "没有扫到有效二维码"
            !raw.contains("front/apps/seatengine/code") -> mineMsg = "这不是座位二维码"
            else -> {
                val url = raw + "&num=" + r.seatNum + "&reserveId=" + r.id +
                    "&room=" + r.roomId + "&signType=" + pendingSignType
                // 扫码签到 / 回座：静默打开，后台完成即关闭，回到前台自动刷新卡片
                XuexitongWebActivity.startSilent(ctx, url)
            }
        }
        pendingScan = null
    }

    fun startScan(r: SeatRepository.MyReserve, signType: Int) {
        pendingScan = r
        pendingSignType = signType
        scanLauncher.launch(
            com.schedule.rachelding.ui.scan.ScanContract.Request(
                title = if (signType == 1) "扫码签到" else "扫回座位",
                hint = "把桌上的二维码放进取景框",
                subHint = "签到 / 回座 都用这一个码",
            ),
        )
    }

    /** 房间顺序（长按拖动后就存这里，下次仍按这个顺序） */
    var roomOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    /**
     * 房间顺序的唯一数据源。
     *
     * 抄 Calvin-LL/Reorderable 官方 demo（SimpleReorderableLazyColumnScreen.kt）：
     *   1. 列表用 immutable List + mutableStateOf，onMove 里整体换一个新 List：
     *        list = list.toMutableList().apply { add(to.index, removeAt(from.index)) }
     *   2. itemsIndexed(list, key = { _, it -> it.id }) + ReorderableItem(state, it.id)
     *   3. 手柄用 Modifier.draggableHandle(interactionSource = 同一个 source)
     * 之前用 mutableStateListOf 原地增删、手柄用 longPress、卡片还套 index 驱动的入场动画，
     * 三者叠加就是「拖一下乱跳」的来源。
     */
    var shownRooms by remember {
        mutableStateOf<List<com.schedule.rachelding.data.xuexitong.SeatRoom>>(emptyList())
    }
    val orderFile = remember { java.io.File(ctx.filesDir, "seat_room_order.txt") }

    /** 我的预约弹窗 */
    var showMine by remember { mutableStateOf(false) }
    var mineBusy by remember { mutableStateOf(false) }
    var myList by remember { mutableStateOf<List<SeatRepository.MyReserve>>(emptyList()) }
    var picked by remember { mutableStateOf<SeatSlot?>(null) }
    /** 起点是不是系统自动选的第一格：是的话，用户第一次点哪格就从哪格开始 */
    var pickedAuto by remember { mutableStateOf(true) }
    /** 终点段；为空表示只约 picked 这一段 */
    var pickedEnd by remember { mutableStateOf<SeatSlot?>(null) }
    var seatNum by remember { mutableStateOf("") }
    var freeSeats by remember { mutableStateOf<List<Int>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    /** 选座页打开时就取好的盐，提交时沿用，保证是同一个页面会话 */
    var salt by remember { mutableStateOf<String?>(null) }

    val day = remember(dayIndex) { today.plusDays(dayIndex.toLong()).toString() }
    val dayLabel = remember(dayIndex) {
        val d = today.plusDays(dayIndex.toLong())
        d.format(DateTimeFormatter.ofPattern("M/d", Locale.CHINA)) +
            " " + "一二三四五六日"[d.dayOfWeek.value - 1]
    }

    fun loadRooms() {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            runCatching { repo.rooms(day) }
                .onSuccess { list ->
                    rooms = list
                    if (roomOrder.isEmpty()) {
                        roomOrder = runCatching {
                            orderFile.readText().split(",").map { it.trim() }.filter { it.isNotBlank() }
                        }.getOrDefault(emptyList())
                        if (roomOrder.isEmpty()) roomOrder = list.map { it.id }
                    } else {
                        // 新出现的房间补到末尾
                        val missing = list.map { it.id }.filter { it !in roomOrder }
                        if (missing.isNotEmpty()) roomOrder = roomOrder + missing
                    }
                    val orderedRooms = roomOrder.mapNotNull { id -> list.firstOrNull { it.id == id } } +
                        list.filter { it.id !in roomOrder }
                    // 整体替换：拖动期间不改这个列表，只有重新拉数据才重建
                    shownRooms = orderedRooms
                    error = if (list.isEmpty()) "这天没有可预约的房间" else null
                }
                .onFailure { error = it.message ?: "加载失败" }
            loading = false
        }
    }

    fun openRoom(r: SeatRoom) {
        room = r
        picked = null
        pickedEnd = null
        intervals = emptyList()
        freeSeats = emptyList()
        seatNum = ""
        result = null
        salt = null
        busy = true
        scope.launch {
            runCatching { repo.dayPlan(r.id, day) }
                .onSuccess { p ->
                    plan = p
                    intervals = p.slots.map { SeatInterval(it.start, it.end) }
                    picked = p.slots.firstOrNull { !it.unavailable } ?: p.slots.firstOrNull()
                    pickedEnd = null
                    pickedAuto = true
                    if (p.slots.isEmpty()) error = "这天没有可预约时段（22:00 之后才放次日号）"
                }
                .onFailure { error = it.message }
            // 页面一打开就把盐和会话拿到手，提交时不再重新要
            salt = repo.prepareSession(r.id, day)
            busy = false
        }
    }

    fun findFree() {
        val r = room ?: return
        val p = picked ?: return
        val pEnd = pickedEnd ?: p
        busy = true
        scope.launch {
            runCatching { repo.usedSeatNums(r.id, p.start, pEnd.end, day) }
                .onSuccess { used ->
                    val usedNums = used.mapNotNull { it.toIntOrNull() }.toSet()
                    val cap = r.capacity.coerceIn(1, 400)
                    freeSeats = (1..cap).filter { it !in usedNums && it !in plan.disabledSeats }.take(40)
                    if (freeSeats.isEmpty()) result = "这个时段没有空位了"
                }
                .onFailure { error = it.message }
            busy = false
        }
    }

    fun loadMine() {
        mineBusy = true
        scope.launch {
            myList = runCatching { repo.myReserves() }.getOrDefault(emptyList())
            mineBusy = false
        }
    }

    // 从扫码 WebView 或其它页面返回前台时，重新拉一次「我的预约」，
    // 保证扫码签到 / 回座 / 暂离这些在 WebView 里完成的操作也能即时反映到卡片上。
    val seatLcOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(seatLcOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) loadMine()
        }
        seatLcOwner.lifecycle.addObserver(obs)
        onDispose { seatLcOwner.lifecycle.removeObserver(obs) }
    }

    /** 真正发出去的那一步；UI 上必须先过确认弹窗 */
    fun doSubmit() {
        val r = room ?: return
        val p = picked ?: return
        val num = seatNum.trim()
        if (num.isEmpty()) {
            result = "先填座位号"
            return
        }
        busy = true
        result = null
        scope.launch {
            val outcome = repo.submit(r.id, p.start, (pickedEnd ?: p).end, day, num, salt)
            result = outcome.getOrElse { it.message ?: "提交失败" }
            busy = false
            if (outcome.isSuccess) {
                // 预约成功：立刻刷新当前预约卡片，再延迟一次确认服务端已落库
                loadMine()
                kotlinx.coroutines.delay(1000)
                loadMine()
            }
        }
    }

    // 覆盖层自己接管返回：选座页先回房间列表，列表页再关掉
    androidx.activity.compose.BackHandler {
        when {
            showMine -> showMine = false
            room != null -> room = null
            else -> onBack()
        }
    }

    LaunchedEffect(Unit) {
        if (room == null) loadMine()
    }

    LaunchedEffect(day) {
        // 换了日期就留在当前房间，只重刷这天的数据；不要退回楼层列表
        val cur = room
        if (cur != null) {
            openRoom(cur)
        } else {
            intervals = emptyList()
            picked = null
            pickedEnd = null
            freeSeats = emptyList()
            result = null
            loadRooms()
        }
    }

    if (showMine) {
        MyReservePage(
            list = myList,
            busy = mineBusy,
            message = mineMsg,
            onBack = { showMine = false },
            onRefresh = { mineMsg = null; loadMine() },
            onScan = { r, type -> startScan(r, type) },
            onAction = { act, r ->
                scope.launch {
                    mineMsg = repo.seatAction(act, r.id)
                    loadMine()
                    kotlinx.coroutines.delay(800)
                    loadMine()
                }
            },
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        // ── 顶栏 ──
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .clickable { if (room != null) room = null else onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(CdsIcons.ArrowBack, "返回", tint = InkDark, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(CdsSpace.xs))
            Text(
                if (room == null) "座位预约" else (room?.name ?: ""),
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            // 只有今天和明天两种：22:00 之后才放次日的号；房间列表页不需要它
            if (room != null) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .background(CardWhite).cdsTopHighlight()
                        .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.panel))
                        .padding(CdsSpace.hairline),
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.hairline),
                ) {
                    DayChip("今天", dayIndex == 0) { dayIndex = 0 }
                    DayChip("明天", dayIndex == 1) { dayIndex = 1 }
                }
            }
            Spacer(Modifier.width(CdsSpace.xs))
            if (room == null) {
                Text(
                    "我的预约",
                    fontSize = CdsType.bodySm,
                    color = BrandGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { showMine = true; mineMsg = null; loadMine() }
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                )
                Spacer(Modifier.width(CdsSpace.xs))
                // 刷新是有过程的：loading 期间图标一直转，点下去立刻有反馈，
                // 不是点了跟没点一样
                val spin = rememberInfiniteTransition(label = "roomsRefresh")
                val spinAngle by spin.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(900, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "roomsRefreshAngle",
                )
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .seatTap { loadRooms() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        CdsIcons.Refresh,
                        "刷新",
                        tint = if (loading) BrandGreen else InkGray,
                        modifier = Modifier
                            .size(17.dp)
                            .graphicsLayer { rotationZ = if (loading) spinAngle else 0f },
                    )
                }
            }
        }



        Spacer(Modifier.height(CdsSpace.sm))

        when {
            loading && rooms.isEmpty() -> CenterBox {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = InkMid)
            }
            error != null && rooms.isEmpty() -> CenterBox {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error!!, fontSize = CdsType.body, color = com.schedule.rachelding.ui.theme.cds.CdsRole.danger)
                    Spacer(Modifier.height(CdsSpace.sm))
                    Text(
                        "重试",
                        fontSize = CdsType.body,
                        color = BrandGreen,
                        modifier = Modifier
                            .clip(RoundedCornerShape(CdsRadius.panel))
                            .seatTap { loadRooms() }
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                    )
                }
            }
            room == null -> {
                val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                val lazyState = rememberLazyListState()
                // ── 以下逐行照抄官方 demo，不要改结构 ──
                // list = list.toMutableList().apply { add(to.index, removeAt(from.index)) }
                val reorder = rememberReorderableLazyListState(lazyState) { from, to ->
                    shownRooms = shownRooms.toMutableList().apply {
                        add(to.index, removeAt(from.index))
                    }
                }
                Column(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) {
                    val cur = myList.firstOrNull { it.status == 0 || it.status == 1 || it.status == 3 || it.status == 5 }
                    CurrentReserveCard(
                        r = cur,
                        busy = mineBusy,
                        onAction = { act ->
                            if (act == "scan" || act == "scanback") {
                                if (cur != null) startScan(cur, if (act == "scan") 1 else 2)
                            } else {
                                scope.launch {
                                    if (cur != null) mineMsg = repo.seatAction(act, cur.id)
                                    loadMine()
                                    // 服务端状态可能有延迟，稍后再确认一次
                                    kotlinx.coroutines.delay(800)
                                    loadMine()
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(CdsSpace.sm))
                    LazyColumn(
                        state = lazyState,
                        // weight(1f) 而不是 fillMaxSize：后者在 Column 里会按父高度撑开，
                        // 底部那一截跑到屏幕外，最后几张卡拖不到，看起来就是「拖了又跳回去」
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        itemsIndexed(shownRooms, key = { _, r -> r.id }) { index, r ->
                            // demo 里 Card 和手柄共用同一个 interactionSource，拖起来涟漪才是连贯的
                            val interactionSource = remember { MutableInteractionSource() }
                            ReorderableItem(reorder, r.id) { dragging ->
                                RoomRow(
                                    room = r,
                                    index = index,
                                    interactionSource = interactionSource,
                                    onClick = { openRoom(r) },
                                    dragging = dragging,
                                    // 只有右侧 ≡ 是拖动手柄：点和拖分离，各走各的手势。
                                    // 用 longPressDraggableHandle：长按判定一成立就回调 onDragStarted
                                    // （detectDragGesturesAfterLongPress），不用等手指移动，
                                    // 所以震动在「长按震一下」的瞬间就有，用户立刻知道可以拖。
                                    handleModifier = Modifier.longPressDraggableHandle(
                                        interactionSource = interactionSource,
                                        onDragStarted = {
                                            runCatching {
                                                haptic.performHapticFeedback(
                                                    androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                                                )
                                            }
                                        },
                                        onDragStopped = {
                                            roomOrder = shownRooms.map { it.id }
                                            runCatching { orderFile.writeText(roomOrder.joinToString(",")) }
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            else -> SeatPane(
                room = room!!,
                dayLabel = dayLabel,
                day = day,
                plan = plan,
                picked = picked,
                pickedEnd = pickedEnd,
                slotsExpanded = slotsExpanded,
                seatsExpanded = seatsExpanded,
                seatNum = seatNum,
                busy = busy,
                result = result,
                onToggleSlots = { slotsExpanded = !slotsExpanded },
                onToggleSeats = { seatsExpanded = !seatsExpanded },
                onPickSlot = { slot ->
                    // 灰格是硬断点：点它既不成为起点也不成为终点，已选区间原样保留
                    if (!slot.unavailable) {
                        val slots = plan.slots
                        val idx = slots.indexOfFirst { it.start == slot.start }
                        val cur = picked
                        val curIdx = if (cur == null) -1 else slots.indexOfFirst { it.start == cur.start }
                        when {
                            idx < 0 -> Unit
                            // 还没有起点 / 起点是系统自动选的那一格：从这里重开
                            curIdx < 0 || pickedAuto -> {
                                picked = slots[idx]
                                pickedEnd = null
                                pickedAuto = false
                            }
                            // 再点一次起点 = 取消整段选择
                            idx == curIdx -> {
                                picked = null
                                pickedEnd = null
                            }
                            // 点比起点更早的格 = 重开起点（与旧行为一致）
                            slots[idx].start < slots[curIdx].start -> {
                                picked = slots[idx]
                                pickedEnd = null
                            }
                            else -> {
                                // 终点只能落在起点所在的连续可选块里；点到的格在块外就
                                // 收缩到块边界（跨灰格只到灰格前一格为止），绝不把灰格并进来
                                val block = blockOf(slots, curIdx)
                                val endIdx = when {
                                    block == null -> curIdx
                                    idx in block -> idx
                                    idx > curIdx -> block.last
                                    else -> block.first
                                }
                                picked = slots[minOf(curIdx, endIdx)]
                                pickedEnd = slots[maxOf(curIdx, endIdx)]
                            }
                        }
                    }
                },
                onPickSeat = { n -> seatNum = "%03d".format(n) },
                onSeatNum = { seatNum = it },
                onSubmit = { confirmOpen = true },
            )
        }
    }

    if (confirmOpen && picked != null) {
        val range = "${picked!!.start} - ${(pickedEnd ?: picked!!).end}"
        com.schedule.rachelding.ui.common.AppAlertDialog(
            onDismissRequest = { confirmOpen = false },
            title = { Text("确认预约") },
            text = {
                Text(
                    "${room?.name ?: ""}\n$dayLabel  $range\n座位 ${seatNum.ifBlank { "未选" }}",
                    fontSize = CdsType.body,
                )
            },
            confirmButton = {
                Text(
                    "确认提交",
                    fontSize = CdsType.body,
                    color = BrandGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .seatTap { confirmOpen = false; doSubmit() }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                )
            },
            dismissButton = {
                Text(
                    "取消",
                    fontSize = CdsType.body,
                    color = InkGray,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .seatTap { confirmOpen = false }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                )
            },
        )
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun RoomRow(
    room: SeatRoom,
    index: Int = 0,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    dragging: Boolean = false,
    modifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
) {
    // emil：入场 0.96 → 1 + 淡入，200ms EaseOut，相邻卡错峰 30ms。
    // 错峰位置只在首次组合时取一次：拖动会改 index，若跟着 index 重启动画，
    // 每挪一格整列就重放一遍入场，观感就是「乱跳」。
    val enterIndex = remember(room.id) { index }
    val enter = rememberEmilEnter(enterIndex, key = room.id)
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                // 拖动中只降透明度、不加缩放：缩放会和库算给被拖项的尺寸对不上
                alpha = if (dragging) 0.9f else enter
                val s = 0.96f + 0.04f * enter
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.xxl))
            // 用 clickable 而不是自绘手势：拖动的长按要能抢到事件，不能被 tap 手势先吃掉
            .clickable(
                interactionSource = interactionSource,
                indication = null,
            ) { onClick() }
            .padding(horizontal = CdsLayout.cardPadding, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(room.name, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                buildString {
                    if (room.openText.isNotBlank()) append("开放 ${room.openText} · ")
                    append("${room.capacity} 座")
                },
                fontSize = CdsType.caption,
                color = InkGray,
            )
        }
        Text("预约", fontSize = CdsType.bodySm, color = BrandGreen)
        Spacer(Modifier.width(CdsSpace.sm))
        // 拖动把手：与整卡点击分开，长按这里才进入排序
        Box(
            // 命中区域撑到 48dp：把手本身没有底色，放大不改变观感，
            // 只是让长按拖动更容易按中（原来 30dp 明显低于 Android 下限）
            handleModifier
                .size(48.dp)
                .clip(RoundedCornerShape(CdsRadius.lg)),
            contentAlignment = Alignment.Center,
        ) {
            Text("≡", fontSize = CdsType.title, color = InkGray)
        }
    }
}

@Composable
private fun SeatPane(
    room: SeatRoom,
    dayLabel: String,
    day: String,
    plan: DayPlan,
    picked: SeatSlot?,
    pickedEnd: SeatSlot?,
    slotsExpanded: Boolean,
    seatsExpanded: Boolean,
    seatNum: String,
    busy: Boolean,
    result: String?,
    onToggleSlots: () -> Unit,
    onToggleSeats: () -> Unit,
    onPickSlot: (SeatSlot) -> Unit,
    onPickSeat: (Int) -> Unit,
    onSeatNum: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val zone = java.time.ZoneId.of("Asia/Shanghai")
    val baseDay = runCatching { java.time.LocalDate.parse(day) }.getOrNull()

    fun msAt(t: String): Long? {
        val d = baseDay ?: return null
        val h = t.substring(0, 2).toIntOrNull() ?: return null
        val m = t.substring(3, 5).toIntOrNull() ?: return null
        return d.atStartOfDay(zone).plusMinutes((h * 60 + m).toLong()).toInstant().toEpochMilli()
    }

    val lo = picked
    val hi = pickedEnd ?: picked
    val sMs = lo?.let { msAt(it.start) }
    val eMs = hi?.let { msAt(it.end) }
    val rangeText = if (lo == null) "先点开始，再点结束" else "${lo.start} - ${(hi ?: lo).end}"
    val slotRows = plan.slots.chunked(3)
    val seatRows = if (plan.capacity > 0) (1..plan.capacity).toList().chunked(6) else emptyList()
    // 收起时也留一行，能看出大概内容，又不占满屏
    val slotRowsShown = if (slotsExpanded) slotRows else slotRows.take(1)
    val seatRowsShown = if (seatsExpanded) seatRows else seatRows.take(1)
    val sel = seatNum.toIntOrNull()
    // 空座数按「所选整段时间」里最紧的一段算，而不是只取第一段。
    // 原来 firstOrNull{start==lo.start}：7:00 选到 22:00 也只显示 7:00-7:30 的空座，严重高估。
    // 灰格（约满/暂停）不参与最小值：它本身没有可约座位，是断点，不是「这段空 0 个」。
    val freeCount = if (lo == null) null else {
        val e = (hi ?: lo).end
        val inRange = plan.slots.filter { it.start >= lo.start && it.end <= e && !it.unavailable }
        if (inRange.isEmpty()) null else inRange.minOf { it.freeSeats }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter),
        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
    ) {
        item {
            Text("$dayLabel · ${room.name}", fontSize = CdsType.bodySm, color = InkGray)
        }

        // ── 时段：折叠头 ──
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .seatTap { onToggleSlots() }
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("时段", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
                Spacer(Modifier.width(CdsSpace.sm))
                Text(rangeText, fontSize = CdsType.bodySm, color = if (lo == null) InkGray else BrandGreen)
                Spacer(Modifier.weight(1f))
                Text(if (slotsExpanded) "收起" else "展开", fontSize = CdsType.caption, color = InkGray)
            }
        }

        if (slotsExpanded) {
            if (plan.slots.isEmpty()) {
                item {
                    Text(
                        if (busy) "正在读取时段…" else "这天暂无可约时段（每天 22:00 之后才放次日号）",
                        fontSize = CdsType.bodySm,
                        color = InkGray,
                    )
                }
            }
            items(slotRowsShown) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                    row.forEach { slot ->
                        // 双保险：既要在 [lo, hi] 区间内，自身也必须可选，
                        // 任何路径（含外部/旧状态恢复）下灰格都不染选中色
                        val on = lo != null && hi != null && !slot.unavailable &&
                            slot.start >= lo.start && slot.end <= hi.end
                        Box(
                            Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(CdsRadius.panel))
                                .background(
                                    when {
                                        on -> com.schedule.rachelding.ui.theme.cds.CdsBrand.fill
                                        slot.unavailable -> com.schedule.rachelding.ui.theme.cds.alpha2
                                        else -> CardWhite
                                    },
                                )
                                .then(
                                    if (slot.unavailable) Modifier
                                    else Modifier.seatTap { onPickSlot(slot) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                slot.label,
                                fontSize = CdsType.caption,
                                color = when {
                                    on -> Color.White
                                    slot.unavailable -> InkGray
                                    else -> InkMid
                                },
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // ── 座位：折叠头 ──
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .seatTap { onToggleSeats() }
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("座位", fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    when {
                        plan.capacity <= 0 -> "读取中"
                        seatNum.isNotBlank() -> "已选 $seatNum"
                        freeCount != null -> "这段空 ${freeCount} 个"
                        else -> "${plan.capacity} 座"
                    },
                    fontSize = CdsType.bodySm,
                    color = if (seatNum.isNotBlank()) BrandGreen else InkGray,
                )
                Spacer(Modifier.weight(1f))
                Text(if (seatsExpanded) "收起" else "展开", fontSize = CdsType.caption, color = InkGray)
            }
        }

        // 座位号输入常驻：收起座位图也不影响手填
        item {
            OutlinedTextField(
                value = seatNum,
                onValueChange = { v -> onSeatNum(v.filter { c -> c.isDigit() }.take(4)) },
                label = { Text("座位号") },
                placeholder = { Text("也可直接点下面的座位") },
                singleLine = true,
                shape = RoundedCornerShape(CdsRadius.xl),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        when {
            sMs == null || eMs == null -> item {
                Text("选好时间段后，这里会显示每个座位占用情况", fontSize = CdsType.bodySm, color = InkGray)
            }
            seatRows.isEmpty() -> item {
                Text("正在读取座位…", fontSize = CdsType.bodySm, color = InkGray)
            }
            else -> items(seatRowsShown) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                        row.forEach { n ->
                            val taken = plan.seatBusy(n, sMs, eMs) || n in plan.disabledSeats
                            val chosen = sel == n
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(CdsRadius.lg))
                                    .background(
                                        when {
                                            chosen -> com.schedule.rachelding.ui.theme.cds.CdsBrand.fill
                                            taken -> com.schedule.rachelding.ui.theme.cds.alpha3
                                            else -> CardWhite
                                        },
                                    )
                                    .then(if (taken) Modifier else Modifier.seatTap { onPickSeat(n) }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "%03d".format(n),
                                    fontSize = CdsType.caption,
                                    color = when {
                                        chosen -> Color.White
                                        taken -> InkGray
                                        else -> InkMid
                                    },
                                )
                            }
                        }
                        repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
        }

        item {
            Spacer(Modifier.height(CdsSpace.xs))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(CdsRadius.xxl))
                    .background(if (picked == null || seatNum.isBlank() || busy) InkGray else BrandGreen)
                    .seatTap(enabled = picked != null && seatNum.isNotBlank() && !busy) { onSubmit() },
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text("提交预约", fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }

        if (result != null) {
            item { Text(result, fontSize = CdsType.bodySm, color = InkMid) }
        }

        item { Spacer(Modifier.height(CdsSpace.xl)) }
    }
}

/** 顶栏的日期切换片段；选中态用颜色过渡，不走位移动画，避免标题跳动 */
@Composable
private fun DayChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) BrandGreen else Color.Transparent,
        animationSpec = tween(
            durationMillis = CdsReduceMotion.scale(CdsMotion.durFast),
            easing = CdsMotion.EaseOut,
        ),
        label = "dayChip",
    )
    Text(
        label,
        fontSize = CdsType.bodySm,
        color = if (selected) Color.White else InkMid,
        modifier = Modifier
            .clip(RoundedCornerShape(CdsRadius.lg))
            .background(bg)
            .seatTap { onClick() }
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
    )
}

/**
 * 当前预约大卡。
 *
 * 照学习通那张卡：座位号最大、房间和时段次之、右上角是状态；
 * 操作按状态给：待签到 → 签到/取消；已签到 → 暂离/退座。
 */
@Composable
private fun CurrentReserveCard(
    r: SeatRepository.MyReserve?,
    busy: Boolean,
    onAction: (String) -> Unit,
) {
    // 空态也常显：卡片位置稳定，不玩"消失/出现"
    if (r == null) {
        val enter0 = rememberEmilEnter(0, key = "empty")
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = enter0
                    val s0 = 0.96f + 0.04f * enter0
                    scaleX = s0
                    scaleY = s0
                }
                .clip(RoundedCornerShape(CdsRadius.xxl))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.xxl))
                .padding(CdsSpace.lg),
        ) {
            Column {
                Text("当前预约", fontSize = CdsType.caption, color = InkGray)
                Spacer(Modifier.height(CdsSpace.xs))
                Text(
                    if (busy) "正在读取…" else "暂无预约",
                    fontSize = CdsType.display,
                    fontWeight = FontWeight.SemiBold,
                    color = InkMid,
                )
                Spacer(Modifier.height(CdsSpace.xs))
                Text("每天 22:00 之后开放次日预约", fontSize = CdsType.bodySm, color = InkGray)
            }
        }
        return
    }

    val fmt = java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm")
    fun t(ms: Long): String =
        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("Asia/Shanghai")).format(fmt)

    // emil：卡片同样 0.96 → 1 / 200ms EaseOut 入场
    val enter = rememberEmilEnter(0, key = r.id)
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = enter
                val s = 0.96f + 0.04f * enter
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(BrandGreen)
            .padding(CdsSpace.lg),
    ) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("当前预约", fontSize = CdsType.caption, color = Color.White.copy(alpha = 0.8f))
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        "${r.seatNum} 号座位",
                        fontSize = CdsType.numLg,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(r.room, fontSize = CdsType.bodySm, color = Color.White.copy(alpha = 0.9f))
                    Spacer(Modifier.height(CdsSpace.hairline))
                    Text(
                        "${t(r.startMs)} - ${t(r.endMs)}",
                        fontSize = CdsType.bodySm,
                        color = Color.White.copy(alpha = 0.9f),
                    )
                }
                Text(r.statusText, fontSize = CdsType.bodySm, color = Color.White)
            }
            Spacer(Modifier.height(CdsSpace.md))
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                when (r.status) {
                    // 待履约（含 9）：必须扫座位二维码
                    0, 9 -> {
                        CardAction("扫码签到", busy) { onAction("scan") }
                        CardAction("取消", busy) { onAction("cancel") }
                    }
                    // 暂离 / 落座状态：扫回座位
                    3, 5 -> {
                        CardAction("扫回座位", busy) { onAction("scanback") }
                        CardAction("退座", busy) { onAction("signlongout") }
                    }
                    // 在座：暂离 / 签退（结束使用）/ 退座（释放座位）
                    1 -> {
                        CardAction("暂离", busy) { onAction("leave") }
                        CardAction("签退", busy) { onAction("signlongback") }
                        CardAction("退座", busy) { onAction("signlongout") }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun CardAction(label: String, busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .background(Color.White.copy(alpha = 0.18f))
            .seatTap(enabled = !busy) { onClick() }
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
    ) {
        Text(label, fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = Color.White)
    }
}
