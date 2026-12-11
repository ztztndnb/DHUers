package com.dhuers.app.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dhuers.app.ui.common.SyncSystemBarIcons
import com.dhuers.app.ui.theme.COURSE_CUSTOM_COLOR_SWATCHES
import com.dhuers.app.ui.theme.CoursePalette
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.SheetColor
import com.dhuers.app.ui.theme.cds.CdsButton
import com.dhuers.app.ui.theme.cds.CdsButtonSize
import com.dhuers.app.ui.theme.cds.CdsButtonVariant
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsLayout
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.coursePaletteFromHex

/**
 * 单门课程改色通用底板：提供 16 色精选色板与实时预览卡，
 * 同时支持一键恢复自动配色，浅色与深色模式均可自适应可读。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseColorPickerSheet(
    courseName: String,
    currentPalette: CoursePalette,
    currentCustomHex: String?,
    onSelectHex: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = IsDark
    val previewPalette = remember(currentCustomHex, currentPalette, dark) {
        currentCustomHex?.let { coursePaletteFromHex(it, dark) } ?: currentPalette
    }
    val displayName = courseName.ifBlank { "未命名课程" }
    val statusText = if (currentCustomHex != null) "自定义颜色" else "自动配色"
    val previewShape = RoundedCornerShape(CdsRadius.courseCell)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        SyncSystemBarIcons()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsLayout.gutter)
                .padding(bottom = CdsSpace.xl),
        ) {
            Text(
                text = "课程颜色",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                text = displayName,
                fontSize = CdsType.bodySm,
                color = InkMid,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(CdsSpace.md))

            // 实时预览卡：直观反馈当前选中颜色在课表卡片中的呈现效果
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(previewShape)
                    .background(previewPalette.container)
                    .border(1.dp, previewPalette.title.copy(alpha = 0.24f), previewShape)
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(previewPalette.dot),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Text(
                    text = displayName,
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = previewPalette.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.pill))
                        .background(previewPalette.title.copy(alpha = 0.14f))
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                ) {
                    Text(
                        text = statusText,
                        fontSize = CdsType.caption,
                        fontWeight = FontWeight.Medium,
                        color = previewPalette.title,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.lg))

            // 4x4 精选色点网格
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            ) {
                COURSE_CUSTOM_COLOR_SWATCHES.chunked(4).forEach { rowHexes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowHexes.forEach { hex ->
                            val swatchColor = remember(hex, dark) {
                                coursePaletteFromHex(hex, dark)!!.dot
                            }
                            val checkTint = if (swatchColor.luminance() > 0.45f) Color(0xFF18181B) else Color.White
                            val selected = currentCustomHex.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.dp, InkDark, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onSelectHex(hex) }
                                    .padding(3.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape)
                                        .background(swatchColor),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = CdsIcons.Check,
                                            contentDescription = "已选中",
                                            tint = checkTint,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.lg))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (currentCustomHex != null) {
                    TextButton(onClick = { onSelectHex(null) }) {
                        Text(
                            text = "恢复自动配色",
                            fontSize = CdsType.body,
                            color = InkMid,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                CdsButton(
                    text = "完成",
                    onClick = onDismiss,
                    size = CdsButtonSize.LG,
                    variant = CdsButtonVariant.Primary,
                )
            }
        }
    }
}
