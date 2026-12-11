package com.dhuers.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dhuers.app.data.TermCalculator
import com.dhuers.app.data.local.CardBottomStyle
import com.dhuers.app.data.local.CardSurfaceStyle
import com.dhuers.app.data.local.GridLineStyle
import com.dhuers.app.data.local.ScheduleStyleConfig
import com.dhuers.app.data.local.mergedCourses
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.ui.MainViewModel
import com.dhuers.app.ui.common.AppAlertDialog
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.COURSE_PALETTE_PRESETS
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.CoursePalette
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.appBackground
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsBrand
import com.dhuers.app.ui.theme.cds.CdsButton
import com.dhuers.app.ui.theme.cds.CdsButtonSize
import com.dhuers.app.ui.theme.cds.CdsButtonVariant
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsSegmented
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.alpha2
import com.dhuers.app.ui.theme.coursePaletteFromHex
import com.dhuers.app.ui.theme.paletteFor
import com.dhuers.app.ui.theme.paletteMapForCourses
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * 跨页面请求打开「课表样式」覆盖层的进程内通道。
 * 课表页「+」菜单与设置页「课程表设置」均通过此入口唤醒主界面挂载的覆盖层。
 */
object ScheduleStyleRequest {
    private val _flow = MutableStateFlow(false)
    val flow: StateFlow<Boolean> = _flow.asStateFlow()

    fun open() {
        _flow.value = true
    }

    fun consume() {
        _flow.value = false
    }
}

/**
 * 课表样式自定义全屏覆盖层：
 * 上半区固定展示实时迷你课表预览，下半区以「配色 / 卡片 / 布局」三栏驱动样式草稿。
 * 拖动滑块时仅更新本地 draft 保持跟手，松手后再写入 DataStore；其余离散控件即时持久化。
 */
@Composable
fun ScheduleStyleOverlay(
    viewModel: MainViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val persisted = remember(settings.scheduleStyleJson) { settings.scheduleStyle() }
    var draft by remember(persisted) { mutableStateOf(persisted) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showResetDialog by remember { mutableStateOf(false) }
    var colorPickCourseName by remember { mutableStateOf<String?>(null) }

    val dark = IsDark
    val brandAccent = if (dark) CdsBrand.ink else BrandGreen

    fun commit(next: ScheduleStyleConfig) {
        val safe = next.sanitized()
        draft = safe
        viewModel.setScheduleStyle(safe)
    }

    val periodTimes = remember(settings.baseUrl, settings.periodTimesJson) { settings.periodTimes() }
    val term = state.term ?: TermCalculator.autoTerm()
    val termStart = viewModel.termStartOf(settings, term)
    val hiddenSet = settings.hiddenCourses
    val allMergedCourses = remember(state.schedule, settings) { mergedCourses(state.schedule, settings) }
    val realCourses = remember(allMergedCourses, hiddenSet) {
        allMergedCourses.filter { it.stableKey !in hiddenSet }
    }
    val isSamplePreview = realCourses.isEmpty()

    val (sampleActive, sampleInactive) = remember { samplePreviewCourses() }
    val sampleAll = remember(sampleActive, sampleInactive) { sampleActive + sampleInactive }

    val previewWeek = if (isSamplePreview) {
        1
    } else {
        state.week.coerceIn(1, settings.termWeeks.coerceAtLeast(1))
    }
    val previewToday = remember(isSamplePreview) {
        if (isSamplePreview) LocalDate.now() else TermCalculator.today()
    }
    val previewWeekStart = remember(isSamplePreview, termStart, previewWeek, previewToday) {
        if (isSamplePreview) {
            previewToday.with(DayOfWeek.MONDAY)
        } else {
            TermCalculator.weekStart(termStart, previewWeek)
        }
    }

    val activeCourses = remember(isSamplePreview, realCourses, previewWeek, sampleActive) {
        if (isSamplePreview) {
            sampleActive
        } else {
            realCourses.filter { it.coversWeek(previewWeek) }
        }
    }
    val display = remember(
        isSamplePreview,
        realCourses,
        sampleAll,
        hiddenSet,
        previewWeek,
        activeCourses,
        draft.showNonCurrentWeek,
    ) {
        resolveWeekDisplayCourses(
            allCourses = if (isSamplePreview) sampleAll else realCourses,
            hiddenKeys = if (isSamplePreview) emptySet() else hiddenSet,
            week = previewWeek,
            activeCourses = activeCourses,
            showNonCurrentWeek = draft.showNonCurrentWeek,
        )
    }
    val previewRange = remember(display.active, display.inactive, periodTimes.size) {
        selectPreviewPeriodRange(
            active = display.active,
            inactive = display.inactive,
            windowSize = 4,
            maxPeriod = maxOf(8, periodTimes.size),
        )
    }
    val paletteSourceCourses = remember(isSamplePreview, allMergedCourses, sampleAll) {
        if (isSamplePreview) sampleAll else allMergedCourses
    }
    val previewPalettes = remember(paletteSourceCourses, draft, dark) {
        paletteMapForCourses(paletteSourceCourses, draft, dark)
    }
    val distinctCourseNames = remember(realCourses) {
        realCourses.map { it.name }.distinct().sorted()
    }

    val rootInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackground())
            .clickable(interactionSource = rootInteraction, indication = null) {}
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // ── 顶栏 ──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Icon(
                    imageVector = CdsIcons.AutoMirroredArrowBack,
                    contentDescription = "返回",
                    tint = InkDark,
                )
            }
            Text(
                text = "课表样式",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                modifier = Modifier.align(Alignment.Center),
            )
            val canReset = !draft.isDefault()
            TextButton(
                onClick = { showResetDialog = true },
                enabled = canReset,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Text(
                    text = "重置",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = if (canReset) brandAccent else InkGray.copy(alpha = 0.5f),
                )
            }
        }

        // ── 顶部固定实时预览卡片 ──
        val previewShape = RoundedCornerShape(CdsRadius.xl)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.lg)
                .height(268.dp)
                .clip(previewShape)
                .background(CardWhite)
                .border(0.5.dp, CdsBorder.hairline, previewShape),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                ScheduleGrid(
                    weekCourses = display.active,
                    weekStart = previewWeekStart,
                    today = previewToday,
                    periodTimes = periodTimes,
                    paletteMap = previewPalettes,
                    showWeekend = settings.showWeekend,
                    onCourseClick = { c ->
                        if (!isSamplePreview) {
                            colorPickCourseName = c.name
                        }
                    },
                    showNowLine = true,
                    holidayMark = settings.holidayMark,
                    holidayRestMark = settings.holidayRestMark,
                    hiddenHolidays = remember(settings.holidayHidden) { settings.holidayHidden.toSet() },
                    inactiveCourses = display.inactive,
                    style = draft,
                    periodRange = previewRange,
                )
            }
            if (isSamplePreview) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(CdsSpace.sm)
                        .clip(RoundedCornerShape(CdsRadius.pill))
                        .background(CardWhite.copy(alpha = 0.92f))
                        .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.pill))
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                ) {
                    Text(
                        text = "示例预览",
                        fontSize = CdsType.caption,
                        color = InkMid,
                    )
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.md))

        // ── 三段分类切换 ──
        CdsSegmented(
            items = listOf("配色", "卡片", "布局"),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
        )

        // ── 底部可滚动配置区 ──
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
            verticalArrangement = Arrangement.spacedBy(CdsSpace.md),
        ) {
            when (tab) {
                0 -> PaletteTabContent(
                    draft = draft,
                    distinctCourseNames = distinctCourseNames,
                    previewPalettes = previewPalettes,
                    brandAccent = brandAccent,
                    onSelectPalette = { paletteId ->
                        commit(draft.copy(paletteId = paletteId))
                    },
                    onClearAllCourseColors = {
                        commit(draft.copy(courseColors = emptyMap()))
                    },
                    onPickCourseColor = { name ->
                        colorPickCourseName = name
                    },
                )

                1 -> CardTabContent(
                    draft = draft,
                    brandAccent = brandAccent,
                    onDraftChange = { draft = it },
                    onCommit = ::commit,
                    onCommitCurrentDraft = { commit(draft) },
                )

                else -> LayoutTabContent(
                    draft = draft,
                    brandAccent = brandAccent,
                    onDraftChange = { draft = it },
                    onCommit = ::commit,
                    onCommitCurrentDraft = { commit(draft) },
                )
            }
            Spacer(Modifier.height(CdsSpace.md))
        }
    }

    // ── 重置确认弹窗 ──
    if (showResetDialog) {
        val hasCustomColors = draft.courseColors.isNotEmpty()
        AppAlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = CardWhite,
            titleContentColor = InkDark,
            textContentColor = InkMid,
            title = {
                Text(
                    text = "恢复默认样式",
                    fontSize = CdsType.title,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
            },
            text = {
                if (hasCustomColors) {
                    Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
                        Text(
                            text = "当前已为 ${draft.courseColors.size} 门课程设置自定义颜色，可选择保留单门课程配色或全部恢复默认。",
                            fontSize = CdsType.body,
                            color = InkMid,
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                        ) {
                            CdsButton(
                                text = "仅重置样式",
                                onClick = {
                                    showResetDialog = false
                                    draft = ScheduleStyleConfig(courseColors = draft.courseColors).sanitized()
                                    viewModel.resetScheduleStyle(keepCourseColors = true)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                size = CdsButtonSize.LG,
                                variant = CdsButtonVariant.Secondary,
                            )
                            CdsButton(
                                text = "全部恢复默认",
                                onClick = {
                                    showResetDialog = false
                                    draft = ScheduleStyleConfig()
                                    viewModel.resetScheduleStyle(keepCourseColors = false)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                size = CdsButtonSize.LG,
                                variant = CdsButtonVariant.Danger,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "将配色方案、卡片样式与网格布局全部恢复为默认设置。",
                        fontSize = CdsType.body,
                        color = InkMid,
                    )
                }
            },
            confirmButton = {
                if (hasCustomColors) {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("取消", color = InkMid)
                    }
                } else {
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            draft = ScheduleStyleConfig()
                            viewModel.resetScheduleStyle(keepCourseColors = false)
                        },
                    ) {
                        Text("恢复默认", color = CdsRole.danger)
                    }
                }
            },
            dismissButton = if (hasCustomColors) {
                null
            } else {
                {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("取消", color = InkMid)
                    }
                }
            },
        )
    }

    // ── 单门课程配色底板 ──
    colorPickCourseName?.let { courseName ->
        val currentPalette = previewPalettes[courseName] ?: paletteFor(courseName)
        CourseColorPickerSheet(
            courseName = courseName,
            currentPalette = currentPalette,
            currentCustomHex = draft.courseColors[courseName],
            onSelectHex = { hex ->
                draft = draft.withCourseColor(courseName, hex)
                viewModel.setCourseCustomColor(courseName, hex)
            },
            onDismiss = { colorPickCourseName = null },
        )
    }
}

@Composable
private fun PaletteTabContent(
    draft: ScheduleStyleConfig,
    distinctCourseNames: List<String>,
    previewPalettes: Map<String, CoursePalette>,
    brandAccent: Color,
    onSelectPalette: (String) -> Unit,
    onClearAllCourseColors: () -> Unit,
    onPickCourseColor: (String) -> Unit,
) {
    val dark = IsDark

    Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
        Text(
            text = "内置色盘",
            fontSize = CdsType.bodySm,
            fontWeight = FontWeight.SemiBold,
            color = InkMid,
            modifier = Modifier.padding(start = CdsSpace.xs),
        )
        Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
            COURSE_PALETTE_PRESETS.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                ) {
                    pair.forEach { preset ->
                        val selected = draft.paletteId == preset.id
                        val cardShape = RoundedCornerShape(CdsRadius.lg)
                        val borderColor = if (selected) brandAccent else CdsBorder.hairline
                        val borderWidth = if (selected) 1.5.dp else 0.5.dp
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(cardShape)
                                .background(CardWhite)
                                .border(borderWidth, borderColor, cardShape)
                                .clickable { onSelectPalette(preset.id) }
                                .padding(CdsSpace.md),
                            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                preset.previewHexes.take(5).forEach { hex ->
                                    val dotColor = remember(hex, dark) {
                                        coursePaletteFromHex(hex, dark)?.dot ?: BrandGreen
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs),
                            ) {
                                Text(
                                    text = preset.label,
                                    fontSize = CdsType.body,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) brandAccent else InkDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = CdsIcons.Check,
                                        contentDescription = "已选中",
                                        tint = brandAccent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    StyleSectionCard(
        title = "单门课程颜色",
        trailingAction = if (draft.courseColors.isNotEmpty()) {
            {
                Text(
                    text = "清除全部",
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.Medium,
                    color = CdsRole.danger,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.sm))
                        .clickable(onClick = onClearAllCourseColors)
                        .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
                )
            }
        } else {
            null
        },
    ) {
        if (distinctCourseNames.isEmpty()) {
            Text(
                text = "同步课表后可为单门课程单独配色",
                fontSize = CdsType.bodySm,
                color = InkGray,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.lg),
            )
        } else {
            distinctCourseNames.forEachIndexed { index, name ->
                val dotColor = previewPalettes[name]?.dot ?: BrandGreen
                val hasCustom = draft.courseColors.containsKey(name)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickCourseColor(name) }
                        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = name,
                        fontSize = CdsType.body,
                        fontWeight = FontWeight.Medium,
                        color = InkDark,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasCustom) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(CdsRadius.pill))
                                .background(CdsBrand.soft)
                                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                        ) {
                            Text(
                                text = "已自定义",
                                fontSize = CdsType.caption,
                                fontWeight = FontWeight.Medium,
                                color = CdsBrand.onSoft,
                            )
                        }
                    }
                    Icon(
                        imageVector = CdsIcons.ChevronRight,
                        contentDescription = null,
                        tint = InkGray,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (index < distinctCourseNames.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = CdsSpace.lg),
                        thickness = 0.5.dp,
                        color = CdsBorder.hairline,
                    )
                }
            }
        }
    }
}

@Composable
private fun CardTabContent(
    draft: ScheduleStyleConfig,
    brandAccent: Color,
    onDraftChange: (ScheduleStyleConfig) -> Unit,
    onCommit: (ScheduleStyleConfig) -> Unit,
    onCommitCurrentDraft: () -> Unit,
) {
    StyleSectionCard(title = "卡片外观") {
        StyleSliderRow(
            label = "圆角大小",
            valueText = "${draft.cardCornerDp} dp",
            value = draft.cardCornerDp.toFloat(),
            valueRange = ScheduleStyleConfig.MIN_CORNER_DP.toFloat()..ScheduleStyleConfig.MAX_CORNER_DP.toFloat(),
            steps = 15,
            brandAccent = brandAccent,
            onValueChange = { v ->
                val snapped = v.roundToInt()
                    .coerceIn(ScheduleStyleConfig.MIN_CORNER_DP, ScheduleStyleConfig.MAX_CORNER_DP)
                onDraftChange(draft.copy(cardCornerDp = snapped))
            },
            onValueChangeFinished = onCommitCurrentDraft,
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
            thickness = 0.5.dp,
            color = CdsBorder.hairline,
        )
        StyleSliderRow(
            label = "不透明度",
            valueText = "${(draft.cardAlpha * 100).roundToInt()}%",
            value = draft.cardAlpha,
            valueRange = ScheduleStyleConfig.MIN_CARD_ALPHA..ScheduleStyleConfig.MAX_CARD_ALPHA,
            steps = 7,
            brandAccent = brandAccent,
            onValueChange = { v ->
                val snapped = ((v * 20f).roundToInt() / 20f)
                    .coerceIn(ScheduleStyleConfig.MIN_CARD_ALPHA, ScheduleStyleConfig.MAX_CARD_ALPHA)
                onDraftChange(draft.copy(cardAlpha = snapped))
            },
            onValueChangeFinished = onCommitCurrentDraft,
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
            thickness = 0.5.dp,
            color = CdsBorder.hairline,
        )
        val surfaceOptions = listOf(
            CardSurfaceStyle.SHADOW,
            CardSurfaceStyle.BORDER,
            CardSurfaceStyle.FLAT,
        )
        StyleSegmentedRow(
            label = "轮廓样式",
            items = listOf("柔阴影", "细描边", "纯平"),
            selectedIndex = surfaceOptions.indexOf(draft.cardSurface).coerceAtLeast(0),
            onSelect = { idx ->
                onCommit(draft.copy(cardSurface = surfaceOptions[idx]))
            },
        )
    }

    StyleSectionCard(title = "文字与信息") {
        val fontScales = listOf(0.85f, 1.0f, 1.15f)
        val fontScaleIndex = when {
            draft.fontScale <= 0.92f -> 0
            draft.fontScale >= 1.08f -> 2
            else -> 1
        }
        StyleSegmentedRow(
            label = "文字大小",
            items = listOf("紧凑", "标准", "大号"),
            selectedIndex = fontScaleIndex,
            onSelect = { idx ->
                onCommit(draft.copy(fontScale = fontScales[idx]))
            },
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
            thickness = 0.5.dp,
            color = CdsBorder.hairline,
        )
        val bottomOptions = listOf(CardBottomStyle.FROSTED, CardBottomStyle.INLINE)
        StyleSegmentedRow(
            label = "底部信息栏",
            items = listOf("遮罩条", "简约行内"),
            selectedIndex = bottomOptions.indexOf(draft.bottomBarStyle).coerceAtLeast(0),
            onSelect = { idx ->
                onCommit(draft.copy(bottomBarStyle = bottomOptions[idx]))
            },
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
            thickness = 0.5.dp,
            color = CdsBorder.hairline,
        )
        StyleSwitchRow(
            title = "显示教师",
            checked = draft.showTeacher,
            onCheckedChange = { onCommit(draft.copy(showTeacher = it)) },
            showDivider = true,
        )
        StyleSwitchRow(
            title = "显示教室",
            checked = draft.showPlace,
            onCheckedChange = { onCommit(draft.copy(showPlace = it)) },
        )
    }
}

@Composable
private fun LayoutTabContent(
    draft: ScheduleStyleConfig,
    brandAccent: Color,
    onDraftChange: (ScheduleStyleConfig) -> Unit,
    onCommit: (ScheduleStyleConfig) -> Unit,
    onCommitCurrentDraft: () -> Unit,
) {
    StyleSectionCard(title = "网格尺寸与线条") {
        val minRow = ScheduleStyleConfig.MIN_ROW_HEIGHT_DP
        val maxRow = ScheduleStyleConfig.MAX_ROW_HEIGHT_DP
        StyleSliderRow(
            label = "单节行高",
            valueText = "${draft.rowHeightDp} dp",
            value = draft.rowHeightDp.toFloat(),
            valueRange = minRow.toFloat()..maxRow.toFloat(),
            steps = ((maxRow - minRow) / 4) - 1,
            brandAccent = brandAccent,
            onValueChange = { v ->
                val snapped = (minRow + ((v - minRow) / 4f).roundToInt() * 4).coerceIn(minRow, maxRow)
                onDraftChange(draft.copy(rowHeightDp = snapped))
            },
            onValueChangeFinished = onCommitCurrentDraft,
        )
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
            thickness = 0.5.dp,
            color = CdsBorder.hairline,
        )
        val gridLineOptions = listOf(
            GridLineStyle.SOLID,
            GridLineStyle.DASHED,
            GridLineStyle.NONE,
        )
        StyleSegmentedRow(
            label = "网格线",
            items = listOf("实线", "虚线", "隐藏"),
            selectedIndex = gridLineOptions.indexOf(draft.gridLineStyle).coerceAtLeast(0),
            onSelect = { idx ->
                onCommit(draft.copy(gridLineStyle = gridLineOptions[idx]))
            },
        )
    }

    StyleSectionCard(title = "显示选项") {
        StyleSwitchRow(
            title = "显示左侧起止时间",
            subtitle = "关闭后仅显示节次号，扩大课程列宽",
            checked = draft.showTimeAxis,
            onCheckedChange = { onCommit(draft.copy(showTimeAxis = it)) },
            showDivider = true,
        )
        StyleSwitchRow(
            title = "显示当前时间红线",
            subtitle = "在本周课表标注当前时刻",
            checked = draft.showNowLine,
            onCheckedChange = { onCommit(draft.copy(showNowLine = it)) },
            showDivider = true,
        )
        StyleSwitchRow(
            title = "显示非本周课程",
            subtitle = "空白时段以置灰样式展示其他周课程",
            checked = draft.showNonCurrentWeek,
            onCheckedChange = { onCommit(draft.copy(showNonCurrentWeek = it)) },
        )
    }
}

@Composable
private fun StyleSectionCard(
    title: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardShape = RoundedCornerShape(CdsRadius.xl)
    Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
        if (title != null || trailingAction != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CdsSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        fontSize = CdsType.bodySm,
                        fontWeight = FontWeight.SemiBold,
                        color = InkMid,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                trailingAction?.invoke()
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(CardWhite)
                .border(0.5.dp, CdsBorder.hairline, cardShape),
            content = content,
        )
    }
}

@Composable
private fun StyleSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    brandAccent: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                fontSize = CdsType.bodySm,
                fontWeight = FontWeight.SemiBold,
                color = brandAccent,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = SliderDefaults.colors(
                thumbColor = CdsBrand.fill,
                activeTrackColor = CdsBrand.fill,
                inactiveTrackColor = alpha2,
                activeTickColor = Color.White.copy(alpha = 0.45f),
                inactiveTickColor = CdsBorder.normal,
            ),
        )
    }
}

@Composable
private fun StyleSegmentedRow(
    label: String,
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
    ) {
        Text(
            text = label,
            fontSize = CdsType.body,
            fontWeight = FontWeight.Medium,
            color = InkDark,
        )
        CdsSegmented(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun StyleSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDivider: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.md),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = CdsType.caption,
                    color = InkGray,
                    modifier = Modifier.padding(top = CdsSpace.hairline),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CdsBrand.fill,
                uncheckedThumbColor = if (IsDark) InkMid else CardWhite,
                uncheckedTrackColor = alpha2,
                uncheckedBorderColor = CdsBorder.normal,
            ),
        )
    }
    if (showDivider) {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = CdsSpace.lg),
            thickness = 0.5.dp,
            color = CdsBorder.hairline,
        )
    }
}

private fun samplePreviewCourses(): Pair<List<CourseBlock>, List<CourseBlock>> {
    val active = listOf(
        CourseBlock(
            name = "高等数学",
            place = "松江一教 2104",
            teacher = "张明",
            campus = "松江",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = listOf(1),
            weeksText = "第1周",
        ),
        CourseBlock(
            name = "大学英语",
            place = "松江二教 1208",
            teacher = "李华",
            campus = "松江",
            dayOfWeek = 2,
            startPeriod = 3,
            endPeriod = 4,
            weeks = listOf(1),
            weeksText = "第1周",
        ),
        CourseBlock(
            name = "程序设计",
            place = "信息楼 305",
            teacher = "王磊",
            campus = "松江",
            dayOfWeek = 4,
            startPeriod = 1,
            endPeriod = 2,
            weeks = listOf(1),
            weeksText = "第1周",
        ),
    )
    val inactive = listOf(
        CourseBlock(
            name = "物理实验",
            place = "实验楼 B202",
            teacher = "陈静",
            campus = "松江",
            dayOfWeek = 3,
            startPeriod = 1,
            endPeriod = 2,
            weeks = listOf(2),
            weeksText = "第2周",
        ),
    )
    return active to inactive
}
