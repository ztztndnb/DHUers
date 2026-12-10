package com.dhuers.app.ui.profile

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.dhuers.app.data.local.BottomBarConfig
import com.dhuers.app.data.local.TabId
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsRole
import com.dhuers.app.ui.theme.cds.CdsShadow
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsType
import kotlin.math.roundToInt

/**
 * 底栏编辑器（即时反馈拖拽版）。
 *
 * 手势统一挂在顶层 Box 上，这样在「候选区」与「底栏」之间跨区实时重排时，
 * 节点增删不会打断当前拖拽手势；手指一滑过 touchSlop 即刻起拖，
 * 两个区域的排列与落点槽位均实时动画反馈并同步生效。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BottomBarEditor(
    config: BottomBarConfig,
    onChange: (BottomBarConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestConfig by rememberUpdatedState(config)
    val latestOnChange by rememberUpdatedState(onChange)
    val density = LocalDensity.current
    val view = LocalView.current

    fun haptic() {
        view.performHapticFeedback(
            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
        )
    }

    // 顶层坐标原点与两区域、各条目在顶层 Box 坐标系内的矩形
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var candBoxRect by remember { mutableStateOf(Rect.Zero) }
    var barBoxRect by remember { mutableStateOf(Rect.Zero) }
    var barInnerW by remember { mutableFloatStateOf(0f) }
    val candItemRects = remember { mutableStateMapOf<String, Rect>() }
    val barItemRects = remember { mutableStateMapOf<String, Rect>() }

    // 当前拖拽状态
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragFingerPos by remember { mutableStateOf(Offset.Zero) }
    var grabOffset by remember { mutableStateOf(Offset.Zero) }
    var hitMinLimit by remember { mutableStateOf(false) }
    var overlaySize by remember { mutableStateOf(IntSize.Zero) }

    val zoneHysteresisPx = with(density) { 6.dp.toPx() }
    val candReorderHysteresisPx = with(density) { 8.dp.toPx() }

    val visible = config.visible
    val hidden = config.hidden
    val draggingInBar = draggingId != null && draggingId in visible
    val draggingInCand = draggingId != null && draggingId in hidden

    fun applyLiveDrop(id: String, center: Offset) {
        val cur = latestConfig
        val vis = cur.visible
        val hid = cur.hidden
        val currentlyInBar = id in vis
        val hasCandArea = candBoxRect.height > 0f && barBoxRect.height > 0f
        val splitY = (candBoxRect.bottom + barBoxRect.top) / 2f
        val targetInCand = hasCandArea && if (currentlyInBar) {
            center.y < splitY - zoneHysteresisPx
        } else {
            center.y < splitY + zoneHysteresisPx
        }

        if (targetInCand) {
            if (currentlyInBar) {
                if (vis.size <= BottomBarConfig.MIN_VISIBLE) {
                    if (!hitMinLimit) haptic()
                    hitMinLimit = true
                    return
                }
                hitMinLimit = false
                // 按落点 X 插入候选区对应位置
                val insertAt = hid.count { other ->
                    val r = candItemRects[other]
                    r != null && center.x > r.center.x
                }.coerceIn(0, hid.size)
                val nextHid = hid.toMutableList().apply { add(insertAt, id) }
                latestOnChange(cur.copy(visible = vis - id, hidden = nextHid))
                haptic()
            } else {
                hitMinLimit = false
                // 候选区内即时左右重排
                val curIdx = hid.indexOf(id)
                if (curIdx >= 0 && hid.size > 1) {
                    var targetIdx = curIdx
                    if (curIdx > 0) {
                        val prevRect = candItemRects[hid[curIdx - 1]]
                        if (prevRect != null && center.x < prevRect.center.x - candReorderHysteresisPx) {
                            targetIdx = curIdx - 1
                        }
                    }
                    if (targetIdx == curIdx && curIdx < hid.lastIndex) {
                        val nextRect = candItemRects[hid[curIdx + 1]]
                        if (nextRect != null && center.x > nextRect.center.x + candReorderHysteresisPx) {
                            targetIdx = curIdx + 1
                        }
                    }
                    if (targetIdx != curIdx) {
                        val nextHid = hid.toMutableList().apply {
                            removeAt(curIdx)
                            add(targetIdx, id)
                        }
                        latestOnChange(cur.copy(hidden = nextHid))
                        haptic()
                    }
                }
            }
        } else {
            hitMinLimit = false
            val barW = barBoxRect.width.coerceAtLeast(1f)
            val relX = (center.x - barBoxRect.left).coerceIn(0f, barW)
            if (currentlyInBar) {
                val curIdx = vis.indexOf(id)
                if (curIdx >= 0 && vis.size > 1) {
                    val slot = barW / vis.size
                    val rawIdx = (relX / slot).toInt().coerceIn(0, vis.lastIndex)
                    val crossed = when {
                        rawIdx > curIdx -> relX >= (curIdx + 1) * slot + slot * 0.12f
                        rawIdx < curIdx -> relX <= curIdx * slot - slot * 0.12f
                        else -> false
                    }
                    if (crossed && rawIdx != curIdx) {
                        val nextVis = vis.toMutableList().apply {
                            removeAt(curIdx)
                            add(rawIdx, id)
                        }
                        latestOnChange(cur.copy(visible = nextVis))
                        haptic()
                    }
                }
            } else {
                val nextCount = vis.size + 1
                val slot = barW / nextCount
                val insertAt = (relX / slot).toInt().coerceIn(0, vis.size)
                val nextVis = vis.toMutableList().apply { add(insertAt, id) }
                latestOnChange(cur.copy(visible = nextVis, hidden = hid - id))
                haptic()
            }
        }
    }

    Box(
        modifier
            .onGloballyPositioned { rootOrigin = it.positionInRoot() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cur = latestConfig
                    var hitId: String? = null
                    var hitFromBar = false
                    var hitRect = Rect.Zero

                    for (id in cur.visible) {
                        val r = barItemRects[id] ?: continue
                        if (r.contains(down.position)) {
                            hitId = id
                            hitFromBar = true
                            hitRect = r
                            break
                        }
                    }
                    if (hitId == null) {
                        for (id in cur.hidden) {
                            val r = candItemRects[id] ?: continue
                            if (r.contains(down.position)) {
                                hitId = id
                                hitFromBar = false
                                hitRect = r
                                break
                            }
                        }
                    }
                    val targetId = hitId ?: return@awaitEachGesture

                    val pastSlop = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    }
                    if (pastSlop == null) {
                        // 轻点候选区胶囊：快捷移回底栏末尾
                        if (!hitFromBar) {
                            val nowCfg = latestConfig
                            if (targetId in nowCfg.hidden) {
                                latestOnChange(
                                    nowCfg.copy(
                                        visible = nowCfg.visible + targetId,
                                        hidden = nowCfg.hidden - targetId,
                                    )
                                )
                                haptic()
                            }
                        }
                        return@awaitEachGesture
                    }

                    draggingId = targetId
                    grabOffset = hitRect.center - down.position
                    dragFingerPos = pastSlop.position
                    hitMinLimit = false
                    haptic()
                    applyLiveDrop(targetId, pastSlop.position + grabOffset)

                    drag(down.id) { change ->
                        change.consume()
                        dragFingerPos = change.position
                        applyLiveDrop(targetId, change.position + grabOffset)
                    }

                    draggingId = null
                    hitMinLimit = false
                }
            },
    ) {
        Column(Modifier.fillMaxWidth()) {
            // ── 顶部底栏下限提示（触碰下限时高亮提醒） ──────────────────
            Text(
                "底栏至少要保留 ${BottomBarConfig.MIN_VISIBLE} 个入口",
                fontSize = CdsType.bodySm,
                color = if (hitMinLimit) CdsRole.danger else InkGray,
                modifier = Modifier.padding(bottom = CdsSpace.lg),
            )

            // ── 候选区 ──────────────────────────────────────────────────
            SectionLabel("候选区")
            Box(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .onGloballyPositioned {
                        candBoxRect = it.boundsInRoot().translate(-rootOrigin)
                    }
                    .drawBehind {
                        val radius = 12.dp.toPx()
                        val highlight = draggingInCand || (draggingInBar && hitMinLimit.not() &&
                            candBoxRect.height > 0f &&
                            (dragFingerPos + grabOffset).y < (candBoxRect.bottom + barBoxRect.top) / 2f)
                        val fill = if (highlight) {
                            BrandGreen.copy(alpha = 0.06f)
                        } else {
                            com.dhuers.app.ui.theme.FillFaint
                        }
                        drawRoundRect(
                            color = fill,
                            size = Size(size.width, size.height),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        drawRoundRect(
                            color = if (highlight) BrandGreen.copy(alpha = 0.5f) else CdsBorder.hairline,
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
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                        verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                    ) {
                        hidden.forEach { id ->
                            key(id) {
                                val isDragging = draggingId == id
                                CandidateChip(
                                    id = id,
                                    placeholder = isDragging,
                                    dragging = false,
                                    modifier = Modifier.onGloballyPositioned {
                                        candItemRects[id] = it.boundsInRoot().translate(-rootOrigin)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // ── 底栏 ────────────────────────────────────────────────────
            SectionLabel("底栏")
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .onGloballyPositioned {
                        barBoxRect = it.boundsInRoot().translate(-rootOrigin)
                    }
                    .drawBehind {
                        val radius = 20.dp.toPx()
                        drawRoundRect(
                            color = CardWhite,
                            size = Size(size.width, size.height),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        drawRoundRect(
                            color = if (draggingInBar) BrandGreen.copy(alpha = 0.5f) else CdsBorder.hairline,
                            size = Size(size.width, size.height),
                            cornerRadius = CornerRadius(radius, radius),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.5.dp.toPx()),
                        )
                    }
                    .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.xs),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .onSizeChanged { barInnerW = it.width.toFloat() },
                ) {
                    if (barInnerW > 0f && visible.isNotEmpty()) {
                        val slotW = barInnerW / visible.size
                        visible.forEachIndexed { index, id ->
                            key(id) {
                                val isDragging = draggingId == id
                                val animX by animateFloatAsState(
                                    targetValue = index * slotW,
                                    animationSpec = CdsMotion.dragRelease(),
                                    label = "bar-x-$id",
                                )
                                val animW by animateFloatAsState(
                                    targetValue = slotW,
                                    animationSpec = CdsMotion.dragRelease(),
                                    label = "bar-w-$id",
                                )
                                Box(
                                    Modifier
                                        .offset { IntOffset(animX.roundToInt(), 0) }
                                        .width(with(density) { animW.toDp() })
                                        .fillMaxHeight()
                                        .onGloballyPositioned {
                                            barItemRects[id] = it.boundsInRoot().translate(-rootOrigin)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isDragging) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight()
                                                .padding(horizontal = 3.dp, vertical = 4.dp)
                                                .clip(RoundedCornerShape(CdsRadius.xl))
                                                .background(BrandGreen.copy(alpha = 0.08f))
                                                .border(
                                                    1.dp,
                                                    BrandGreen.copy(alpha = 0.35f),
                                                    RoundedCornerShape(CdsRadius.xl),
                                                ),
                                        )
                                    } else {
                                        PreviewTab(
                                            id = id,
                                            selected = index == 0 && draggingId == null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── 悬浮跟手拖拽层 ──────────────────────────────────────────────
        draggingId?.let { id ->
            val dragCenter = dragFingerPos + grabOffset
            val scale by animateFloatAsState(
                targetValue = 1.08f,
                animationSpec = CdsMotion.dragRelease(),
                label = "drag-overlay-scale",
            )
            Box(
                Modifier
                    .zIndex(10f)
                    .onSizeChanged { overlaySize = it }
                    .offset {
                        IntOffset(
                            (dragCenter.x - overlaySize.width / 2f).roundToInt(),
                            (dragCenter.y - overlaySize.height / 2f).roundToInt(),
                        )
                    }
                    .scale(scale),
            ) {
                if (id in visible) {
                    val shape = RoundedCornerShape(CdsRadius.xl)
                    Box(
                        Modifier
                            .then(CdsShadow.md(shape))
                            .clip(shape)
                            .background(CardWhite)
                            .border(1.dp, BrandGreen.copy(alpha = 0.55f), shape)
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        PreviewTab(id = id, selected = true)
                    }
                } else {
                    CandidateChip(id = id, placeholder = false, dragging = true)
                }
            }
        }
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

/** 候选区胶囊；placeholder 为拖动时留在原位的淡色落点槽 */
@Composable
private fun CandidateChip(
    id: String,
    placeholder: Boolean,
    dragging: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(CdsRadius.xl)
    Row(
        modifier
            .then(if (dragging) CdsShadow.md(shape) else Modifier)
            .clip(shape)
            .background(
                when {
                    placeholder -> BrandGreen.copy(alpha = 0.08f)
                    dragging -> CardWhite
                    else -> CardWhite
                }
            )
            .border(
                if (dragging || placeholder) 1.dp else 0.5.dp,
                when {
                    dragging -> BrandGreen.copy(alpha = 0.55f)
                    placeholder -> BrandGreen.copy(alpha = 0.35f)
                    else -> CdsBorder.hairline
                },
                shape,
            )
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            tabIcon(id),
            contentDescription = TabId.label(id),
            tint = if (dragging) BrandGreen else InkGray,
            modifier = Modifier
                .size(18.dp)
                .alpha(if (placeholder) 0.25f else 1f),
        )
        Spacer(Modifier.width(CdsSpace.xs))
        Text(
            TabId.label(id),
            fontSize = CdsType.bodySm,
            color = if (dragging) BrandGreen else InkMid,
            fontWeight = if (dragging) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.alpha(if (placeholder) 0.25f else 1f),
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
