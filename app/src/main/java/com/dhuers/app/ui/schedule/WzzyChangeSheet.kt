package com.dhuers.app.ui.schedule

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsBrand
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.WzzyRepository
import com.dhuers.app.ui.glass.liquidPress
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.SageBg

private val RedAccent = com.dhuers.app.ui.theme.cds.CdsRole.danger

/**
 * 课程页右上角的「调课」胶囊。
 *
 * 只在金智（梧州）后端出现。有未过期的调课时，数字用红底白字，
 * 没有就是普通灰字——不让它长期顶着一个红点制造焦虑。
 */
@Composable
fun WzzyChangeChip(count: Int, loading: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .background(CardWhite).cdsTopHighlight()
            .liquidPress(pressedScale = 0.985f) { onClick() }
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs),
    ) {
        Text(
            "调课",
            fontSize = CdsType.caption,
            color = if (count > 0) InkDark else InkGray,
            fontWeight = if (count > 0) FontWeight.Medium else FontWeight.Normal,
        )
        when {
            loading -> CircularProgressIndicator(
                Modifier.size(10.dp), strokeWidth = 1.5.dp, color = InkGray,
            )
            count > 0 -> {
                // ★ 数字要在圆里真的居中。
                //
                //   原来 17dp 圆 + 10sp/默认行高：字盒比圆矮一截，
                //   而字形在行盒里天然偏下（ascent 比 descent 高），
                //   于是视觉上整体沉下去约 1dp，红点看着「数字没坐正」。
                //   修法：行高压到与字号相等（10sp/10sp），行盒不再留空，
                //   再按字位微提 0.5dp 抵掉字形自身的不对称。
                val label = when {
                    count > 99 -> "99+"
                    else -> "$count"
                }
                val box = when {
                    label.length >= 3 -> 21.dp
                    label.length == 2 -> 19.dp
                    else -> 17.dp
                }
                val fs = when {
                    label.length >= 3 -> 8.5.sp
                    label.length == 2 -> 9.5.sp
                    else -> 10.5.sp
                }
                Box(
                    Modifier
                        .size(box)
                        .clip(CircleShape)
                        .background(RedAccent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = fs,
                        lineHeight = fs,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.offset(y = (-0.5).dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WzzyChangeSheet(
    changes: List<WzzyRepository.LessonChange>,
    currentWeek: Int,
    readIds: Set<String>,
    onRead: (String) -> Unit,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sorted = changes.sortedByDescending { it.week }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SageBg,  // ModalBottomSheet 要 Color，appBackground() 是 Brush
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = CdsSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "调课通知",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(CdsRadius.panel))
                    .liquidPress(pressedScale = 0.985f) { onRefresh() },
                contentAlignment = Alignment.Center,
            ) { Icon(CdsIcons.Refresh, "刷新", tint = InkMid, modifier = Modifier.size(17.dp)) }
        }

        if (sorted.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center,
            ) { Text("这学期还没有调课通知", fontSize = CdsType.body, color = InkGray) }
            return@ModalBottomSheet
        }

        LazyColumn(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = CdsSpace.lg),
            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            items(sorted, key = { it.key }) { c ->
                ChangeRow(
                    c = c,
                    currentWeek = currentWeek,
                    read = c.key in readIds,
                    onMarkRead = { onRead(c.key) },
                )
            }
            item { Spacer(Modifier.height(CdsSpace.xl)) }
        }
    }
}

@Composable
private fun ChangeRow(
    c: WzzyRepository.LessonChange,
    currentWeek: Int,
    read: Boolean,
    /** 只有点「已读」胶囊才调用；点卡片本身不算读 */
    onMarkRead: () -> Unit,
) {
    val (tag, tagColor) = when (c.kind) {
        "停课" -> "停课" to CdsRole.danger
        "补课" -> "补课" to com.dhuers.app.ui.theme.cds.CdsBrand.ink
        else -> "调课" to CdsRole.warning
    }
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (read) 0.55f else 1f }
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(CdsRadius.md))
                    .background(tagColor.copy(alpha = 0.12f))
                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
            ) {
                Text(tag, fontSize = CdsType.caption, color = tagColor, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.size(8.dp))
            Text(
                c.course,
                fontSize = CdsType.title,
                color = InkDark,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            val w = c.week
            if (w > 0) {
                Text(
                    when {
                        w == currentWeek -> "本周"
                        w == currentWeek + 1 -> "下周"
                        w > currentWeek -> "${w}周"
                        else -> "${w}周 已过"
                    },
                    fontSize = CdsType.caption,
                    color = if (w >= currentWeek) InkMid else InkGray,
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))
        // 变化：调前 → 调后，只写有值的一侧
        val before = listOf(c.weekBefore.takeIf { it.isNotBlank() }?.let { "${it}周" },
            c.periodBefore.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" ")
        val after = listOf(c.weekAfter.takeIf { it.isNotBlank() }?.let { "${it}周" },
            c.periodAfter.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" ")
        val place = listOf(c.roomBefore, c.roomAfter).filter { it.isNotBlank() }.distinct()
            .joinToString(" → ")

        if (before.isNotBlank() || after.isNotBlank()) {
            Text(
                if (after.isBlank()) before else if (before.isBlank()) after else "$before → $after",
                fontSize = CdsType.body,
                color = InkDark,
            )
            Spacer(Modifier.height(CdsSpace.xs))
        }
        val sub = listOfNotNull(
            place.ifBlank { null },
            c.teacher.ifBlank { null },
            c.reason.ifBlank { null },
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
            Text(sub, fontSize = CdsType.caption, color = InkGray, lineHeight = 16.sp)
        }
        if (c.noticeAt.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
            Spacer(Modifier.height(CdsSpace.xs))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "通知时间 ${c.noticeAt}",
                    fontSize = CdsType.caption,
                    color = InkGray,
                    modifier = Modifier.weight(1f),
                )
                // ★ 已读是「整理」动作，和课程页其它整理按钮一样用描边小胶囊，
                //   与学习通通知中心那颗「已读」保持同一形状、同一字号、同一按压档。
                if (!read) ReadChipButton(onClick = onMarkRead)
            }
        } else if (!read) {
            Spacer(Modifier.height(CdsSpace.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ReadChipButton(onClick = onMarkRead)
            }
        }
    }
}

/**
 * 「已读」小胶囊。
 *
 * 样式逐项对齐学习通通知中心的 NoticeChipButton：
 * 50% 圆角、卡片底、1dp 发丝描边、11sp/15sp、不换行、水平 10dp 垂直 4dp、
 * 按压 0.94。两处形状一致，用户不会觉得是两套东西。
 */
@Composable
private fun ReadChipButton(onClick: () -> Unit) {
    Text(
        "已读",
        color = InkMid,
        fontSize = CdsType.caption,
        lineHeight = 15.sp,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CardWhite).cdsTopHighlight()
            .border(1.dp, Hairline, RoundedCornerShape(50))
            .liquidPress(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
    )
}
