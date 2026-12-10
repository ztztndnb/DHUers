package com.dhuers.app.ui

import androidx.compose.animation.core.Animatable
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsReduceMotion
import com.dhuers.app.ui.glass.GlassElevation
import com.dhuers.app.ui.glass.liquidGlassSurface
import com.dhuers.app.ui.theme.BarCenterVeil
import com.dhuers.app.ui.theme.BarScrim
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.GlassEdge
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

/**
 * 底栏中央上滑面板。
 *
 * ── 视觉：完全照抄底栏的液态玻璃 ──────────────────────────────────
 * 底栏那层的真实做法（MainScaffold.GlassBottomBar）：
 *
 *      Modifier
 *          .layerBackdrop(barBackdrop)              // ① 先挂一个 layer backdrop
 *          .liquidGlassSurface(
 *              backdrop = backdrop,                 // ② 用外层 backdrop 做折射源
 *              elevation = GlassElevation.Chrome,   // ③ Chrome 档，不是 Elevated
 *              lensDp = 26.dp,
 *              chromatic = true,
 *              onSurface = {                        // ④ 三层动态遮罩
 *                  drawRect(BarScrim)
 *                  drawRect(Brush.horizontalGradient(...BarCenterVeil...))
 *                  drawRect(Brush.verticalGradient(...))   // 顶缘高光条
 *              },
 *          )
 *
 * 第一次做的时候只传了 elevation=Elevated + corner，没挂 layerBackdrop，
 * 也没画 onSurface 遮罩 —— 结果看起来是「半透明白块」，不是玻璃。
 * 现在按上面四步原样实现，面板和底栏是同一材质。
 *
 * ── 交互：上滑手势 ────────────────────────────────────────────────
 * 不是点一下就弹。用 draggable 记录上滑位移，
 * 松手时超过阈值才展开，同时面板跟着手指上移（跟手效果）。
 */
@Composable
fun BottomSheetPanel(
    visible: Boolean,
    backdrop: Backdrop,
    /** 拖动阶段的跟手进度 0..1：面板在松手前就跟着手指上浮 */
    pullFraction: Float = 0f,
    onDismiss: () -> Unit,
    items: List<SheetItem>,
    /**
     * 编辑态：长按任意工具进入。
     *
     * 编辑时展示 [candidates]（全部可用工具），点一下就在「显示/隐藏」之间切换，
     * 顺序保持候选表的固定顺序 —— 不做拖拽排序，
     * 因为工具只有八个、且用户真正在意的只是「留哪几个」。
     */
    editing: Boolean = false,
    onEnterEditing: () -> Unit = {},
    candidates: List<SheetItem> = emptyList(),
    selectedIds: Set<String> = emptySet(),
    onToggleTool: (String) -> Unit = {},
    onDoneEditing: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()

    // 震动统一入口（与 MainScaffold 同一套：View.performHapticFeedback）
    // 荣耀/华为 ROM 上 Compose 的 HapticFeedbackType 会被静默忽略，
    // 所以不用 Compose 那套。
    val hapticView = androidx.compose.ui.platform.LocalView.current
    val hapticOf: (Int) -> Unit = { kind ->
        runCatching {
            hapticView.performHapticFeedback(
                kind,
                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
            )
        }
        Unit
    }

    // 展开进度 0..1，同时驱动位移与透明度
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible) {
        progress.animateTo(
            targetValue = if (visible) 1f else 0f,
            animationSpec = spring(
                dampingRatio = if (visible) 0.78f else 0.92f,
                stiffness = if (visible) Spring.StiffnessMediumLow else Spring.StiffnessMedium,
            ),
        )
        // ③ 展开落位完成：轻一记段刻度，宣告「到位了」
        if (visible) {
            hapticOf(android.view.HapticFeedbackConstants.SEGMENT_TICK)
        }
    }

    // ★ 内容错峰（册10 编排 · stagger 60–140ms）
    //
    //   原来四块格子是一起淡出来的，像一张图突然点亮。
    //   现在每块按索引顺序延时进场，间隔 70ms（落在 60–140 区间的下沿，
    //   因为这里只有 4 块，间隔太大整体会显得拖）。
    //   用「整体闸门 + 逐块延时」而不是给每块单独跑协程：
    //   关闭时全部立刻归 0，不会出现「关了还在往下掉」。
    val contentGate = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible, editing) {
        if (visible) {
            contentGate.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 240,
                    delayMillis = 90,   // 面板先起来一点，内容再显影
                    easing = androidx.compose.animation.core.CubicBezierEasing(
                        0.22f, 1f, 0.36f, 1f,
                    ),
                ),
            )
        } else {
            contentGate.snapTo(0f)  // 关闭时不留任何残余
        }
    }

    // 手指拖动中的额外位移（px），松手归零
    var dragY by remember { mutableStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dismissThresholdPx = with(density) { 110.dp.toPx() }

    if (progress.value <= 0.002f && dragY == 0f) return

    // 面板自己的 layer backdrop：让面板内部（图标块等）也能被折射
    val panelBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // ── 遮罩
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.26f * progress.value))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onDismiss,
                )
        )

        // ── 面板
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = CdsSpace.lg)
                .padding(bottom = 96.dp)
                .fillMaxWidth()
                // 候选涨到 15 个之后，面板会长到顶到状态栏、底部几格还出屏。
                // 这里封顶：超出的交给中间那块滚动，标题和底部入口固定不动。
                .heightIn(max = (maxHeight - 170.dp).coerceAtLeast(260.dp))
                .graphicsLayer {
                    // 收起时整体下移 340dp；拖动阶段再由 pullFraction 抬起来（跟手），
                    // 最后叠加用户下拖的 dragY。
                    // 跟手项用 (1 - pullFraction) 而不是直接减：松手时 pullFraction
                    // 归零、progress 同时冲向 1，两条曲线在视觉上接得住，不会跳一下。
                    val handFollow = (1f - pullFraction.coerceIn(0f, 1f)) * 340.dp.toPx()
                    translationY = (1f - progress.value) * handFollow + dragY
                    // 拖动阶段就开始显影，让「跟上来的那一截」是看得见的
                    alpha = if (progress.value > 0.002f) {
                        progress.value.coerceIn(0f, 1f)
                    } else {
                        (pullFraction * 1.4f).coerceIn(0f, 1f)
                    }
                }
                // ① 先挂 layer backdrop（和底栏一致）
                .layerBackdrop(panelBackdrop)
                // ② 液态玻璃本体
                .liquidGlassSurface(
                    backdrop = backdrop,
                    elevation = GlassElevation.Chrome,   // ③ 和底栏同档
                    lensDp = 26.dp,
                    chromatic = true,
                    corner = 30.dp,
                    // 大卡片压在浅画布上，外投影收着，否则读成一团灰晕
                    shadowAlpha = 0.10f,
                    highlightAlpha = 0.55f,
                    edgeColor = GlassEdge,
                    // ④ 三层遮罩：基础奶白 + 中心垫层 + 顶缘高光
                    onSurface = {
                        drawRect(BarScrim.copy(alpha = BarScrim.alpha + 0.10f))
                        drawRect(
                            Brush.horizontalGradient(
                                listOf(
                                    BarCenterVeil.copy(alpha = 0f),
                                    BarCenterVeil,
                                    BarCenterVeil,
                                    BarCenterVeil.copy(alpha = 0f),
                                ),
                                startX = 0f,
                                endX = size.width,
                            )
                        )
                        // 顶缘 1.5dp 高光条
                        drawRect(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.34f), Color.Transparent),
                                startY = 0f,
                                endY = 1.5.dp.toPx(),
                            )
                        )
                    },
                )
                // ⑤ 下拉关闭手势
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        dragY = (dragY + delta).coerceAtLeast(0f)
                    },
                    onDragStopped = { velocity ->
                        // ★ 关闭判定：位移过阈值 或 向下甩得够快。
                        //
                        //   原来只看 110dp 位移，于是「快速下滑一小段」会被
                        //   判成没关、又弹回去，手感很粘。
                        //   速度阈值 700px/s 取甩动判定常见下沿。
                        val flungDown = velocity > 700f
                        if (dragY > dismissThresholdPx || flungDown) {
                            // ④ 关闭：重档，与「甩动开启」对称
                            if (flungDown) {
                                hapticOf(android.view.HapticFeedbackConstants.GESTURE_END)
                            }
                            onDismiss()
                        }
                        scope.launch {
                            androidx.compose.animation.core.animate(
                                initialValue = dragY,
                                targetValue = 0f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            ) { v, _ -> dragY = v }
                        }
                    },
                )
                .padding(vertical = CdsSpace.sm),
        ) {
            // ── 顶部把手
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = CdsSpace.xs, bottom = CdsSpace.xs),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(InkGray.copy(alpha = 0.32f))
                )
            }

            // ── 编辑态标题行：左「编辑工具」，右「完成」
            androidx.compose.animation.AnimatedVisibility(
                visible = editing,
                enter = androidx.compose.animation.fadeIn(
                    animationSpec = tween(
                        CdsReduceMotion.scale(CdsMotion.durBase), easing = CdsMotion.EaseOut,
                    ),
                ) + androidx.compose.animation.scaleIn(
                    initialScale = 0.96f,
                    animationSpec = tween(
                        CdsReduceMotion.scale(CdsMotion.durBase), easing = CdsMotion.EaseOut,
                    ),
                ),
                exit = androidx.compose.animation.fadeOut(
                    animationSpec = tween(CdsReduceMotion.scale(CdsMotion.durFast)),
                ),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = CdsSpace.md, bottom = CdsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("编辑工具", fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
                        Text(
                            "点一下加进工具栏，再点一下拿走；长按工具也能到这里",
                            fontSize = CdsType.caption,
                            color = InkMid,
                        )
                    }
                    Text(
                        "完成",
                        fontSize = CdsType.body,
                        fontWeight = FontWeight.SemiBold,
                        color = BrandGreen,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onDoneEditing() }
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
                    )
                }
            }

            // ── 功能项布局
            //
            // 支持「整行」项目（wide=true）：它自己占一行，宽度铺满。
            // 其余按两列排，奇数个时最后一行左边对齐。
            val shown = if (editing) candidates else items
            // ★ 这块单独滚动：weight(1f, fill = false) 让它在「内容比剩余空间小」时
            //   保持自然高度（不会把面板撑满），内容超了才滚动。
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
            //
            // 上面前四个正好两行两列，视觉上整齐。
            run {
                var i = 0
                // 视觉序号：错峰按「第几个格子」算，不按数据索引算
                var visual = 0
                while (i < shown.size) {
                    val cur = shown[i]
                    if (cur.wide) {
                        // 整行
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CdsSpace.md),
                        ) {
                            SheetTile(
                                item = cur,
                                modifier = Modifier.weight(1f),
                                index = visual,
                                gate = contentGate.value,
                                checked = if (editing) cur.id in selectedIds else null,
                                onLongPress = { if (!editing) onEnterEditing() },
                                onClick = {
                                    if (editing) {
                                        onToggleTool(cur.id)
                                    } else {
                                        onDismiss()
                                        cur.onClick()
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(CdsSpace.sm))
                        visual++
                        i++
                    } else {
                        // 两列：看看下一个是不是也能放进这一行
                        val next = shown.getOrNull(i + 1)?.takeIf { !it.wide }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CdsSpace.md),
                            horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                        ) {
                            SheetTile(
                                item = cur,
                                modifier = Modifier.weight(1f),
                                index = visual,
                                gate = contentGate.value,
                                checked = if (editing) cur.id in selectedIds else null,
                                onLongPress = { if (!editing) onEnterEditing() },
                                onClick = {
                                    if (editing) {
                                        onToggleTool(cur.id)
                                    } else {
                                        onDismiss()
                                        cur.onClick()
                                    }
                                },
                            )
                            if (next != null) {
                                SheetTile(
                                    item = next,
                                    modifier = Modifier.weight(1f),
                                    index = visual + 1,
                                    gate = contentGate.value,
                                    checked = if (editing) next.id in selectedIds else null,
                                    onLongPress = { if (!editing) onEnterEditing() },
                                    onClick = {
                                        if (editing) {
                                            onToggleTool(next.id)
                                        } else {
                                            onDismiss()
                                            next.onClick()
                                        }
                                    },
                                )
                            } else {
                                // 没有配对项，补空位保证左对齐
                                Spacer(Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(CdsSpace.sm))
                        visual += if (next != null) 2 else 1
                        i += if (next != null) 2 else 1
                    }
                }
            }

            }

            // 编辑入口常驻：不再靠「长按格子」去猜。
            // 工具栏被清空之后这一行还在，随时能把工具加回来。
            if (!editing) {
                if (shown.isEmpty()) {
                    Text(
                        "工具栏是空的 · 点下面加回来",
                        fontSize = CdsType.caption,
                        color = InkMid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = CdsSpace.xs),
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CdsSpace.md)
                        .clip(RoundedCornerShape(CdsRadius.xxl))
                        .clickable { onEnterEditing() }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("编辑工具", fontSize = CdsType.bodySm, color = InkMid)
                    Spacer(Modifier.weight(1f))
                    Text("与「常用应用」同一批工具", fontSize = CdsType.caption, color = InkGray)
                }
            }

            Spacer(Modifier.height(CdsSpace.sm))
        }
    }
}

/** 面板里的一项。 */
data class SheetItem(
    /** 稳定标识：编辑态据此判断「有没有被选中」 */
    val id: String = "",
    val label: String,
    val icon: ImageVector,
    val hint: String = "",
    /** true 表示独占一整行（占两个格子位），用于避免单个格子孤零零不好看 */
    val wide: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun SheetTile(
    item: SheetItem,
    modifier: Modifier = Modifier,
    /** 错峰用：第几块（0 起）。配合 contentGate 做 stagger。 */
    index: Int = 0,
    /** 整体显影闸门 0..1（由外层 contentGate 驱动） */
    gate: Float = 1f,
    /** 编辑态：null = 不在编辑态；true/false = 已选 / 未选 */
    checked: Boolean? = null,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tileView = androidx.compose.ui.platform.LocalView.current
    // 每块延后 index × 70ms 起步（册10 错峰 60–140ms，4 块取下沿）
    val stagger = (index * 0.07f)
    // 把闸门映射成本块的局部进度：闸门 0→1 的区间里，
    // 本块从 stagger 开始走，早于 stagger 保持 0，超过 1 后饱和为 1。
    val local = ((gate - stagger) / (1f - stagger).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
    Column(
        modifier
            .graphicsLayer {
                // 入场：上浮 14dp + 淡入（位移叠加，不是单独缩放，避免格子在格子里抖）
                translationY = (1f - local) * 14.dp.toPx()
                // 编辑态里没被选中的整体压到 0.55，一眼看出「现在工具栏里有哪几个」
                alpha = local * if (checked == false) 0.55f else 1f
            }
            .clip(RoundedCornerShape(CdsRadius.xxl))
            // ★ 深色适配：原来写死白 38%，深色面板上会糊成一块灰白，
            //   与周围深色不吃色。深色改用「深底 + 淡白描边」表达分层。
            .background(
                if (com.dhuers.app.ui.theme.IsDark) {
                    Color.White.copy(alpha = 0.07f)
                } else {
                    Color.White.copy(alpha = 0.38f)
                }
            )
            .border(
                0.5.dp,
                if (com.dhuers.app.ui.theme.IsDark) {
                    Color.White.copy(alpha = 0.10f)
                } else {
                    com.dhuers.app.ui.theme.cds.CdsBorder.hairline
                },
                RoundedCornerShape(CdsRadius.xxl),
            )
            // 统一走 emil 手感：按压 0.985（60ms EaseOut）+ 轻触/长按各自的震动档
            .emilTap(onTap = onClick, onLongPress = onLongPress)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .background(BrandGreenSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        item.icon,
                        contentDescription = item.label,
                        tint = BrandGreen,
                        modifier = Modifier.size(17.dp),
                    )
                }
                // 编辑态：已在工具栏里的打一个勾，位置在图标右下角
                if (checked == true) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(BrandGreen),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            CdsIcons.Check,
                            contentDescription = "已加入",
                            tint = Color.White,
                            modifier = Modifier.size(9.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                item.label,
                fontSize = CdsType.body,
                fontWeight = FontWeight.Medium,
                color = InkDark,
                maxLines = 1,
            )
        }
        if (item.hint.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                item.hint,
                fontSize = CdsType.caption,
                color = InkMid,
                maxLines = 1,
            )
        }
    }
}
