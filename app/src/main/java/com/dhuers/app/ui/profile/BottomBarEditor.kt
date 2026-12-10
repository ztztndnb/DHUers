package com.dhuers.app.ui.profile

import androidx.compose.animation.core.animateFloatAsState
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.dhuers.app.data.local.BottomBarConfig
import com.dhuers.app.data.local.TabId
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsShadow

/**
 * 底栏编辑器。
 *
 * ── 交互 ──────────────────────────────────────────────────────────
 * 候选区：被隐藏的入口。长按拾起后可拖到底栏任意位置恢复。
 * 预览区：与真实底栏同款。长按拖动排序，拖出底栏即隐藏。
 *
 * ── 三个曾经出错的地方（2026-11-28 修）──────────────────────────
 * ① 预览区原来用 `clip(RoundedCornerShape)` 包住 Layout，
 *    导致被拖到栏外的图标被**裁剪掉**，看起来「消失在下面」。
 *    现在改为外层不裁切，背景用 drawBehind 画圆角矩形，
 *    内容可以超出边界绘制。
 *
 * ② 候选区原来只对拖动项做 scale，dragX/dragY 累加了却没有作用到视觉，
 *    所以「有震动但没被拿起来」。现在用 offset 跟手位移。
 *
 * ③ 候选区恢复时固定 `visible + id`，永远追加到末尾。
 *    现在按落点 x 计算插入下标。
 */
@Composable
fun BottomBarEditor(
    config: BottomBarConfig,
    onChange: (BottomBarConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    var draggingId by remember { mutableStateOf<String?>(null) }
    var draggingFromBar by remember { mutableStateOf(false) }
    var dragX by remember { mutableStateOf(0f) }
    var dragY by remember { mutableStateOf(0f) }

    /** 被拖项拾起时的中心点（相对所在区域），用于落点换算 */
    var originCenterX by remember { mutableStateOf(0f) }

    var barWidthPx by remember { mutableStateOf(0f) }
    var barHeightPx by remember { mutableStateOf(0f) }
    var slotW by remember { mutableStateOf(0f) }

    val view = LocalView.current
    fun haptic() {
        view.performHapticFeedback(
            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
        )
    }

    val visible = config.visible
    val hidden = config.hidden

    Column(modifier) {
        // ── 候选区 ──────────────────────────────────────────────────
        SectionLabel("候选区 · 长按拖回底栏")
        // ★ 与预览区同理：候选区也不能 clip，
        //   否则被拖出去的胶囊会被裁掉，看起来「拖出去就消失了」。
        Box(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val radius = 12.dp.toPx()
                    val fill = if (draggingId != null && draggingFromBar) {
                        BrandGreen.copy(alpha = 0.06f)
                    } else {
                        if (com.dhuers.app.ui.theme.IsDark) com.dhuers.app.ui.theme.FillFaint
                        else com.dhuers.app.ui.theme.FillFaint
                    }
                    drawRoundRect(
                        color = fill,
                        size = Size(size.width, size.height),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                    drawRoundRect(
                        color = if (draggingId != null && draggingFromBar) {
                            BrandGreen.copy(alpha = 0.5f)
                        } else {
                            CdsBorder.hairline
                        },
                        size = Size(size.width, size.height),
                        cornerRadius = CornerRadius(radius, radius),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.5.dp.toPx()),
                    )
                }
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.md),
        ) {
            if (hidden.isEmpty()) {
                Text(
                    "所有入口都在底栏上",
                    fontSize = CdsType.bodySm,
                    color = InkGray,
                    modifier = Modifier.padding(vertical = CdsSpace.sm),
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                    hidden.forEachIndexed { index, id ->
                        val isDragging = draggingId == id
                        val scale by animateFloatAsState(
                            targetValue = if (isDragging) 1.12f else 1f,
                            animationSpec = CdsMotion.dragRelease(),
                            label = "cand-scale-$id",
                        )
                        CandidateChip(
                            id = id,
                            dragging = isDragging,
                            modifier = Modifier
                                .zIndex(if (isDragging) 1f else 0f)
                                // ★ 跟手位移：之前只改了 scale，dragX/dragY 没有落地，
                                //   所以「有震动但看不到被拿起来」。
                                .offset {
                                    if (isDragging) IntOffset(dragX.toInt(), dragY.toInt())
                                    else IntOffset.Zero
                                }
                                .scale(scale)
                                .pointerInput(id, hidden, visible) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { pos ->
                                            draggingId = id
                                            draggingFromBar = false
                                            dragX = 0f; dragY = 0f
                                            originCenterX = pos.x
                                            haptic()
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragX += amount.x
                                            dragY += amount.y
                                        },
                                        onDragEnd = {
                                            // 拖到底栏区域 → 按落点插入，不再固定追加末尾
                                            if (dragY > 0) {
                                                val slot = if (slotW > 0f) slotW else 1f
                                                val landingX = originCenterX + dragX
                                                val raw = (landingX / slot).toInt()
                                                val at = raw.coerceIn(0, visible.size)
                                                val newVisible = visible.toMutableList()
                                                    .apply { add(at, id) }
                                                onChange(
                                                    config.copy(
                                                        visible = newVisible,
                                                        hidden = hidden - id,
                                                    )
                                                )
                                            }
                                            draggingId = null; dragX = 0f; dragY = 0f
                                        },
                                        onDragCancel = {
                                            draggingId = null; dragX = 0f; dragY = 0f
                                        },
                                    )
                                },
                            onClick = {
                                // 点击兜底：插到第一个空位之后的末尾
                                onChange(
                                    config.copy(
                                        visible = visible + id,
                                        hidden = hidden - id,
                                    )
                                )
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // ── 预览区 ──────────────────────────────────────────────────
        SectionLabel("底栏预览 · 长按拖动排序 · 拖出即隐藏")
        // ★ 关键：外层**不加 clip**，否则被拖出边界的图标会被裁剪，
        //   看起来「消失在被下面」。背景改由 drawBehind 画圆角矩形。
        Layout(
            content = {
                visible.forEachIndexed { index, id ->
                    val isDragging = draggingId == id
                    val scale by animateFloatAsState(
                        targetValue = if (isDragging) 1.12f else 1f,
                        animationSpec = CdsMotion.dragRelease(),
                        label = "tab-scale-$id",
                    )
                    PreviewTab(
                        id = id,
                        selected = index == 0 && draggingId == null,
                        modifier = Modifier
                            .zIndex(if (isDragging) 5f else 0f)
                            .scale(scale)
                            .pointerInput(id, visible) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { pos ->
                                        draggingId = id
                                        draggingFromBar = true
                                        dragX = 0f; dragY = 0f
                                        originCenterX = pos.x
                                        haptic()
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragX += amount.x
                                        dragY += amount.y
                                    },
                                    onDragEnd = {
                                        val step = slotW
                                        val centerX = (visible.indexOf(id) * step) + step / 2 + dragX
                                        val outVertical = dragY < -barHeightPx * 0.55f
                                        val outHorizontal = centerX < 0 || centerX > barWidthPx
                                        if ((outVertical || outHorizontal) &&
                                            visible.size > BottomBarConfig.MIN_VISIBLE
                                        ) {
                                            onChange(
                                                config.copy(
                                                    visible = visible - id,
                                                    hidden = hidden + id,
                                                )
                                            )
                                        } else {
                                            val raw = (centerX / step).toInt()
                                            val target = raw.coerceIn(0, visible.lastIndex)
                                            if (target != index) {
                                                val list = visible.toMutableList()
                                                list.removeAt(index)
                                                list.add(target, id)
                                                onChange(config.copy(visible = list))
                                            }
                                        }
                                        draggingId = null; dragX = 0f; dragY = 0f
                                    },
                                    onDragCancel = {
                                        draggingId = null; dragX = 0f; dragY = 0f
                                    },
                                )
                            },
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                // 背景与边框用 drawBehind 画，避免 clip 裁掉拖出边界的内容
                .drawBehind {
                    val radius = 20.dp.toPx()
                    drawRoundRect(
                        color = if (com.dhuers.app.ui.theme.IsDark) {
                            com.dhuers.app.ui.theme.CardWhite
                        } else {
                            com.dhuers.app.ui.theme.CardWhite
                        },
                        size = Size(size.width, size.height),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                    drawRoundRect(
                        color = if (draggingId != null && !draggingFromBar) {
                            BrandGreen.copy(alpha = 0.5f)
                        } else {
                            CdsBorder.hairline
                        },
                        size = Size(size.width, size.height),
                        cornerRadius = CornerRadius(radius, radius),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.5.dp.toPx()),
                    )
                }
                .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.xs),
        ) { measurables, constraints ->
            barWidthPx = constraints.maxWidth.toFloat()
            barHeightPx = constraints.maxHeight.toFloat()
            val n = measurables.size.coerceAtLeast(1)
            slotW = constraints.maxWidth.toFloat() / n
            val placeables = measurables.map { m ->
                m.measure(
                    androidx.compose.ui.unit.Constraints.fixed(
                        slotW.toInt(), constraints.maxHeight,
                    )
                )
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEachIndexed { i, pl ->
                    val id = visible.getOrNull(i)
                    val isDragging = id != null && draggingId == id
                    val x = if (isDragging) (i * slotW + dragX).toInt() else (i * slotW).toInt()
                    val y = if (isDragging) dragY.toInt() else 0
                    pl.placeRelative(x, y)
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            when {
                draggingId == null -> "长按图标拾起后可自由拖动"
                draggingFromBar -> "拖出底栏即隐藏，松手放在原位"
                else -> "拖到下方底栏即可恢复显示"
            },
            fontSize = CdsType.caption,
            color = if (draggingId != null) BrandGreen else InkGray,
        )

        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "底栏至少要保留 ${BottomBarConfig.MIN_VISIBLE} 个入口",
            fontSize = CdsType.caption,
            color = InkGray,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        fontSize = CdsType.bodySm,
        fontWeight = FontWeight.Medium,
        color = InkMid,
        modifier = Modifier.padding(bottom = CdsSpace.sm),
    )
}

/** 候选区胶囊：可点可拖；拖动时抬起阴影，让人看出「被拿起来了」 */
@Composable
private fun CandidateChip(
    id: String,
    dragging: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(CdsRadius.xl)
    Row(
        modifier
            .then(
                // 拖动时加阴影，视觉上「浮起来」
                if (dragging) CdsShadow.md(shape) else Modifier
            )
            .clip(shape)
            .background(if (dragging) BrandGreen.copy(alpha = 0.10f) else CardWhite)
            .border(
                if (dragging) 1.dp else 0.5.dp,
                if (dragging) BrandGreen.copy(alpha = 0.5f) else CdsBorder.hairline,
                shape,
            )
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            tabIcon(id),
            contentDescription = TabId.label(id),
            tint = if (dragging) BrandGreen else InkGray,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(CdsSpace.xs))
        Text(
            TabId.label(id),
            fontSize = CdsType.bodySm,
            color = if (dragging) BrandGreen else InkMid,
            fontWeight = if (dragging) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun PreviewTab(
    id: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) BrandGreen else InkMid
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            tabIcon(id),
            contentDescription = TabId.label(id),
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(CdsSpace.xs))
        Text(
            TabId.label(id),
            fontSize = CdsType.bodySm,
            color = tint,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

private fun tabIcon(id: String): ImageVector = when (id) {
    TabId.COURSE -> CdsIcons.CalendarMonth
    TabId.SCHEDULE -> CdsIcons.Schedule
    TabId.UJING -> com.dhuers.app.ui.ujing.UJingIcon
    TabId.STUDY -> CdsIcons.School
    else -> CdsIcons.Person
}
