@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.schedule.rachelding.ui.freeclassroom

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.schedule.rachelding.ui.theme.cds.alpha2
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

private fun buildingKey(b: UrpRepository.FreeBuilding): String = b.no + "|" + b.name

/**
 * 空闲教室（原生）。
 *
 * ── 设计（Apple UI / HIG）────────────────────────────────────────────
 *   顶部大标题 + 筛选卡（校区 / 日期 / 节次）+ 可长按拖动排序的楼栋列表。
 *   楼栋默认折叠，只显示「楼名 · N 间」，点一下展开教室。
 *
 * ── 交互 ─────────────────────────────────────────────────────────────
 *   · 节次：抄座位预约的时间段选择——点开始节、再点结束节选一段连续区间。
 *   · 楼栋排序：长按整块楼栋卡片直接上下拖动（不显示任何拖动手柄符号），
 *     松手后按校区各存一份顺序（files/free_classroom_order_<校区>.txt）。
 *   · 提速：会话内按 (校区|节次|日期) 缓存结果，重复切换秒出、不再发请求；
 *     同校区只切节次/日期时跳过 POST，仅 1 次 GET；连续点选有 ~180ms 防抖。
 *
 * ── 学校隔离 ─────────────────────────────────────────────────────────
 *   仅天津工业大学（URP）。梧州/其他学校直接拦截，不发任何请求。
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
    // 节次区间：默认 1-2 节
    var secStart by remember { mutableIntStateOf(1) }
    var secEnd by remember { mutableIntStateOf(2) }
    val sections = remember(secStart, secEnd) { buildSections(secStart, secEnd) }

    var shown by remember { mutableStateOf<List<UrpRepository.FreeBuilding>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var totalRooms by remember { mutableIntStateOf(0) }
    var actualCampus by remember { mutableStateOf("") }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    /** 会话内缓存：key = 校区|节次|日期 -> 结果，重复切换直接命中，零请求 */
    val cache = remember { mutableStateMapOf<String, UrpRepository.Result<*>>() }
    var lastCampusNo by remember { mutableStateOf<String?>(null) }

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
        runCatching {
            orderFile(campus.no).writeText(shown.joinToString("\n") { buildingKey(it) })
        }
    }

    fun apply(r: UrpRepository.Result<*>) {
        @Suppress("UNCHECKED_CAST")
        val list = r.items as List<UrpRepository.FreeBuilding>
        shown = sortBySaved(list, campus.no)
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
        delay(180) // 防抖：连续点选只保留最后一次
        val needSwitch = campus.no != lastCampusNo
        val r = runCatching {
            urp.fetchFreeClassroom(campus.no, campus.name, sections, dayplus, needSwitch)
        }.getOrNull()
        when {
            r == null -> { loader.error = "读取失败，请重试"; loader.loading = false }
            r.needsLogin -> { loader.loading = false; loader.beginLogin() }
            else -> { cache[key] = r; apply(r); loader.loading = false }
        }
    }

    LaunchedEffect(campus.no, sections, dayplus, isTgu) {
        if (urp == null || !isTgu) return@LaunchedEffect
        fetchNow(false)
    }

    val lazyState = rememberLazyListState()
    // 逐行抄座位预约官方 demo：immutable list + onMove 里整体换新 list
    val reorder = rememberReorderableLazyListState(lazyState) { from, to ->
        shown = shown.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        // ── 顶栏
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
            Column {
                Text("空闲教室", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = InkDark)
                Text(
                    if (isTgu) "教务公共教学楼 · 实时空位" else "仅限天津工业大学教务",
                    fontSize = CdsType.caption, color = InkGray,
                )
            }
        }

        // ── 筛选卡（固定在上方，不参与拖动排序）
        Column(Modifier.padding(horizontal = CdsLayout.gutter)) {
            if (isTgu) {
                FilterCard(
                    campus = campus,
                    dayplus = dayplus,
                    secStart = secStart,
                    secEnd = secEnd,
                    onCampus = { campus = it },
                    onDay = { dayplus = it },
                    onPickSection = { n ->
                        // 先点开始，再点结束选一段；再来一轮重新选
                        when {
                            secEnd == -1 && n == secStart -> { /* 保持单节 */ }
                            secEnd == -1 -> {
                                if (n > secStart) secEnd = n else secStart = n
                            }
                            else -> { secStart = n; secEnd = -1 }
                        }
                    },
                )
                Spacer(Modifier.height(CdsSpace.sm))
            }

            // 摘要 + 刷新
            Row(
                Modifier.fillMaxWidth().padding(horizontal = CdsSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val rangeLabel = if (secEnd == -1) "第${secStart}节" else "第${secStart}-${secEnd}节"
                Text(
                    "${actualCampus.ifBlank { campus.name }} · $rangeLabel · 共 $totalRooms 间 · 长按楼栋可拖动排序",
                    fontSize = CdsType.caption,
                    color = InkGray,
                    modifier = Modifier.weight(1f),
                )
                if (isTgu) {
                    Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(CdsRadius.pill))
                            .clickable { scope.launch { fetchNow(true) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(CdsIcons.Refresh, contentDescription = "刷新", tint = InkMid, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(CdsSpace.xs))
        }

        // ── 列表区
        when {
            !isTgu -> Box(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) {
                BlockedCard(schoolName)
            }

            loader.loading && shown.isEmpty() -> LoadingHint()

            loader.error != null && shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter)) {
                ErrorCard(loader.error!!) { scope.launch { fetchNow(true) } }
            }

            shown.isEmpty() -> EmptyHint(
                if (loadedOnce) "该校区这一段节次没有空闲教室" else "正在读取教务系统…",
            )

            else -> {
                LazyColumn(
                    state = lazyState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = CdsLayout.gutter),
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

    // ── 验证码：复用成绩/考试页的 CaptchaDialog，会话失效时弹（仅天大）
    if (isTgu && loader.captchaVisible) {
        val fetch: suspend () -> UrpRepository.Result<*> =
            { urp!!.fetchFreeClassroom(campus.no, campus.name, sections, dayplus, false) }
        val applyCb: (List<*>) -> Unit = { raw ->
            @Suppress("UNCHECKED_CAST")
            val list = raw as List<UrpRepository.FreeBuilding>
            cache["${campus.no}|$sections|$dayplus"] =
                UrpRepository.Result(list, note = actualCampus, needsLogin = false)
            shown = sortBySaved(list, campus.no)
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

/** 节次区间 -> "1,2,3"；secEnd==-1 表示只选单节 */
private fun buildSections(start: Int, end: Int): String {
    val e = if (end < start) start else end
    return (start..e).joinToString(",")
}

@Composable
private fun FilterCard(
    campus: Campus,
    dayplus: Int,
    secStart: Int,
    secEnd: Int,
    onCampus: (Campus) -> Unit,
    onDay: (Int) -> Unit,
    onPickSection: (Int) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite)
            .cdsTopHighlight()
            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
            .padding(CdsSpace.lg),
    ) {
        FilterLabel("校区")
        FilterRow {
            CAMPUSES.forEach { c ->
                Chip(label = c.name, selected = c.no == campus.no) { onCampus(c) }
            }
        }
        Spacer(Modifier.height(CdsSpace.md))
        FilterLabel("日期")
        FilterRow {
            DAY_OPTIONS.forEach { (v, l) -> Chip(label = l, selected = v == dayplus) { onDay(v) } }
        }
        Spacer(Modifier.height(CdsSpace.md))

        // ── 节次：座位预约式「点起止选区间」网格
        val rangeLabel = if (secEnd < secStart) "第${secStart}节" else "第${secStart}-${secEnd}节"
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterLabel("节次")
            Spacer(Modifier.width(CdsSpace.sm))
            Text("已选 $rangeLabel", fontSize = CdsType.caption, color = BrandGreen)
        }
        Spacer(Modifier.height(CdsSpace.xs))
        val end = if (secEnd < secStart) secStart else secEnd
        (1..12).toList().chunked(3).forEach { row ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = CdsSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs),
            ) {
                row.forEach { n ->
                    val on = n in secStart..end
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(CdsRadius.panel))
                            .background(if (on) CdsBrand.fill else CardWhite)
                            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.panel))
                            .clickable { onPickSection(n) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$n", fontSize = CdsType.bodySm, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                            color = if (on) Color.White else InkMid)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FilterLabel(text: String) {
    Text(
        text,
        fontSize = CdsType.caption,
        fontWeight = FontWeight.Medium,
        color = InkGray,
        modifier = Modifier.padding(bottom = CdsSpace.xs, start = 2.dp),
    )
}

@Composable
private fun FilterRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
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

/** 一个楼栋块：表头（可长按拖动）+ 展开后的教室行，整体作为一个可拖排序 item */
@Composable
private fun BuildingBlock(
    building: UrpRepository.FreeBuilding,
    index: Int,
    open: Boolean,
    dragging: Boolean,
    onToggle: () -> Unit,
    handleModifier: Modifier,
) {
    Column(Modifier.fillMaxWidth().alpha(if (dragging) 0.92f else 1f)) {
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
            Icon(
                CdsIcons.ChevronRight,
                contentDescription = if (open) "收起" else "展开",
                tint = InkGray,
                modifier = Modifier.size(18.dp).alpha(if (open) 0.4f else 1f),
            )
        }
        if (open) {
            Spacer(Modifier.height(CdsSpace.xs))
            building.rooms.forEach { room ->
                RoomRow(room)
                Spacer(Modifier.height(CdsSpace.xs))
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
            Text(
                if (room.floor.isNotBlank()) "${room.floor}F" else "—",
                fontSize = CdsType.caption, fontWeight = FontWeight.SemiBold, color = BrandGreen,
            )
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
private fun LoadingHint() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = CdsSpace.xl),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = BrandGreen)
        Spacer(Modifier.width(CdsSpace.sm))
        Text("正在读取教务系统…", fontSize = CdsType.bodySm, color = InkMid)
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
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(Color(0xFFFDECEC))
            .padding(CdsSpace.md),
    ) {
        Text(message, fontSize = CdsType.bodySm, color = Color(0xFFB3261E))
        Spacer(Modifier.height(CdsSpace.sm))
        Box(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.lg))
                .background(Color(0xFFB3261E))
                .clickable { onRetry() }
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        ) {
            Text("重试", fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium)
        }
    }
}

/** 非天大账号（如梧州职业学院）进入时的拦截态：说明原因，不发起任何请求。 */
@Composable
private fun BlockedCard(schoolName: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = CdsSpace.xxl, start = CdsSpace.lg, end = CdsSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(CdsRadius.xxl)).background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(CdsIcons.School, contentDescription = null, tint = BrandGreen, modifier = Modifier.size(28.dp))
        }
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
