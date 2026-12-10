package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * 「回家」日历。
 *
 * 交互（按主人要求）：
 *   1. 打开默认停在**本月**
 *   2. 左右滑看上下月
 *   3. 右上角按钮**真的跳回本月**（之前是个空壳，点了没反应，已修）
 *   4. **长按某天**弹出状态选择，可手动改「能不能接」
 *
 * 页码设计：page = RANGE 是本月，往左负数、往右正数。
 * 「回到本月」就是 animateScrollToPage(RANGE)，不需要重算月份。
 */
@Composable
internal fun HomeCalendarScreen(
    today: LocalDate = LocalDate.now(),
    store: PickOverrideStore? = null,
    haptic: () -> Unit = {},
) {
    val range = 24
    val base = remember(today) { YearMonth.from(today) }
    val pagerState = rememberPagerState(initialPage = range) { range * 2 + 1 }
    val scope = rememberCoroutineScope()

    var overrides by remember { mutableStateOf<PickOverrideMap>(emptyMap()) }
    /** 长按选中的日期，非空时显示编辑弹窗 */
    var editing by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(store) {
        overrides = store?.load() ?: emptyMap()
    }

    fun setOverride(date: LocalDate, value: PickOverride?) {
        val next = overrides.toMutableMap()
        if (value == null) next.remove(date) else next[date] = value
        overrides = next
        store?.save(next)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        val shown = base.plusMonths((pagerState.currentPage - range).toLong())

        // ── 顶部：年月 + 回到本月
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${shown.year} 年 ${shown.monthValue} 月",
                fontSize = CdsType.display,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            Spacer(Modifier.weight(1f))

            // 真按钮：不在本月时才出现，点了滑回本月
            if (shown != base) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .background(BrandGreen)
                        .clickable {
                            haptic()
                            scope.launch { pagerState.animateScrollToPage(range) }
                        }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                ) {
                    Text(
                        "回到本月",
                        fontSize = CdsType.bodySm,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                    )
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "夜班（20:00 才上班）和休息日能来接 · 长按日期可改",
            fontSize = CdsType.caption,
            color = InkGray,
        )

        Spacer(Modifier.height(CdsSpace.md))

        // ── 星期表头
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { w ->
                Text(
                    w,
                    modifier = Modifier.weight(1f),
                    fontSize = CdsType.caption,
                    color = InkGray,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))

        // ── 月份分页
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            pageSpacing = 12.dp,
        ) { page ->
            val ym = base.plusMonths((page - range).toLong())
            MonthGrid(
                ym = ym,
                today = today,
                overrides = overrides,
                onLongPress = { d ->
                    haptic()
                    editing = d
                },
            )
        }

        Spacer(Modifier.height(CdsSpace.lg))

        // ── 图例
        Row(verticalAlignment = Alignment.CenterVertically) {
            LegendDot(BrandGreen, "可接送")
            Spacer(Modifier.size(14.dp))
            LegendDot(InkGray.copy(alpha = 0.5f), "上班")
            Spacer(Modifier.size(14.dp))
            LegendDot(CdsPalette.sharedFriendMenuDialToneRed, "手动改过")
        }
    }

    editing?.let { date ->
        DayOverrideDialog(
            date = date,
            current = overrides[date],
            autoCanPick = ShiftCycle.canPickUp(date),
            onDismiss = { editing = null },
            onPick = { v ->
                setOverride(date, v)
                editing = null
            },
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.size(5.dp))
        Text(label, fontSize = CdsType.caption, color = InkGray)
    }
}

/** 单月网格。按周一到周日排 7 列，第一天前用空格补齐。 */
@Composable
private fun MonthGrid(
    ym: YearMonth,
    today: LocalDate,
    overrides: PickOverrideMap,
    onLongPress: (LocalDate) -> Unit,
) {
    val first = ym.atDay(1)
    val leading = (first.dayOfWeek.value - 1 + 7) % 7
    val days = ym.lengthOfMonth()
    val rows = (leading + days + 6) / 7

    Column(Modifier.fillMaxWidth()) {
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val cellIndex = r * 7 + c
                    val dayNum = cellIndex - leading + 1
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(0.86f)
                            .padding(CdsSpace.hairline),
                    ) {
                        if (dayNum in 1..days) {
                            val date = ym.atDay(dayNum)
                            DayCell(
                                date = date,
                                isToday = date == today,
                                override = overrides[date],
                                onLongPress = { onLongPress(date) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 单个日期格。
 *
 * 数字 15sp 是主角，班次短名 10sp 在下方，绿勾钉右下角。
 * 手动改过的日期右上角加一个小红点，一眼能看出「这天不是自动算的」。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DayCell(
    date: LocalDate,
    isToday: Boolean,
    override: PickOverride?,
    onLongPress: () -> Unit,
) {
    val kind = ShiftCycle.kindOf(date)
    val canPick = when (override) {
        PickOverride.ForcePick -> true
        PickOverride.ForceNoPick -> false
        null -> ShiftCycle.canPickUp(date)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.86f)
            .clip(RoundedCornerShape(CdsRadius.panel))
            .background(if (isToday) BrandGreen.copy(alpha = 0.08f) else Color.Transparent)
            // 长按改状态；单击留给未来的「看详情」，暂时也接长按同款
            .combinedClickable(
                onClick = { onLongPress() },
                onLongClick = { onLongPress() },
            ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = CdsSpace.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "${date.dayOfMonth}",
                fontSize = CdsType.title,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                color = if (isToday) BrandGreen else InkDark,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                kind.short,
                fontSize = CdsType.caption,
                lineHeight = 12.sp,
                color = when (kind) {
                    // 夜班：20:00 才上班，白天在家，可以接
                    ShiftKind.NIGHT -> CdsPalette.studyDayCellFgBlue
                    ShiftKind.REST -> BrandGreen.copy(alpha = 0.85f)
                    // 白班：08:00–20:00 在岗
                    ShiftKind.WHITE -> InkGray.copy(alpha = 0.8f)
                },
            )
        }

        // 手动改过：右上角小红点
        if (override != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = CdsSpace.xs, top = CdsSpace.xs)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(CdsPalette.studyErrorBannerBgRed)
            )
        }

        // 可接送：右下角小绿勾
        if (canPick) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = CdsSpace.xs, bottom = CdsSpace.hairline)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(BrandGreen),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.Check,
                    contentDescription = "家长可接送",
                    tint = Color.White,
                    modifier = Modifier.size(7.dp),
                )
            }
        }
    }
}

/**
 * 长按后的状态选择。
 *
 * 三选一，第三项是「恢复自动」：
 * 手动改过之后必须能退回自动推算，否则一旦点错就永久错。
 */
@Composable
private fun DayOverrideDialog(
    date: LocalDate,
    current: PickOverride?,
    autoCanPick: Boolean,
    onDismiss: () -> Unit,
    onPick: (PickOverride?) -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(20.dp),
        ) {
            Text(
                "${date.monthValue} 月 ${date.dayOfMonth} 日",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                "自动排班是「${ShiftCycle.kindOf(date).label}」，" +
                    if (autoCanPick) "可接送" else "不能接送",
                fontSize = CdsType.caption,
                color = InkGray,
            )

            Spacer(Modifier.height(CdsSpace.lg))

            OptionRow(
                label = "可以接送",
                selected = current == PickOverride.ForcePick,
                onClick = { onPick(PickOverride.ForcePick) },
            )
            Spacer(Modifier.height(CdsSpace.sm))
            OptionRow(
                label = "不能接送",
                selected = current == PickOverride.ForceNoPick,
                onClick = { onPick(PickOverride.ForceNoPick) },
            )
            Spacer(Modifier.height(CdsSpace.sm))
            OptionRow(
                label = "恢复自动",
                selected = current == null,
                onClick = { onPick(null) },
            )

            Spacer(Modifier.height(CdsSpace.lg))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "关闭",
                    fontSize = CdsType.body,
                    color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .clickable { onDismiss() }
                        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
                )
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(
                if (selected) BrandGreen.copy(alpha = 0.10f) else InkDark.copy(alpha = 0.04f)
            )
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = CdsType.body,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) BrandGreen else InkDark,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                CdsIcons.Check,
                contentDescription = null,
                tint = BrandGreen,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}
