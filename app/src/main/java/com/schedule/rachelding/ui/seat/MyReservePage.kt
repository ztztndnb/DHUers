package com.schedule.rachelding.ui.seat

import androidx.compose.animation.core.LinearEasing
import com.schedule.rachelding.ui.theme.cds.cdsTopHighlight
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsLayout
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.schedule.rachelding.ui.theme.cds.CdsRole
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.xuexitong.SeatRepository
import com.schedule.rachelding.ui.common.emilTap
import com.schedule.rachelding.ui.common.rememberEmilEnter
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.Hairline
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import com.schedule.rachelding.ui.theme.appBackground
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.schedule.rachelding.ui.theme.cds.CdsEmptyState

/**
 * 我的预约（独立页，不再用弹窗）。
 *
 * 数据来自 seatengine/reservelist，按钮按状态给：
 *   0/9 待履约 → 扫码签到 / 取消
 *   1   使用中 → 签退 / 退座
 *   3/5 暂离/被监督 → 扫回座位 / 退座
 * 其它（已完成、已取消、违约）只读。
 */
@Composable
fun MyReservePage(
    list: List<SeatRepository.MyReserve>,
    busy: Boolean,
    message: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onScan: (SeatRepository.MyReserve, Int) -> Unit,
    onAction: (String, SeatRepository.MyReserve) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            // 整页铺满：状态栏、导航栏都自己管，内容不再被系统栏或悬浮底栏顶边
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .emilTap(onTap = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(CdsIcons.ArrowBack, "返回", tint = InkDark, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(CdsSpace.xs))
            Text(
                "我的预约",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            // 刷新转圈：拉数据期间图标一直转，颜色也跟状态走
            val spin = rememberInfiniteTransition(label = "mineRefresh")
            val spinAngle by spin.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(900, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "mineRefreshAngle",
            )
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(CdsRadius.panel))
                    .emilTap(enabled = !busy, onTap = onRefresh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.Refresh,
                    "刷新",
                    tint = if (busy) BrandGreen else InkGray,
                    modifier = Modifier
                        .size(17.dp)
                        .graphicsLayer { rotationZ = if (busy) spinAngle else 0f },
                )
            }
        }

        when {
            busy && list.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = InkMid)
            }
            list.isEmpty() -> Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                CdsEmptyState(
                    title = "还没有预约记录",
                    subtitle = "每天 22:00 之后开放次日预约",
                )
            }
            else -> LazyColumn(
                // 列表吃满剩余高度；底部多留 96dp 给悬浮玻璃底栏，最后一张卡能滑到它上面
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = CdsLayout.gutter),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                itemsIndexed(list, key = { _, r -> r.id }) { index, r ->
                    // emil：逐张入场，相邻错峰 30ms
                    val enter = rememberEmilEnter(index, key = r.id)
                    ReserveCard(
                        r = r,
                        busy = busy,
                        onScan = { onScan(r, it) },
                        onAction = { onAction(it, r) },
                        modifier = Modifier.graphicsLayer {
                            alpha = enter
                            val s = 0.96f + 0.04f * enter
                            scaleX = s
                            scaleY = s
                        },
                    )
                }
                if (message != null) {
                    item { Text(message, fontSize = CdsType.bodySm, color = InkMid) }
                }
            }
        }
    }
}

@Composable
private fun ReserveCard(
    r: SeatRepository.MyReserve,
    busy: Boolean,
    onScan: (Int) -> Unit,
    onAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fmt = DateTimeFormatter.ofPattern("M/d HH:mm")
    fun t(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.of("Asia/Shanghai")).format(fmt)

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, Hairline, RoundedCornerShape(CdsRadius.xxl))
            .padding(CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${r.seatNum} 号座位",
                    fontSize = CdsType.titleLg,
                    fontWeight = FontWeight.SemiBold,
                    color = InkDark,
                )
                Spacer(Modifier.height(CdsSpace.xs))
                Text(r.room, fontSize = CdsType.bodySm, color = InkMid)
                Spacer(Modifier.height(CdsSpace.hairline))
                Text("${t(r.startMs)} - ${t(r.endMs)}", fontSize = CdsType.bodySm, color = InkGray)
            }
            // 状态 8 官方 getStatusName 里没定义，实测就是违约（4 也是违约），
            // 两种一律标红：字红 + 浅红底，扫一眼就能挑出来
            val violation = r.status == 4 || r.status == 8
            val live = r.status == 0 || r.status == 9 || r.status == 1 || r.status == 3
            Box(
                Modifier
                    .clip(RoundedCornerShape(CdsRadius.lg))
                    .background(
                        when {
                            violation -> com.schedule.rachelding.ui.theme.cds.CdsRole.dangerSoft
                            live -> BrandGreen.copy(alpha = 0.10f)
                            else -> Color.Transparent
                        }
                    )
                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
            ) {
                Text(
                    r.statusText,
                    fontSize = CdsType.caption,
                    fontWeight = if (violation) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        violation -> com.schedule.rachelding.ui.theme.cds.CdsRole.danger
                        live -> BrandGreen
                        else -> InkGray
                    },
                )
            }
        }

        val actions: List<Pair<String, () -> Unit>> = when (r.status) {
            0, 9 -> listOf(
                "扫码签到" to { onScan(1) },
                "取消" to { onAction("cancel") },
            )
            1 -> listOf(
                "暂离" to { onAction("leave") },
                "签退" to { onAction("signlongback") },
                "退座" to { onAction("signlongout") },
            )
            3, 5 -> listOf(
                "扫回座位" to { onScan(2) },
                "退座" to { onAction("signlongout") },
            )
            else -> emptyList()
        }
        if (actions.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.md))
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                actions.forEach { (label, act) ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(CdsRadius.panel))
                            .background(BrandGreen.copy(alpha = if (busy) 0.4f else 1f))
                            .emilTap(enabled = !busy, onTap = act)
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                    ) {
                        Text(
                            label,
                            fontSize = CdsType.bodySm,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}
