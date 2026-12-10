package com.dhuers.app.ui.friends

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dhuers.app.data.local.Friend
import com.dhuers.app.data.model.CourseBlock
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid

/**
 * 共同空闲。
 *
 * ── 做法 ────────────────────────────────────────────────────────
 * 把「我 + 勾选的好友」按周铺成 7 天 × 节次的占用矩阵：
 * 某一格只要有人有课就标占用，全部为空才是共同时段。
 *
 * ── 左右滑动切周 ────────────────────────────────────────────────
 * 矩阵本身是一页一周，用 HorizontalPager 横滑翻周，和好友课表那边的
 * 翻周手势一致（那边也是左右滑）。行数按「所有课程的最大结束节」固定，
 * 各页高度一样，滑动时不会跳。
 *
 * ── 为什么全本地算 ──────────────────────────────────────────────
 * 好友课表本来就存在本机，不需要服务器。人数上限 6。
 * 停课/调课不参与计算：那是「我这周」的临时调整，好友那侧没有对应概念。
 */
private const val MAX_PEOPLE = 6

@Composable
fun FreeTimeDialog(
    week: Int,
    meName: String,
    meCourses: List<CourseBlock>,
    friends: List<Friend>,
    onDismiss: () -> Unit,
    /** 打开时默认勾上的人：从某位好友的课表里进来，就是她 */
    presetFriendIds: Set<String> = emptySet(),
    /** 学期总周数：决定能滑到第几周 */
    termWeeks: Int = 20,
    /** 我的停课/调课规则：只在「我」这一侧生效（好友没有这个概念） */
    myAdjustments: List<com.dhuers.app.data.model.CourseAdjustment> = emptyList(),
    /** 我隐藏掉的课程：连「有课」都不该算 */
    myHidden: Set<String> = emptySet(),
) {
    var friendIds by remember(presetFriendIds) { mutableStateOf(presetFriendIds) }
    val picked = friends.filter { it.id in friendIds }

    fun nameOf(f: Friend) = f.nickname.ifBlank { f.code.ifBlank { "好友" } }

    // 参与者：我 + 勾选的人（课程都不做周过滤，按周过滤放到每页里做）
    /**
     * 三元素：名字 / 课程 / 是不是我。
     *
     * 只有「我」这一侧套停课与调课：好友课表里没有这个概念，
     * 套上去只会把她的课算错。
     */
    val groups: List<Triple<String, List<CourseBlock>, Boolean>> = buildList {
        add(
            Triple(
                meName.ifBlank { "我" },
                meCourses.filter { it.stableKey !in myHidden },
                true,
            ),
        )
        picked.forEach { add(Triple(nameOf(it), it.courses, false)) }
    }

    // 行数固定：取所有参与者课程的最大结束节，避免每页高度不同导致滑动时跳
    // 行数取「我 + 好友」所有课的结束节，再加上调课可能挪到的新节次
    val maxPeriod = (
        groups.flatMap { it.second }.map { it.endPeriod } +
            myAdjustments.filter { it.isMove }.map { it.targetEndPeriod }
        ).maxOrNull() ?: 0
    // 节次数按实际最大节取：有的学校 12 节、有的 14 节，
    // 以前写死 12，多出来的节次直接不画。
    // 8 / 10 两档保留，是为了节次少的学校表格不至于空一大片。
    // 行数 = 实际最大节次，但**至少 12 行**：
    // 共同空闲的意义是「这一周哪几节大家都有空」，
    // 不能因为两个人都没在 11、12 节上过课，就把这几节从表里抹掉。
    // 上界 16 防极端配置把弹窗撑爆。
    val rowCount = maxOf(maxPeriod, 12).coerceAtMost(16)
    // 行高按实际算：格子 18dp + CdsSpace.hairline(2dp) = 20dp/行。
    // 之前按 19dp 估，12 行的高度只够画 10 行出头，第 11 节就被裁掉了。
    val rowHeight = 20.dp
    val gridHeight = rowHeight * rowCount + 4.dp

    val safeWeeks = termWeeks.coerceAtLeast(1)
    val pagerState = rememberPagerState(
        initialPage = (week - 1).coerceIn(0, safeWeeks - 1),
        pageCount = { safeWeeks },
    )
    val currentWeek = pagerState.currentPage + 1

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // 弹窗总高必须能在竖屏里放下：节次多的学校（12—14 节）会把表格顶出屏幕，
        // 之前第 11 节只能露出半截。这里给整体加上限 + 纵向滚动，
        // 表格本身仍是固定高度，左右滑不受影响。
        val screenHeightDp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
        Column(
            Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = (screenHeightDp * 0.86f).dp)
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("共同空闲", fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
                    Text(
                        "第 $currentWeek 周 · 左右滑动换周 · 绿格是所有人都没课的时间",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }
                TextButton(onClick = onDismiss) { Text("关闭", fontSize = CdsType.body, color = InkMid) }
            }

            Spacer(Modifier.height(CdsSpace.xs))

            // ── 选人
            Column(
                Modifier
                    .heightIn(max = 132.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.xs),
            ) {
                friends.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                        row.forEach { f ->
                            val on = f.id in friendIds
                            val disabled = !on && 1 + friendIds.size >= MAX_PEOPLE
                            PersonChip(
                                label = nameOf(f),
                                selected = on,
                                enabled = !disabled,
                                hint = if (!f.hasSchedule()) "未抓课表" else "",
                                onTap = {
                                    friendIds = if (on) friendIds - f.id else friendIds + f.id
                                },
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (friends.isEmpty()) {
                    Text("先添加好友并抓一份对方的课表", fontSize = CdsType.caption, color = InkGray)
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            // ── 周标题（列固定，不随页滑动）
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(CdsSpace.xl))
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                    Text(
                        d,
                        fontSize = CdsType.caption,
                        color = InkGray,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(CdsSpace.xs))

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().height(gridHeight),
            ) { page ->
                FreeGrid(
                    weekNumber = page + 1,
                    groups = groups,
                    rowCount = rowCount,
                    adjustments = myAdjustments,
                )
            }

            Spacer(Modifier.height(CdsSpace.sm))
            val freeCount = remember(currentWeek, groups, rowCount, myAdjustments) {
                countFree(currentWeek, groups, rowCount, myAdjustments)
            }
            Text(
                if (picked.isEmpty()) {
                    "先勾几位好友，绿格会跟着算。"
                } else {
                    "第 $currentWeek 周共 $freeCount 个共同空闲节次（${picked.size + 1} 人）"
                },
                fontSize = CdsType.caption,
                color = InkMid,
            )
        }
    }
}

/**
 * 某一周的占用表：格 → 有课人数。
 *
 * 「我」这一侧先套 applyAdjustments：
 *   · 停课的从这一周剔除
 *   · 调课挪到新位置（原位置留下占位，这里再滤掉）
 * 好友那侧只按周过滤 —— 她的课表没有停课/调课。
 */
private fun occupiedOf(
    weekNumber: Int,
    groups: List<Triple<String, List<CourseBlock>, Boolean>>,
    adjustments: List<com.dhuers.app.data.model.CourseAdjustment>,
): Map<Pair<Int, Int>, Int> {
    val map = HashMap<Pair<Int, Int>, Int>()
    for ((_, list, isMe) in groups) {
        val effective = if (isMe && adjustments.isNotEmpty()) {
            com.dhuers.app.data.model
                .applyAdjustments(list, adjustments, weekNumber)
                .filterNot { it.isPlaceholder }
                .map { it.course }
        } else {
            list
        }
        val cells = HashSet<Pair<Int, Int>>()
        for (c in effective) {
            if (weekNumber !in c.weeks) continue
            for (p in c.startPeriod..c.endPeriod) cells += (c.dayOfWeek to p)
        }
        for (cell in cells) map[cell] = (map[cell] ?: 0) + 1
    }
    return map
}

/** 一页 = 一周：7 天 × 节次的占用矩阵 */
@Composable
private fun FreeGrid(
    weekNumber: Int,
    groups: List<Triple<String, List<CourseBlock>, Boolean>>,
    rowCount: Int,
    adjustments: List<com.dhuers.app.data.model.CourseAdjustment>,
) {
    val occupied = remember(weekNumber, groups, rowCount, adjustments) {
        occupiedOf(weekNumber, groups, adjustments)
    }

    Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.hairline)) {
        for (p in 1..rowCount) {
            Row(
                Modifier.fillMaxWidth().height(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "$p",
                    fontSize = CdsType.caption,
                    color = InkGray,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(26.dp),
                )
                for (d in 1..7) {
                    val busy = occupied[(d to p)] != null
                    // 底色 120ms EaseSnap 过渡：勾人 / 翻周时能看清哪几格被填掉
                    val fill by androidx.compose.animation.animateColorAsState(
                        targetValue = if (busy) Color.Black.copy(alpha = 0.06f) else BrandGreenSoft,
                        animationSpec = androidx.compose.animation.core.tween(
                            durationMillis = if (com.dhuers.app.ui.theme.cds
                                .CdsReduceMotion.enabled
                            ) 120 else 0,
                            easing = com.dhuers.app.ui.theme.cds.CdsMotion.EaseSnap,
                        ),
                        label = "free-$weekNumber-$d-$p",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 1.5.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(fill)
                            .border(
                                0.5.dp,
                                if (busy) Color.Transparent else BrandGreen.copy(alpha = 0.35f),
                                RoundedCornerShape(5.dp),
                            ),
                    )
                }
            }
        }
    }
}

/** 某一周的空闲格数 */
private fun countFree(
    weekNumber: Int,
    groups: List<Triple<String, List<CourseBlock>, Boolean>>,
    rowCount: Int,
    adjustments: List<com.dhuers.app.data.model.CourseAdjustment>,
): Int {
    val occupied = occupiedOf(weekNumber, groups, adjustments)
    return (1..rowCount).sumOf { p -> (1..7).count { d -> occupied[(d to p)] == null } }
}

@Composable
private fun PersonChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    hint: String,
    onTap: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) BrandGreen else Color.Black.copy(alpha = 0.06f))
            .emilTap(enabled = enabled, onTap = onTap)
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = CdsType.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = when {
                selected -> Color.White
                enabled -> InkDark
                else -> InkGray
            },
        )
        if (hint.isNotBlank()) {
            Spacer(Modifier.width(CdsSpace.xs))
            Text(
                hint,
                fontSize = CdsType.caption,
                color = if (selected) Color.White.copy(alpha = 0.8f) else InkGray,
            )
        }
    }
}
