package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.model.ExamItem
import com.dhuers.app.data.model.ScoreItem
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsType

/** 考试排序：有时间的按时间升序在前，解析不出时间的排最后 */
internal fun sortExams(list: List<ExamItem>) = list.sortedWith(
    compareBy(
        { if (it.startAt > 0L) 0 else 1 },
        { it.startAt },
        { it.course },
    )
)

/** 顶部小图标动作（刷新） */
@Composable
internal fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.panel))
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, tint = InkMid, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(CdsSpace.xs))
        Text(label, fontSize = CdsType.bodySm, color = InkMid)
    }
}

/** 把时间戳格式化成「MM-dd HH:mm」 */
internal fun formatStudyTime(ts: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
        .format(java.util.Date(ts))

private val DHU_ZH_TERM_RE = Regex("""^(\d{4})(\d{4})学年第([一二三123])学期$""")
private val DHU_CODE_TERM_RE = Regex("""^(\d{4})(\d{4})([as])$""", RegexOption.IGNORE_CASE)

/** 学期键归一化：统一将东华中文/代码学期与短横线学期转为 YYYY-YYYY-T */
internal fun termKey(raw: String): String {
    val trimmed = raw.trim()
    DHU_ZH_TERM_RE.matchEntire(trimmed)?.let { m ->
        val termNum = when (m.groupValues[3]) {
            "一", "1" -> "1"
            "二", "2" -> "2"
            else -> "3"
        }
        return "${m.groupValues[1]}-${m.groupValues[2]}-$termNum"
    }
    DHU_CODE_TERM_RE.matchEntire(trimmed)?.let { m ->
        val termNum = if (m.groupValues[3].equals("a", ignoreCase = true)) "1" else "2"
        return "${m.groupValues[1]}-${m.groupValues[2]}-$termNum"
    }
    val parts = trimmed.split("-")
    return if (parts.size >= 3) parts.take(3).joinToString("-") else trimmed.ifBlank { "未知" }
}

/** 学期显示名：「2025-2026-1」转为「25-26 秋」，「2025-2026-2」转为「25-26 春」 */
internal fun termLabel(term: String): String {
    val normalized = if (term.isBlank() || term.contains("-")) term else termKey(term)
    val p = normalized.split("-")
    return if (p.size >= 3) {
        val a = p[0].takeLast(2)
        val b = p[1].takeLast(2)
        val season = when (p[2]) {
            "1" -> "秋"
            "2" -> "春"
            else -> "第${p[2]}学期"
        }
        "$a-$b $season"
    } else term
}

/** 学期切换 chip：选中实心，未选中白底 */
@Composable
internal fun TermChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (selected) BrandGreen else CardWhite)
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            label,
            fontSize = CdsType.bodySm,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else InkMid,
        )
    }
}

@Composable
internal fun OverviewCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = CdsType.display,
            fontWeight = FontWeight.Bold,
            color = InkDark,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(label, fontSize = CdsType.caption, color = InkGray)
    }
}

/** 成绩一行：课名 + 成绩，下方小字性质/学分/绩点，左侧一条档位色 */
@Composable
internal fun ScoreRow(item: ScoreItem) {
    val level = scoreLevelOf(item.score)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 34.dp)
                .clip(RoundedCornerShape(CdsRadius.xs))
                .background(levelColor(level))
        )
        Spacer(Modifier.width(CdsSpace.md))

        Column(Modifier.weight(1f)) {
            Text(
                item.course,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 2,
            )
            val meta = buildList {
                if (item.nature.isNotBlank()) add(item.nature)
                if (item.credit.isNotBlank()) add("${item.credit} 学分")
                if (item.gpa.isNotBlank()) add("绩点 ${item.gpa}")
                if (item.teacher.isNotBlank()) add(item.teacher)
            }.joinToString(" | ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(meta, fontSize = CdsType.caption, color = InkGray, maxLines = 1)
            }
        }

        Spacer(Modifier.width(CdsSpace.md))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                item.score.ifBlank { "—" },
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = if (level == ScoreLevel.Fail) CdsPalette.studyCatalogCardFgRed else InkDark,
            )
            if (level != ScoreLevel.Unknown) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(level.label, fontSize = CdsType.caption, color = levelColor(level))
            }
        }
    }
}

private fun levelColor(level: ScoreLevel): Color = when (level) {
    ScoreLevel.Excellent -> CdsPalette.studylevelColorToneGreen
    ScoreLevel.Good -> CdsPalette.studylevelColorToneBlue
    ScoreLevel.Middle -> CdsPalette.studylevelColorToneViolet
    ScoreLevel.Pass -> CdsPalette.studylevelColorToneAmber
    ScoreLevel.Fail -> CdsPalette.sharedFriendMenuDialToneRed
    ScoreLevel.Unknown -> CdsPalette.studylevelColorToneGray
}

internal fun format1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
internal fun format2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)

/** 考试一行：课名 + 考场座位，下方小字时间 */
@Composable
internal fun ExamRow(item: ExamItem) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.course,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            val placeText = buildList {
                if (item.place.isNotBlank()) add(item.place)
                if (item.seat.isNotBlank()) add("${item.seat} 号")
            }.joinToString(" ")
            if (placeText.isNotBlank()) {
                Spacer(Modifier.width(CdsSpace.sm))
                Text(placeText, fontSize = CdsType.bodySm, color = InkMid, maxLines = 1)
            }
        }
        val sub = buildList {
            if (item.timeText.isNotBlank()) add(item.timeText)
            if (item.name.isNotBlank()) add(item.name)
        }.joinToString(" | ")
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Text(sub, fontSize = CdsType.caption, color = InkGray, maxLines = 2)
        }
    }
}

@Composable
internal fun LoadingRow(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.lg),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = BrandGreen,
        )
        Spacer(Modifier.width(CdsSpace.sm))
        Text(text, fontSize = CdsType.bodySm, color = InkMid)
    }
}

@Composable
internal fun HintBlock(
    title: String,
    desc: String,
    action: String,
    onAction: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = CdsSpace.sm)
    ) {
        Text(title, fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
        Spacer(Modifier.height(CdsSpace.xs))
        Text(desc, fontSize = CdsType.bodySm, lineHeight = 19.sp, color = InkMid)
        Spacer(Modifier.height(CdsSpace.md))
        Row(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.panel))
                .background(BrandGreen)
                .clickable { onAction() }
                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
        ) {
            Text(action, fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium)
        }
    }
}
