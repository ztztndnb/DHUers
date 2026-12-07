@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.schedule.rachelding.ui.freeclassroom

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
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
import com.schedule.rachelding.ui.theme.cds.CdsBorder
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsLayout
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight

private data class Campus(val no: String, val name: String)

private val CAMPUSES = listOf(
    Campus("02", "东区"),
    Campus("01", "西区"),
    Campus("03", "北区"),
    Campus("04", "师范大学校区"),
)

/** 与教务页一致的节次分组（1,2 / 3,4 … 12） */
private val SECTION_GROUPS = listOf("1,2", "3,4", "5,6", "7,8", "9,10,11", "12")
private val DAY_OPTIONS = listOf(0 to "今天", 1 to "明天", 2 to "后天")

private fun sectionLabel(s: String): String {
    val parts = s.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> s
        parts.size == 1 -> "${parts.first()}节"
        else -> "${parts.first()}-${parts.last()}节"
    }
}

/**
 * 空闲教室（原生）。
 *
 * ── 设计意图（Apple UI / HIG）────────────────────────────────────────
 *   1. 克制、分组清晰：顶部大标题 + 一张筛选卡 + 按楼栋分组的教室列表。
 *   2. 只用品牌色做唯一强调（选中 chip、楼栋图标），其余靠层级与留白。
 *   3. 不造轮子：筛选沿用 App 的 chip 手感，弹窗直接复用成绩/考试页的
 *      [CaptchaDialog]，会话过期 → 弹验证码 → 登录后自动重抓，完全同一套。
 *
 * ── 学校隔离 ─────────────────────────────────────────────────────────
 *   空闲教室接口属于天津工业大学（URP / jwxs.tiangong.edu.cn）。当前学习教务
 *   若是梧州职业学院（金智），本页直接拦住、不发任何请求——避免用错账号去
 *   打天大的接口、或在梧州会话上弹天大验证码。
 *
 * 进入动效由外层 MainScaffold 的 EmilRoute 负责（与作业/快递一致），
 * 侧滑/返回键由本页 BackHandler 兜住，回上页而不退出 App。
 */
@Composable
fun FreeClassroomScreen(
    urp: UrpRepository?,
    settings: AppSettings,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val appCtx = LocalContext.current.applicationContext
    val loader = remember(urp) { UrpLoader(urp, scope, appCtx) }

    // 空闲教室只服务天津工业大学（URP）。梧州/其他学校在本页直接拦住。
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
    var sections by remember { mutableStateOf(SECTION_GROUPS[0]) }
    var dayplus by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }

    var buildings by remember { mutableStateOf<List<UrpRepository.FreeBuilding>>(emptyList()) }
    var loadedOnce by remember { mutableStateOf(false) }
    var totalRooms by remember { mutableIntStateOf(0) }

    // 返回：系统返回键 / 侧滑手势 == back 事件，落在关闭本覆盖层，不上抛
    BackHandler(enabled = true) { onBack() }

    // 首次进入 + 任一筛选变化 → 自动重查（走同一套 UrpLoader：探会话→验证码→抓取）
    // 非天大账号不触发任何请求。
    LaunchedEffect(campus.no, sections, dayplus, retry, isTgu) {
        if (urp == null || !isTgu) return@LaunchedEffect
        loader.loading = false
        loader.loginBusy = false
        loader.captchaVisible = false
        val fetch: suspend () -> UrpRepository.Result<*> =
            { urp.fetchFreeClassroom(campus.no, campus.name, sections, dayplus) }
        val apply: (List<*>) -> Unit = { raw ->
            @Suppress("UNCHECKED_CAST")
            val list = raw as List<UrpRepository.FreeBuilding>
            buildings = list
            totalRooms = list.sumOf { it.rooms.size }
            loader.loadedOnce = true
        }
        loader.start(fetch, apply)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        // ── 顶栏：返回 + 大标题
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .clickable { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.AutoMirroredArrowBack,
                    contentDescription = "返回",
                    tint = InkDark,
                    modifier = Modifier.size(22.dp),
                )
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

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = CdsLayout.gutter,
                end = CdsLayout.gutter,
                top = CdsSpace.sm,
                bottom = CdsSpace.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(CdsSpace.md),
        ) {
            if (isTgu) {
                item(key = "filter") {
                    FilterCard(
                        campus = campus,
                        sections = sections,
                        dayplus = dayplus,
                        onCampus = { campus = it },
                        onSection = { sections = it },
                        onDay = { dayplus = it },
                    )
                }
            }

            when {
                !isTgu -> item(key = "blocked") { BlockedCard(schoolName) }

                loader.loading -> item(key = "loading") { LoadingHint() }

                loader.error != null && buildings.isEmpty() -> item(key = "error") {
                    ErrorCard(loader.error!!) { retry++ }
                }

                buildings.isEmpty() -> item(key = "empty") {
                    EmptyHint(
                        if (loadedOnce) "该校区这一节次没有空闲教室"
                        else "点上方筛选或稍候，正在读取教务系统…",
                    )
                }

                else -> {
                    item(key = "summary") {
                        Text(
                            "${campus.name} · ${sectionLabel(sections)} · 共 $totalRooms 间空闲",
                            fontSize = CdsType.caption,
                            color = InkGray,
                            modifier = Modifier.padding(start = CdsSpace.xs, top = CdsSpace.xs),
                        )
                    }
                    buildings.forEach { b ->
                        item(key = "b_${b.no}_${b.name}") {
                            BuildingHeader(name = b.name, count = b.rooms.size)
                        }
                        items(b.rooms, key = { r -> "r_${b.no}_${b.name}_${r.classroom}" }) { room ->
                            RoomRow(room)
                        }
                    }
                }
            }
        }
    }

    // ── 验证码：照搬成绩/考试页的 CaptchaDialog，会话过期时弹（仅天大）
    if (isTgu && loader.captchaVisible) {
        val fetch: suspend () -> UrpRepository.Result<*> = {
            urp!!.fetchFreeClassroom(campus.no, campus.name, sections, dayplus)
        }
        val apply: (List<*>) -> Unit = { raw ->
            @Suppress("UNCHECKED_CAST")
            val list = raw as List<UrpRepository.FreeBuilding>
            buildings = list
            totalRooms = list.sumOf { it.rooms.size }
            loader.loadedOnce = true
        }
        CaptchaDialog(
            image = loader.captchaImage,
            busy = loader.loginBusy,
            error = loader.error,
            onRefresh = { loader.refreshCaptcha() },
            onCancel = { loader.cancelLogin() },
            onSubmit = { code -> loader.submitCaptcha(code, fetch, apply) },
        )
    }
}

@Composable
private fun FilterCard(
    campus: Campus,
    sections: String,
    dayplus: Int,
    onCampus: (Campus) -> Unit,
    onSection: (String) -> Unit,
    onDay: (Int) -> Unit,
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
            DAY_OPTIONS.forEach { (v, l) ->
                Chip(label = l, selected = v == dayplus) { onDay(v) }
            }
        }
        Spacer(Modifier.height(CdsSpace.md))
        FilterLabel("节次")
        FilterRow {
            SECTION_GROUPS.forEach { s ->
                Chip(label = sectionLabel(s), selected = s == sections) { onSection(s) }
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

@Composable
private fun BuildingHeader(name: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = CdsSpace.xs, top = CdsSpace.sm, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(CdsIcons.Apartment, contentDescription = null, tint = BrandGreen, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(CdsSpace.xs))
        Text(name, fontSize = CdsType.titleLg, fontWeight = FontWeight.SemiBold, color = InkDark)
        Spacer(Modifier.weight(1f))
        Text("$count 间", fontSize = CdsType.caption, color = InkGray)
    }
}

@Composable
private fun RoomRow(room: UrpRepository.FreeRoom) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CardWhite)
            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(CdsRadius.md))
                .background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (room.floor.isNotBlank()) "${room.floor}F" else "—",
                fontSize = CdsType.label,
                fontWeight = FontWeight.SemiBold,
                color = BrandGreen,
            )
        }
        Spacer(Modifier.width(CdsSpace.md))
        Column(Modifier.weight(1f)) {
            Text(room.classroom, fontSize = CdsType.title, fontWeight = FontWeight.Medium, color = InkDark)
            Text("${room.seats} 座", fontSize = CdsType.caption, color = InkGray)
        }
        Icon(CdsIcons.EventSeat, contentDescription = null, tint = InkGray, modifier = Modifier.size(18.dp))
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
        Modifier
            .fillMaxWidth()
            .padding(top = CdsSpace.xxl, start = CdsSpace.lg, end = CdsSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(CdsRadius.xxl))
                .background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(CdsIcons.School, contentDescription = null, tint = BrandGreen, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(CdsSpace.md))
        Text(
            "空闲教室仅支持天津工业大学教务",
            fontSize = CdsType.title,
            fontWeight = FontWeight.SemiBold,
            color = InkDark,
        )
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "当前学习教务是「$schoolName」。该功能读取的是天津工业大学（URP）教务，不是梧州这套金智教务。" +
                "到「我的」把学习教务切回天大账号后再进来即可。",
            fontSize = CdsType.bodySm,
            lineHeight = 19.sp,
            color = InkMid,
            modifier = Modifier.padding(top = CdsSpace.xs),
        )
    }
}
