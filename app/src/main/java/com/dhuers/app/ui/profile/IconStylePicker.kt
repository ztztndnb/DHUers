package com.dhuers.app.ui.profile

import androidx.compose.animation.core.animateDpAsState
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.dhuers.app.R
import com.dhuers.app.data.local.AppIconStyle
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsRadius

/**
 * 桌面图标选择器：两张预览并排，点哪张用哪张。
 *
 * ── 关键：预览必须走 Drawable 渲染，不能用 painterResource ────
 * `painterResource()` 只认 VectorDrawable 与位图，
 * 遇到 <adaptive-icon> 会直接抛
 *   IllegalArgumentException: Only VectorDrawables and rasterized asset types are supported
 * —— 这就是之前点图标闪退回桌面的原因。
 *
 * 改用 `Context.getDrawable()` + `toBitmap()`。
 * 注意：@mipmap/ic_launcher 是 adaptive-icon，getDrawable 能拿到但
 * toBitmap 时会被系统按最小尺寸裁剪，所以这里改用**预先渲染好的
 * drawable-nodpi 位图**（由真实 adaptive icon 的 foreground/background 合成），
 * 保证预览与桌面所见一致。
 */
@Composable
fun IconStylePicker(
    current: AppIconStyle,
    onPick: (AppIconStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    // 各自渲染成位图并记忆，避免每帧重算
    val defaultIcon: ImageBitmap? = remember {
        runCatching {
            context.getDrawable(R.drawable.icon_preview_default)?.toBitmap(192, 192)?.asImageBitmap()
        }.getOrNull()
    }
    val starIcon: ImageBitmap? = remember {
        runCatching {
            context.getDrawable(R.drawable.icon_preview_star)?.toBitmap(192, 192)?.asImageBitmap()
        }.getOrNull()
    }

    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.md),
    ) {
        AppIconStyle.entries.forEach { style ->
            val selected = style == current
            val scale by animateFloatAsState(
                targetValue = if (selected) 1f else 0.95f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 320f),
                label = "icon-scale-${style.name}",
            )
            val borderWidth by animateDpAsState(
                targetValue = if (selected) 2.dp else 1.dp,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 320f),
                label = "icon-border-${style.name}",
            )
            val bmp = if (style == AppIconStyle.DEFAULT) defaultIcon else starIcon

            Column(
                Modifier
                    .weight(1f)
                    .scale(scale)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    // ★ 深色模式修正：原来写死浅色 #F4F4F1，
                    //   深色下变成白底 + 浅灰文字，读不出来。
                    //   改用 CDS Surface 1（明 #fbfbfc / 暗 #151515），随主题走。
                    .background(com.dhuers.app.ui.theme.cds.CdsSurface.s1)
                    .border(
                        borderWidth,
                        if (selected) BrandGreen else CdsBorder.hairline,
                        RoundedCornerShape(CdsRadius.xl),
                    )
                    .clickable(interactionSource = null, indication = null) { onPick(style) }
                    .padding(vertical = CdsSpace.sm, horizontal = CdsSpace.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = style.label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(CdsRadius.lg)),
                        )
                    } else {
                        // 兜底：渲染失败时至少有个方块，不崩
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(CdsRadius.panel))
                                .background(InkGray.copy(alpha = 0.2f)),
                        )
                    }
                    if (selected) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(15.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(BrandGreen),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                CdsIcons.Check,
                                contentDescription = "已选",
                                tint = Color.White,
                                modifier = Modifier.size(10.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(CdsSpace.xs))
                Text(
                    style.label,
                    fontSize = CdsType.bodySm,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = InkDark,
                )
            }
        }
    }
}
