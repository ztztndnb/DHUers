package com.dhuers.app.ui.homework

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsBrand
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsLayout
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsReduceMotion
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsShadow
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsSurface
import com.dhuers.app.ui.theme.cds.CdsText
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.alpha1
import com.dhuers.app.ui.theme.cds.alpha2
import com.dhuers.app.ui.theme.cds.cdsTouchTarget
import com.dhuers.app.ui.theme.cds.orInstant

/**
 * 作业模块视觉令牌与共用组件（对齐 CDS + EmilMotion，支持明暗双模）。
 */
object HwColor {
    val bg: Color get() = CdsSurface.s0
    val card: Color get() = CdsSurface.s2
    val surfaceSubtle: Color get() = CdsSurface.s1
    val elevated: Color get() = CdsSurface.s3

    val ink: Color get() = CdsText.primary
    val sub: Color get() = CdsText.secondary
    val muted: Color get() = CdsText.muted
    val faint: Color get() = CdsText.disabled

    val hairline: Color get() = CdsBorder.hairline
    val borderStrong: Color get() = CdsBorder.strong
    val fillSubtle: Color get() = alpha1

    val brandInk: Color get() = CdsBrand.ink
    val brandFill: Color get() = CdsBrand.fill
    val brandSoft: Color get() = CdsBrand.soft
    val brandOnSoft: Color get() = CdsBrand.onSoft
    val brandBorder: Color get() = CdsBrand.border

    val danger: Color get() = CdsRole.danger
    val dangerSoft: Color get() = CdsRole.dangerSoft
    val success: Color get() = CdsRole.success
    val successSoft: Color get() = CdsRole.successSoft
    val warning: Color get() = CdsRole.warning
    val warningSoft: Color get() = CdsRole.warningSoft
    val info: Color get() = CdsRole.info
    val infoSoft: Color get() = CdsRole.infoSoft

    val heroGradient: Brush
        get() = Brush.linearGradient(
            colors = if (IsDark) {
                listOf(Color(0xFF1A3A6B), Color(0xFF285AA3))
            } else {
                listOf(Color(0xFF154380), Color(0xFF245FB0))
            },
        )
}

/** 作业页共用顶部栏：CdsSurface.s2 + 0.5dp 发丝底边 + 48dp 返回触控区。 */
@Composable
internal fun HwTopBar(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(HwColor.card)
            .statusBarsPadding(),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = CdsSpace.xs),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .cdsTouchTarget()
                    .clip(CdsRadius.shapeLg)
                    .emilTap(onTap = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CdsIcons.AutoMirroredArrowBack,
                    contentDescription = "返回",
                    tint = HwColor.ink,
                    modifier = Modifier.size(21.dp),
                )
            }

            Text(
                title,
                color = HwColor.ink,
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center),
            )

            Row(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = CdsSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(HwColor.hairline))
    }
}

internal data class HwSegmentItem(
    val label: String,
    val icon: ImageVector,
)

/**
 * 带矢量图标的弹簧滑动胶囊条：滑块使用 [CdsMotion.indicator] 弹簧平滑位移，
 * 选中态统一品牌深蓝填充 + 白色前景，支持无障碍触控高度。
 */
@Composable
internal fun HwSegmentedFilter(
    items: List<HwSegmentItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val trackHeight = 42.dp
    val inset = 3.dp
    val pillShape = RoundedCornerShape(CdsRadius.xl)
    val innerShape = RoundedCornerShape((CdsRadius.xl - 2.dp).coerceAtLeast(6.dp))

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(trackHeight)
            .clip(pillShape)
            .background(alpha2)
            .border(0.5.dp, HwColor.hairline, pillShape),
    ) {
        val count = items.size
        val itemWidth = (maxWidth - inset * 2) / count
        val offset by animateDpAsState(
            targetValue = itemWidth * selectedIndex,
            animationSpec = CdsMotion.indicator<androidx.compose.ui.unit.Dp>().orInstant(),
            label = "hw-seg-offset",
        )

        Box(
            Modifier
                .padding(inset)
                .offset(x = offset)
                .width(itemWidth)
                .height(trackHeight - inset * 2)
                .then(CdsShadow.sm(innerShape))
                .clip(innerShape)
                .background(HwColor.brandFill),
        )

        Row(
            Modifier.fillMaxWidth().height(trackHeight).padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val fg = if (selected) Color.White else HwColor.sub
                Row(
                    Modifier
                        .width(itemWidth)
                        .height(trackHeight)
                        .clip(innerShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = item.label,
                        color = fg,
                        fontSize = CdsType.bodySm,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 轻量状态胶囊：小矢量图标 + 文案。 */
@Composable
internal fun HwIconPill(
    text: String,
    icon: ImageVector,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(CdsRadius.shapePill)
            .background(bg)
            .padding(horizontal = CdsSpace.sm, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = text,
            color = fg,
            fontSize = CdsType.caption,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 内联消息/警告条：统一图标 + 可关闭交互。 */
@Composable
internal fun HwMessageBanner(
    text: String,
    icon: ImageVector,
    fg: Color,
    bg: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val shape = CdsRadius.shapeLg
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(0.5.dp, borderColor, shape)
            .then(
                if (onClick != null) Modifier.emilTap(onTap = onClick) else Modifier,
            )
            .padding(horizontal = CdsSpace.md, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
        )
        Spacer(Modifier.width(CdsSpace.sm))
        Text(
            text = text,
            color = fg,
            fontSize = CdsType.bodySm,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        if (onDismiss != null) {
            Spacer(Modifier.width(CdsSpace.xs))
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CdsRadius.shapePill)
                    .emilTap(onTap = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CdsIcons.Close,
                    contentDescription = "关闭",
                    tint = fg.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/** 105° 斜向扫光骨架占位块（尊重 [CdsReduceMotion]）。 */
@Composable
internal fun HwShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = CdsRadius.shapeLg,
) {
    val transition = rememberInfiniteTransition(label = "hw-shimmer")
    val phase by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
        ),
        label = "hw-shimmer-phase",
    )
    val p = if (CdsReduceMotion.enabled) phase else 0.5f
    val base = alpha1
    val shine = if (IsDark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.85f)
    val brush = Brush.linearGradient(
        colors = listOf(base, shine, base),
        start = Offset(p * 600f - 300f, 0f),
        end = Offset(p * 600f + 60f, 200f),
    )
    Box(
        modifier
            .clip(shape)
            .background(brush),
    )
}
