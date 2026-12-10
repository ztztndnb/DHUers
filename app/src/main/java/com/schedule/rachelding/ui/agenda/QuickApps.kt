package com.schedule.rachelding.ui.agenda

import androidx.compose.foundation.background
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsType
import com.schedule.rachelding.ui.theme.cds.CdsSpace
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.local.FriendsStore
import com.schedule.rachelding.data.local.QuickAppId
import com.schedule.rachelding.data.local.QuickAppsConfig
import com.schedule.rachelding.data.local.QuickAppsStore
import com.schedule.rachelding.ui.MainViewModel
import com.schedule.rachelding.ui.common.emilEnter
import com.schedule.rachelding.ui.common.emilTap
import com.schedule.rachelding.ui.common.rememberEmilEnter
import com.schedule.rachelding.ui.theme.BrandGreen
import com.schedule.rachelding.ui.theme.BrandGreenSoft
import com.schedule.rachelding.ui.theme.CardWhite
import com.schedule.rachelding.ui.theme.InkDark
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.InkMid
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

/**
 * 首页「常用应用」。
 *
 * 布局：标题行（常用应用 ｜ 编辑）+ 四列宫格。
 * 编辑态不弹窗，就在原位把候选全铺开：点一下增减，按住格子拖动排序。
 *
 * 拖动排序直接用 [sh.calvin.reorderable]（Calvin-LL/Reorderable）的 LazyGrid 版：
 * 长按把手、拖起浮层、让位动画、边界滚动都由库实现，
 * 我们只在 onMove 回调里把「已选区」的两项换个位置。
 * 之前手写过两版都不跟手——这类手势状态机不适合现搓。
 */
@Composable
internal fun QuickAppsSection(
    viewModel: MainViewModel,
    /** 当前学校教务地址，用于按学校隐藏不适用的快捷入口 */
    baseUrl: String,
    /** 外部（好友页）改过常用应用时 +1，用来触发重新读文件 */
    epoch: Int,
    onAction: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val store = remember(ctx) { QuickAppsStore(ctx) }
    var ids by remember(store) { mutableStateOf(store.load().ids) }
    var editing by remember { mutableStateOf(false) }
    val visibleIds = remember(ids, baseUrl) { QuickAppsConfig.visibleFor(ids, baseUrl) }
    var editIds by remember { mutableStateOf<List<String>>(emptyList()) }

    // 好友页加了「小文静」之后回到首页，这组格子还在组合里活着，
    // remember 不会重跑，所以靠 epoch 主动重读一次。
    LaunchedEffect(epoch) {
        if (!editing) ids = store.load().ids
    }
    LaunchedEffect(baseUrl) {
        if (editing) {
            editIds = editIds.filter { QuickAppId.isVisibleFor(it, baseUrl) }
        }
    }

    // 好友快捷入口的显示名：friend:<id> → 昵称。
    // 每次进首页读一次就够，好友改名后重新进页面会刷新。
    val friendLabels = remember(epoch) {
        runCatching {
            FriendsStore(ctx).list().associate {
                QuickAppId.friendEntry(it.id) to it.nickname.ifBlank { it.account }
            }
        }.getOrDefault(emptyMap())
    }
    val labelOf: (String) -> String = { id -> friendLabels[id] ?: QuickAppId.label(id) }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = CdsSpace.hairline, vertical = CdsSpace.hairline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("常用应用", fontSize = CdsType.body, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    if (editing) {
                        // 退出编辑态才落盘：拖动过程中反复写文件没意义。
                        // 保留其它学校下被隐藏的旧条目，避免切换学校后丢失配置。
                        val hiddenSaved = ids.filterNot { QuickAppId.isVisibleFor(it, baseUrl) }
                        val savedVisible = QuickAppsConfig.sanitize(editIds)
                        val merged = QuickAppsConfig.sanitize(savedVisible + hiddenSaved)
                        ids = merged
                        store.save(merged)
                        editing = false
                    } else {
                        editIds = visibleIds
                        editing = true
                    }
                },
            ) {
                Text(
                    if (editing) "完成" else "编辑",
                    fontSize = CdsType.bodySm,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandGreen,
                )
            }
        }

        if (editing) {
            Text(
                "点一下增减 | 按住格子拖动排序",
                fontSize = CdsType.caption,
                color = InkGray,
                modifier = Modifier.padding(start = CdsSpace.hairline, bottom = CdsSpace.sm),
            )
            // 已选排在前面，顺序就是实际显示顺序；未选的跟在后面，只能点不能拖
            val selectedSet = editIds.toSet()
            QuickAppsEditGrid(
                order = editIds + QuickAppId.availableFor(baseUrl)
                    .filter { it !in selectedSet }
                    // 「回家」默认隐藏，开发者模式里打开才补进候选
                    .filter { it != QuickAppId.BACK_HOME ||
                        com.schedule.rachelding.data.local.DevFlagsState.showHome },
                selected = selectedSet,
                selectedCount = editIds.size,
                labelOf = labelOf,
                onToggle = { id ->
                    editIds = when {
                        id in editIds -> editIds - id
                        editIds.size >= QuickAppsConfig.MAX -> editIds
                        else -> editIds + id
                    }
                },
                onReorder = { moved ->
                    // 只取「已选」那一段回写；未选区顺序不动
                    editIds = QuickAppsConfig.sanitize(moved.take(editIds.size))
                },
            )
        } else {
            QuickAppsGrid(ids = visibleIds, labelOf = labelOf, onTap = onAction)
        }
    }
}

/** 非编辑态：纯展示网格，四列固定，一行正好四个 */
@Composable
private fun QuickAppsGrid(
    ids: List<String>,
    labelOf: (String) -> String,
    onTap: (String) -> Unit,
) {
    val rows = ids.chunked(4)
    Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
        for ((rowIdx, row) in rows.withIndex()) {
            Row(Modifier.fillMaxWidth()) {
                for ((col, id) in row.withIndex()) {
                    val index = rowIdx * 4 + col
                    key(id) {
                        QuickAppCell(
                            id = id,
                            labelOf = labelOf,
                            index = index,
                            orderLabel = 0,
                            dim = false,
                            editing = false,
                            dragging = false,
                            animationKey = false,
                            onTap = { onTap(id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                // 末行不足四个时用等宽空位撑住，避免图标被拉宽
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 编辑态网格：LazyVerticalGrid + Reorderable。
 *
 * 高度按行数算死、内部不滚动（外面就是首页那一层滚动），
 * 所以这里只需要拖动排序，不需要边界自动滚动。
 */
@Composable
private fun QuickAppsEditGrid(
    order: List<String>,
    selected: Set<String>,
    selectedCount: Int,
    labelOf: (String) -> String,
    onToggle: (String) -> Unit,
    onReorder: (List<String>) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val limit = (selectedCount - 1).coerceAtLeast(0)

    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        // 只允许在「已选」那一段里挪，拖不进未选区
        if (from.index <= limit && to.index <= limit && from.index != to.index) {
            val moved = order.toMutableList().apply {
                add(to.index, removeAt(from.index))
            }
            onReorder(moved)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val rows = ((order.size + 3) / 4).coerceAtLeast(1)
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        state = gridState,
        // 每格约 72dp + 行距 14dp；78 留了点余量，别让文字被裁
        modifier = Modifier
            .fillMaxWidth()
            .height((rows * 78 + (rows - 1) * 14).dp),
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(CdsSpace.md),
    ) {
        items(order, key = { it }) { id ->
            val isChosen = id in selected
            val label = if (isChosen) order.indexOf(id) + 1 else 0
            ReorderableItem(reorderState, key = id) { isDragging ->
                QuickAppCell(
                    id = id,
                    labelOf = labelOf,
                    index = order.indexOf(id),
                    orderLabel = label,
                    dim = !isChosen,
                    editing = true,
                    dragging = isDragging,
                    animationKey = true,
                    onTap = { onToggle(id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isChosen) {
                                Modifier.longPressDraggableHandle(
                                    onDragStarted = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                )
                            } else {
                                Modifier
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun QuickAppCell(
    id: String,
    labelOf: (String) -> String,
    /** 本格在整组里的序号，用于 30ms 错峰入场 */
    index: Int,
    /** 编辑态里已选项的次序（1 起）；0 表示不显示 */
    orderLabel: Int,
    dim: Boolean,
    editing: Boolean,
    dragging: Boolean,
    animationKey: Any,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(CdsRadius.xxl)
    // 错峰序号只在「进出编辑态」时定一次，拖动重排时不再重放入场
    val staggerOrder = remember(animationKey, id) { index }
    val enter = rememberEmilEnter(staggerOrder, animationKey)

    Column(
        modifier
            .graphicsLayer {
                if (dragging) {
                    scaleX = 1.06f
                    scaleY = 1.06f
                    alpha = 0.96f
                }
            }
            .emilEnter(enter)
            .emilTap(onTap = onTap)
            .padding(vertical = CdsSpace.hairline),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(shape)
                    .background(if (dim) CardWhite else BrandGreenSoft)
                    .border(
                        0.5.dp,
                        com.schedule.rachelding.ui.theme.cds.CdsBorder.hairline,
                        shape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconOf(id),
                    contentDescription = labelOf(id),
                    tint = if (dim) InkGray else BrandGreen,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (editing && !dim) {
                // 次序角标：行高压到字高，数字才落得正圆中心
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .size(15.dp)
                        .clip(CircleShape)
                        .background(BrandGreen),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$orderLabel",
                        fontSize = CdsType.caption,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = androidx.compose.ui.graphics.Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            labelOf(id),
            fontSize = CdsType.caption,
            lineHeight = 14.sp,
            color = if (dim) InkGray else InkMid,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

internal fun iconOf(id: String): ImageVector = when (id) {
    QuickAppId.TIMETABLE -> CdsIcons.CalendarMonth
    QuickAppId.GRADES -> CdsIcons.EmojiEvents
    QuickAppId.EXAMS -> CdsIcons.School
    QuickAppId.HOMEWORK -> CdsIcons.Description
    QuickAppId.UJING -> CdsIcons.WaterDrop
    QuickAppId.CET -> CdsIcons.DateRange
    QuickAppId.KAOYAN -> CdsIcons.TrendingUp
    QuickAppId.BACK_HOME -> CdsIcons.Home
    QuickAppId.NOTICES -> CdsIcons.Notifications
    QuickAppId.FRIENDS -> CdsIcons.People
    QuickAppId.POWER -> CdsIcons.Bolt
    QuickAppId.SEAT -> CdsIcons.EventSeat
    // 快递：包裹图标
    QuickAppId.EXPRESS -> CdsIcons.Inventory2
    QuickAppId.FREE_CLASSROOM -> CdsIcons.EventSeat
    // 好友快捷入口：用人物图标，跟固定入口区分开
    else -> if (QuickAppId.isFriendEntry(id)) CdsIcons.People
    else CdsIcons.CalendarMonth
}
