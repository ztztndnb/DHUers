package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import java.time.LocalDate

/**
 * 六级考试倒计时。
 *
 * 日期来源分两层：
 *   1. **已知考期表**（[KNOWN_CET_DATES]）—— 优先级最高。主人确认 2026 年 12 月这场是
 *      **12 月 12 日（周六）**，这与「当月第 3 个周六」的通用规则不同，
 *      说明官方确实会调整，所以已知场次必须用确切日期，不能靠规则推。
 *   2. 超过已知表范围时，退回 CET 通用规则（6 月/12 月第 3 个周六）兜底，
 *      保证 App 不会因为跨年而显示「已结束」。
 *
 * 已过当天（考试当天及之后）会自动滚到下一场，不显示负数。
 */
private val KNOWN_CET_DATES: List<LocalDate> = listOf(
    LocalDate.of(2026, 12, 12),   // 主人确认：2026 年下半年场
    LocalDate.of(2027, 6, 19),    // 2027 上半年（按规则推算，待官方公告后校正）
)

fun nextCetDate(today: LocalDate = LocalDate.now(), override: LocalDate? = null): LocalDate {
    if (override != null && !override.isBefore(today)) return override

    // 先用已知表：取今天之后最近的一场
    KNOWN_CET_DATES.firstOrNull { !it.isBefore(today) }?.let { return it }

    // 已知表用完，按通用规则推算后续场次
    fun thirdSaturday(year: Int, month: Int): LocalDate {
        var d = LocalDate.of(year, month, 1)
        while (d.dayOfWeek.value != 6) d = d.plusDays(1)
        return d.plusWeeks(2)   // 第 3 个周六
    }

    val lastKnownYear = KNOWN_CET_DATES.last().year
    val candidates = buildList {
        for (y in lastKnownYear..lastKnownYear + 2) {
            add(thirdSaturday(y, 6))
            add(thirdSaturday(y, 12))
        }
    }
    return candidates.firstOrNull { !it.isBefore(today) } ?: candidates.last()
}

/** 距离考试还有几天（当天算 0） */
fun daysUntil(target: LocalDate, today: LocalDate = LocalDate.now()): Long =
    java.time.temporal.ChronoUnit.DAYS.between(today, target)

/**
 * 倒计时卡片。
 *
 * 视觉克制：白卡 + 左侧品牌色竖线的短条数字，不做大色块、不做进度环——
 * 这一页是「便签墙」，倒计时只是顶部一条提示，不该抢走整页注意力。
 */
@Composable
internal fun CetCountdownCard(
    today: LocalDate = LocalDate.now(),
    override: LocalDate? = null,
) {
    val target = nextCetDate(today, override)
    val days = daysUntil(target, today)

    val headline = when {
        days == 0L -> "今天考试"
        days == 1L -> "明天考试"
        days > 0 -> "$days"
        else -> "已结束"
    }
    // 注意别和上面的「天」单位重复：
    // 主行是「20 天」，副行就不能再写「天后考六级」，否则读成「20 天 天后」。
    val sub = when {
        days == 0L -> "${target.monthValue} 月 ${target.dayOfMonth} 日 · 加油"
        days == 1L -> "${target.monthValue} 月 ${target.dayOfMonth} 日 · 稳住"
        days > 0 -> "考六级 · ${target.monthValue} 月 ${target.dayOfMonth} 日"
        else -> ""
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
            .padding(CdsSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧品牌色块图标
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(BrandGreenSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                CdsIcons.Translate,
                contentDescription = null,
                tint = BrandGreen,
                modifier = Modifier.size(21.dp),
            )
        }

        Spacer(Modifier.width(CdsSpace.md))

        Column(Modifier.weight(1f)) {
            Text(
                "距离六级考试",
                fontSize = CdsType.bodySm,
                color = InkMid,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    headline,
                    fontSize = if (days > 1) 30.sp else 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkDark,
                )
                if (days > 0) {
                    Spacer(Modifier.width(CdsSpace.xs))
                    Text(
                        "天",
                        fontSize = CdsType.body,
                        color = InkMid,
                        modifier = Modifier.padding(bottom = CdsSpace.xs),
                    )
                }
            }
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(CdsSpace.hairline))
                Text(sub, fontSize = CdsType.caption, color = InkGray)
            }
        }

        // 右侧：剩余周数，给个粗粒度的参照
        if (days > 1) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${(days + 6) / 7}",
                    fontSize = CdsType.titleLg,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
                Text("周", fontSize = CdsType.caption, color = InkGray)
            }
        }
    }
}
