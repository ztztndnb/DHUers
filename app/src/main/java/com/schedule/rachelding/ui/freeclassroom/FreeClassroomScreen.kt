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

private fun buildingKey(b: UrpRepository.FreeBuilding): String = b.no + "|" + b.name

/** 楼内教室：先按区（A/B/C…，无字母的排最后），区内按楼层从低到高，再按教室号升序 */
private fun sortRooms(list: List<UrpRepository.FreeBuilding>): List<UrpRepository.FreeBuilding> =
    list.map { b ->
        b.copy(rooms = b.rooms.sortedWith(
            compareBy(
                { r -> r.classroom.takeWhile { it.isLetter() }.uppercase().ifEmpty { "~" } }, // 区：A→B→C…，无字母最后
                { r -> r.floor.toIntOrNull() ?: 0 },                                            // 楼层 1→2→3→4
                { r -> r.classroom },                                                          // 同区同层按教室号
            )
        ))
    }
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
    var totalRooms by remember { mutableIntStateOf(0) }
    var actualCampus by remember { mutableStateOf("") }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val cache = remember { mutableStateMapOf<String, UrpRepository.Result<*>>() }
    var lastCampusNo by remember { mutableStateOf<String?>(null) }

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

    suspend fun apply(r: UrpRepository.Result<*>) {
        @Suppress("UNCHECKED_CAST")
        val list = r.items as List<UrpRepository.FreeBuilding>
        // 教室排序 + 读取本地拖拽顺序都要读盘，挪到 IO 线程，只把结果赋值回主线程
        val no = campus.no
        val sorted = withContext(Dispatchers.IO) { sortBySaved(sortRooms(list), no) }
        shown = sorted
        totalRooms = list.sumOf { it.rooms.size }
        actualCampus = r.note.ifBlank { campus.name }
        loadedOnce = true
        expanded.clear()
        lastCampusNo = campus.no
    }

    suspend fun fetchNow(force: Boolean) {
        if (urp == null || !isTgu) return
        val key = "${campus.no}|$sections|$dayplus"
        if (!force) {
            cache[key]?.let { apply(it); loader.loading = false; return }
        }
        loader.loading = true
        loader.error = null
        var needSwitch = campus.no != lastCampusNo
        val attempt: suspend () -> UrpRepository.Result<*>? = {
            try {
                urp.fetchFreeClassroom(campus.no, campus.name, sections, dayplus, needSwitch)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                null
            }
        }
        // 登录后首次取数常因会话校区未初始化而失败：失败后自动改成「先 POST 切校区」再试，间隔递增
        var r: UrpRepository.Result<*>? = null
        // 0 / 600 / 1500：会话有效时第一次就能拿到；网络抖动最多再补两次。
        // 会话失效（needsLogin）不再盲重试，直接交给下面的验证码流程。
        val delays = longArrayOf(0L, 600L, 1500L)
        for (i in delays.indices) {
            if (delays[i] > 0) delay(delays[i])
            r = attempt()
            if (r != null && !r.needsLogin) break
            if (r?.needsLogin == true) break
            needSwitch = true
        }
        when {
            r == null -> { loader.error = "读取失败，请重试"; loader.loading = false }
            r.needsLogin -> { loader.loading = false; sheetOpen = false; loader.beginLogin() }
            else -> { loader.error = null; cache[key] = r; apply(r); loader.loading = false }
        }
    }

    LaunchedEffect(campus.no, sections, dayplus, isTgu) {
        if (urp == null || !isTgu) return@LaunchedEffect
        fetchNow(false)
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
                        .clickable { scope.launch { fetchNow(true) } },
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
        }

        // ── 列表区（切筛选时骨架屏，避免「等待→突然改变」）
        when {
            !isTgu -> Box(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) { BlockedCard(schoolName) }

            loader.loading -> SkeletonList()

            loader.error != null && shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) {
                ErrorCard(loader.error!!) { scope.launch { fetchNow(true) } }
            }

            shown.isEmpty() -> EmptyHint(if (loadedOnce) "该校区这一节次没有空闲教室" else "正在读取教务系统…")

            else -> {
                Column(Modifier.fillMaxSize()) {
                    if (loader.error != null) {
                        Box(Modifier.padding(horizontal = CdsLayout.gutter)) {
                            ErrorCard(loader.error!!) { scope.launch { fetchNow(true) } }
                        }
                        Spacer(Modifier.height(CdsSpace.sm))
                    }
                    Text(
                        "${actualCampus.ifBlank { campus.name }} · ${rangeLabel(gStart, gEnd)} · 共 $totalRooms 间 · 长按楼栋可拖动排序",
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
                            val interactionSource = remember { MutableInteractionSource() }
                            ReorderableItem(reorder, key) { dragging ->
                                BuildingBlock(
                                    building = b,
                                    index = index,
                                    open = isOpen,
                                    dragging = dragging,
                                    onToggle = { expanded[key] = !isOpen },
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
        val fetch: suspend () -> UrpRepository.Result<*> =
            { urp!!.fetchFreeClassroom(campus.no, campus.name, sections, dayplus, true) }
        val applyCb: (List<*>) -> Unit = { raw ->
            @Suppress("UNCHECKED_CAST")
            val list = raw as List<UrpRepository.FreeBuilding>
            cache["${campus.no}|$sections|$dayplus"] =
                UrpRepository.Result(list, note = actualCampus, needsLogin = false)
            shown = sortBySaved(sortRooms(list), campus.no)
            totalRooms = list.sumOf { it.rooms.size }
            actualCampus = campus.name
            loadedOnce = true
            lastCampusNo = campus.no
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
    onToggle: () -> Unit,
    handleModifier: Modifier,
) {
    // 箭头随展开平滑旋转（iOS 风格，无回弹）
    val chev by animateFloatAsState(if (open) 90f else 0f, tween(240, easing = FastOutSlowInEasing), label = "chev")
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
            Text("${building.rooms.size} 间", fontSize = CdsType.caption, color = InkGray)
            Spacer(Modifier.width(CdsSpace.xs))
            Icon(CdsIcons.ChevronRight, contentDescription = if (open) "收起" else "展开", tint = InkGray,
                modifier = Modifier.size(18.dp).rotate(chev))
        }
        if (open) {
            Column {
                Spacer(Modifier.height(CdsSpace.xs))
                building.rooms.forEach { room ->
                    RoomRow(room)
                    Spacer(Modifier.height(CdsSpace.xs))
                }
            }
        }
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
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(CdsRadius.xl)).background(Color(0xFFFDECEC)).padding(CdsSpace.md),
    ) {
        Text(message, fontSize = CdsType.bodySm, color = Color(0xFFB3261E))
        Spacer(Modifier.height(CdsSpace.sm))
        Box(
            Modifier.clip(RoundedCornerShape(CdsRadius.lg)).background(Color(0xFFB3261E))
                .clickable { onRetry() }.padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        ) { Text("重试", fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium) }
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
            "当前学习教务是「$schoolName」。该功能读取的是天津工业大学（URP）教务，不是梧州这套金智教务。" +
                "到「我的」把学习教务切回天大账号后再进来即可。",
            fontSize = CdsType.bodySm, lineHeight = 19.sp, color = InkMid,
            modifier = Modifier.padding(top = CdsSpace.xs),
        )
    }
}
