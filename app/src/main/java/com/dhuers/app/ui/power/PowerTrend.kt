package com.dhuers.app.ui.power

import androidx.compose.foundation.Canvas
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.dhuers.app.ui.theme.cds.CdsRole
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.local.PowerPoint
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** 低电 / 低于阈值时统一用的红，跟详情卡里的「余额偏低」同色 */
private val PowerDanger = com.dhuers.app.ui.theme.cds.CdsRole.danger

private const val WINDOW_DAYS = 30L
private const val DAY_MS = 86_400_000L

/** 本地时区的今天零点（不能用 now % 86400000，那是 UTC 对齐，会偏 8 小时） */
private fun startOfToday(): Long {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun fmtValue(v: Double, decimals: Int): String =
    if (decimals <= 0) v.toLong().toString()
    else String.format(Locale.CHINA, "%.${decimals}f", v)

/** 相邻两点的日均消耗，充那一跳不算进「用量」 */
private fun averageDaily(points: List<PowerPoint>): Double? {
    if (points.size < 2) return null
    val segs = points.zipWithNext().mapNotNull { (a, b) ->
        val days = (b.at - a.at) / DAY_MS.toDouble()
        if (days <= 0.0) null else (a.kwh - b.kwh) / days
    }.filter { it > 0.001 }
    if (segs.isEmpty()) return null
    return segs.takeLast(7).average()
}

private fun rechargeIndices(points: List<PowerPoint>, jump: Double): List<Int> =
    points.indices.filter { i -> i > 0 && points[i].kwh - points[i - 1].kwh > jump }

/**
 * 一张余额趋势卡：大字余额 + 30 天折线 + 「还能用几天」。
 *
 * 照明（度）和空调（元）共用这个组件，只靠 [unit] / [decimals] /
 * [lowThreshold] / [rechargeJump] 区分口径，不各写一套。
 *
 * 图上三种语义：
 *   · 折线跌破 [lowThreshold] 的那一段转红
 *   · 余额往上跳的点描一个空圈，标「充值」——只有充钱会让余额变大
 *   · 长按 250ms 后横向拖动可以逐点扫，浮出「12/2 余额 137.8 度」
 */
@Composable
fun PowerTrendCard(
    label: String,
    unit: String,
    points: List<PowerPoint>,
    decimals: Int,
    lowThreshold: Double,
    rechargeJump: Double,
    daysLeft: Double?,
    modifier: Modifier = Modifier,
    balanceText: String? = null,
    compact: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val recharges = remember(points, rechargeJump) { rechargeIndices(points, rechargeJump) }
    val daily = remember(points) { averageDaily(points) }
    val hasLow = remember(points, lowThreshold) {
        lowThreshold > 0 && points.any { it.kwh < lowThreshold }
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (compact) CdsRadius.xxl else CdsRadius.composer))
            .background(CardWhite).cdsTopHighlight()
            .padding(
                horizontal = if (compact) CdsLayout.cardPadding else CdsLayout.cardPaddingLg,
                vertical = if (compact) CdsSpace.md else CdsLayout.cardPaddingLg,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = CdsType.bodySm, color = InkGray, modifier = Modifier.weight(1f))
            if (trailing != null) trailing()
            else if (balanceText == null) DaysLeftChip(daysLeft)
        }

        if (balanceText != null) {
            Spacer(Modifier.height(if (compact) 7.dp else 10.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    balanceText,
                    style = TextStyle(
                        fontFeatureSettings = "tnum",
                        fontSize = if (compact) 25.sp else 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        letterSpacing = (-0.7).sp,
                    ),
                )
                Text(
                    unit,
                    fontSize = CdsType.bodySm,
                    color = InkGray,
                    modifier = Modifier.padding(start = 4.dp, bottom = if (compact) 3.dp else 5.dp),
                )
                Spacer(Modifier.weight(1f))
                DaysLeftChip(daysLeft)
            }
        }

        Spacer(Modifier.height(if (compact) 10.dp else 14.dp))

        TrendChart(
            points = points,
            unit = unit,
            decimals = decimals,
            lowThreshold = lowThreshold,
            rechargeJump = rechargeJump,
            height = if (compact) 70.dp else 126.dp,
            compact = compact,
        )

        if (points.size >= 2) {
            Spacer(Modifier.height(CdsSpace.sm))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // ★ 改造前这里在「无充值、无低电量」时回退成 "近 30 天"，
                //   和卡片头部同一个 label 上下各出现一次。头部已经写了，
                //   底部只在真有信息时才出字。
                val footerNote = buildString {
                    if (recharges.isNotEmpty()) append("充值 ${recharges.size} 次")
                    if (recharges.isNotEmpty() && hasLow) append(" · ")
                    if (hasLow) append("低于 ${fmtValue(lowThreshold, 0)} $unit")
                }
                if (footerNote.isNotBlank()) {
                    Text(
                        footerNote,
                        fontSize = CdsType.caption,
                        color = if (hasLow) PowerDanger else InkGray,
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                daily?.let {
                    Text(
                        "日均 ${fmtValue(it, if (decimals >= 2) 2 else 1)} $unit",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }
            }
        }
    }
}

@Composable
private fun DaysLeftChip(days: Double?) {
    if (days == null) return
    val tight = days < 3.0
    val text = when {
        days < 1.0 -> "不到 1 天"
        days >= 99.0 -> "99+ 天"
        else -> "还能用 ${days.toLong()} 天"
    }
    Text(
        text,
        fontSize = CdsType.caption,
        color = if (tight) PowerDanger else InkMid,
        modifier = Modifier
            .clip(RoundedCornerShape(CdsRadius.md))
            .background(if (tight) PowerDanger.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = if (tight) 7.dp else 0.dp, vertical = 3.dp),
    )
}

@Composable
private fun TrendChart(
    points: List<PowerPoint>,
    unit: String,
    decimals: Int,
    lowThreshold: Double,
    rechargeJump: Double,
    height: Dp,
    compact: Boolean,
) {
    val ink = InkDark
    val gray = InkGray
    val hair = Hairline
    val danger = PowerDanger
    val bubble = BrandGreen
    val density = LocalDensity.current
    val fmtDay = remember { SimpleDateFormat("M/d", Locale.CHINA) }

    val winEnd = remember(points) { startOfToday() + DAY_MS }
    val winStart = winEnd - WINDOW_DAYS * DAY_MS

    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    // 气泡用原生 Paint 写字，省得为一个浮层再套一层布局测量
    val paintDay = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { 10.sp.toPx() }
            color = Color.White.copy(alpha = 0.80f).toArgb()
        }
    }
    val paintVal = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { 12.sp.toPx() }
            color = Color.White.toArgb()
            isFakeBoldText = true
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(height),
    ) {
        if (points.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("再刷新几天，这里会长出曲线", fontSize = CdsType.caption, color = gray)
            }
        } else {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(points, winStart, winEnd) {
                        if (points.isEmpty()) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun indexAt(px: Float): Int {
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val ratio = (px / w).coerceIn(0f, 1f).toDouble()
                                val target = winStart + ratio * (winEnd - winStart)
                                return points.indices.minByOrNull {
                                    abs(points[it].at - target)
                                } ?: 0
                            }

                            // 250ms 内抬起或滑动 → 判定为滚页面，不接管
                            val cancelled = withTimeoutOrNull(250L) {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val ch = e.changes.firstOrNull { it.id == down.id }
                                        ?: return@withTimeoutOrNull true
                                    if (!ch.pressed) return@withTimeoutOrNull true
                                    if ((ch.position - down.position).getDistance() >
                                        viewConfiguration.touchSlop * 2f
                                    ) return@withTimeoutOrNull true
                                }
                                true
                            }

                            if (cancelled == null) {
                                selected = indexAt(down.position.x)
                                var pressed = true
                                while (pressed) {
                                    val e = awaitPointerEvent()
                                    val ch = e.changes.firstOrNull { it.id == down.id }
                                    if (ch == null) {
                                        pressed = false
                                    } else if (!ch.pressed) {
                                        pressed = false
                                    } else {
                                        selected = indexAt(ch.position.x)
                                        ch.consume()
                                    }
                                }
                                scope.launch {
                                    delay(1500)
                                    selected = null
                                }
                            }
                        }
                    },
            ) {
                val w = size.width
                val h = size.height
                val topPad = 12.dp.toPx()
                val botPad = 6.dp.toPx()
                val drawH = (h - topPad - botPad).coerceAtLeast(1f)

                val maxV = points.maxOf { it.kwh }
                var yMax = max(maxV * 1.18, 1e-3)
                if (lowThreshold > 0) yMax = max(yMax, lowThreshold * 1.9)

                fun xAt(at: Long): Float {
                    val r = (at - winStart).toDouble() / (winEnd - winStart)
                    return (r * w).toFloat().coerceIn(0f, w)
                }

                fun yAt(v: Double): Float =
                    h - botPad - (v / yMax).toFloat() * drawH

                // 基线
                drawLine(
                    hair,
                    Offset(0f, h - botPad),
                    Offset(w, h - botPad),
                    strokeWidth = 1.dp.toPx(),
                )

                // 警戒线：跌破这一条就是「快没了」
                if (lowThreshold > 0) {
                    val y = yAt(lowThreshold)
                    drawLine(
                        danger.copy(alpha = 0.32f),
                        Offset(0f, y),
                        Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(4.dp.toPx(), 5.dp.toPx()),
                        ),
                    )
                }

                // 折线：任一端低于阈值就整段转红
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val lowSeg = lowThreshold > 0 && (a.kwh < lowThreshold || b.kwh < lowThreshold)
                    drawLine(
                        if (lowSeg) danger else ink,
                        Offset(xAt(a.at), yAt(a.kwh)),
                        Offset(xAt(b.at), yAt(b.kwh)),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 点：普通点实心小圆，充值点空圈套实心
                points.forEachIndexed { i, p ->
                    val x = xAt(p.at)
                    val y = yAt(p.kwh)
                    val recharge = i > 0 && p.kwh - points[i - 1].kwh > rechargeJump
                    if (recharge) {
                        drawCircle(
                            bubble,
                            radius = 4.2.dp.toPx(),
                            center = Offset(x, y),
                            style = Stroke(1.4.dp.toPx()),
                        )
                        drawCircle(bubble, radius = 1.6.dp.toPx(), center = Offset(x, y))
                    } else {
                        drawCircle(
                            if (lowThreshold > 0 && p.kwh < lowThreshold) danger else ink,
                            radius = 1.7.dp.toPx(),
                            center = Offset(x, y),
                        )
                    }
                }

                // 选中：竖虚线 + 白圈 + 气泡
                selected?.let { idx ->
                    if (idx in points.indices) {
                        val p = points[idx]
                        val x = xAt(p.at)
                        val y = yAt(p.kwh)
                        drawLine(
                            bubble.copy(alpha = 0.40f),
                            Offset(x, topPad * 0.3f),
                            Offset(x, h - botPad),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(3.dp.toPx(), 4.dp.toPx()),
                            ),
                        )
                        drawCircle(Color.White, radius = 5.2.dp.toPx(), center = Offset(x, y))
                        drawCircle(bubble, radius = 3.2.dp.toPx(), center = Offset(x, y))

                        val isRecharge = idx > 0 &&
                            p.kwh - points[idx - 1].kwh > rechargeJump
                        val dayText = fmtDay.format(Date(p.at)) +
                            if (isRecharge) " 充值" else ""
                        val valText = "余额 ${fmtValue(p.kwh, decimals)} $unit"

                        val tw1 = paintDay.measureText(dayText)
                        val tw2 = paintVal.measureText(valText)
                        val padH = 8.dp.toPx()
                        val padV = 5.dp.toPx()
                        val gap = 2.dp.toPx()
                        val bw = max(tw1, tw2) + padH * 2
                        val bh = paintDay.textSize + paintVal.textSize + gap + padV * 2
                        val left = (x - bw / 2).coerceIn(0f, (w - bw).coerceAtLeast(0f))
                        val aboveTop = y - bh - 10.dp.toPx()
                        val bTop = if (aboveTop > 0f) aboveTop
                        else (y + 12.dp.toPx()).coerceAtMost((h - bh).coerceAtLeast(0f))

                        drawRoundRect(
                            color = bubble.copy(alpha = 0.96f),
                            topLeft = Offset(left, bTop),
                            size = Size(bw, bh),
                            cornerRadius = CornerRadius(7.dp.toPx()),
                        )
                        drawIntoCanvas { c ->
                            val nc = c.nativeCanvas
                            val b1 = bTop + padV - paintDay.fontMetrics.ascent
                            val b2 = b1 + gap + paintVal.textSize
                            nc.drawText(dayText, left + padH, b1, paintDay)
                            nc.drawText(valText, left + padH, b2, paintVal)
                        }
                    }
                }
            }
        }
    }

    if (!compact) {
        Spacer(Modifier.height(CdsSpace.xs))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(fmtDay.format(Date(winStart)), fontSize = CdsType.caption, color = gray)
            Text(fmtDay.format(Date(winEnd - DAY_MS)), fontSize = CdsType.caption, color = gray)
        }
    }
}
