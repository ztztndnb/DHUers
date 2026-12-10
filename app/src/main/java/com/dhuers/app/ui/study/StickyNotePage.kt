package com.dhuers.app.ui.study

import kotlinx.coroutines.withContext
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace

import kotlinx.coroutines.launch

import kotlinx.coroutines.Dispatchers

import android.net.Uri

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.dhuers.app.ui.glass.GlassElevation
import com.dhuers.app.ui.glass.liquidGlassSurface
import com.dhuers.app.data.local.StudyNote
import com.dhuers.app.data.local.StudyNoteStore
import com.dhuers.app.data.local.StudySection
import com.dhuers.app.ui.theme.BarCenterVeil
import com.dhuers.app.ui.theme.BarScrim
import com.dhuers.app.ui.theme.BarTopGlint
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.appBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * 六级 / 考研页：便签墙。
 *
 * 点击便签 → 全屏笔记页（默认阅读态，点正文任意处即可直接编辑）。
 * 新建 → 同一个全屏页，进来就是编辑态并自动弹键盘，右上角保存。
 */
@Composable
internal fun StickyNotePage(
    section: StudySection,
    notes: StudyNoteStore?,
    haptic: () -> Unit,
) {
    val hint = when (section) {
        StudySection.SIX -> "记单词计划、真题进度、目标分数，想到什么贴什么。"
        StudySection.KAOYAN -> "记目标院校、专业课书目、每日任务，想到什么贴什么。"
        StudySection.EXAM -> "复习重点、要带的证件、找辅导员问的事…"
    }
    // 六级页顶部加考试倒计时；其他页不加（考研没有统一考期，考试页已有安排表）
    if (section == StudySection.SIX) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            CetCountdownCard()
            Spacer(Modifier.height(CdsSpace.lg))
        }
    }
    StickyNoteWall(
        section = section,
        notes = notes,
        haptic = haptic,
        title = section.label,
        hint = hint,
    )
}

/**
 * 便签墙本体。三处复用：六级、考研整页，考试页下半截。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StickyNoteWall(
    section: StudySection,
    notes: StudyNoteStore?,
    haptic: () -> Unit,
    title: String,
    hint: String,
) {
    var list by remember(section) { mutableStateOf(notes?.forSection(section).orEmpty()) }
    /** 打开中的笔记；null 表示没开 */
    var opening by remember { mutableStateOf<StudyNote?>(null) }
    /** true = 新建（空笔记，进来直接编辑） */
    var creatingNew by remember { mutableStateOf(false) }

    fun refresh() {
        list = notes?.forSection(section).orEmpty()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                fontSize = CdsType.display,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            if (list.isNotEmpty()) {
                Spacer(Modifier.width(CdsSpace.sm))
                Text("${list.size} 张", fontSize = CdsType.caption, color = InkGray)
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(BrandGreen)
                    .clickable {
                        haptic()
                        creatingNew = true
                    }
                    .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    CdsIcons.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(CdsSpace.xs))
                Text("便签", fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.height(CdsSpace.md))

        if (list.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xxl))
                    .background(CardWhite).cdsTopHighlight()
                    .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
                    .clickable {
                        haptic()
                        creatingNew = true
                    }
                    .padding(CdsSpace.lg),
            ) {
                Text(hint, fontSize = CdsType.bodySm, lineHeight = 19.sp, color = InkMid)
            }
        } else {
            // 固定两列。宽度减 2dp 是必须的：正好等于容器宽度时 FlowRow 会因
            // 取整误差判定第二张放不下而换行。
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = 10.dp
                val cardWidth = (maxWidth - gap) / 2 - 2.dp
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    maxItemsInEachRow = 2,
                ) {
                    list.forEach { note ->
                        StickyCard(
                            note = note,
                            modifier = Modifier.width(cardWidth),
                            onClick = {
                                haptic()
                                opening = note
                            },
                        )
                    }
                }
            }
        }
    }

    // 打开已有笔记
    opening?.let { note ->
        NoteScreen(
            initial = note,
            haptic = haptic,
            onClose = {
                refresh()
                opening = null
            },
            onSave = { titleText, newBlocks ->
                // 去掉末尾那些空文字块，避免存一堆空段
                val cleaned = trimTrailingEmptyParas(newBlocks)
                if (titleText.isBlank() && cleaned.isEmpty()) {
                    notes?.delete(note.id)
                } else {
                    notes?.upsert(
                        note.copy(
                            title = titleText,
                            blocks = cleaned,
                            // 冗余存一份拼接文本与图片列表，
                            // 便于搜索、分享与旧版本兼容
                            content = cleaned.filterIsInstance<com.dhuers.app.data.local.NoteBlock.Para>()
                                .joinToString("\n") { it.text },
                            images = cleaned.filterIsInstance<com.dhuers.app.data.local.NoteBlock.Image>()
                                .map { it.path },
                        )
                    )
                }
                refresh()
                opening = null
            },
            onDelete = {
                notes?.delete(note.id)
                refresh()
                opening = null
            },
            noteStore = notes,
        )
    }

    // 新建笔记：同一个页面，直接进编辑态
    if (creatingNew) {
        NoteScreen(
            initial = StudyNote(section = section),
            isNew = true,
            haptic = haptic,
            onClose = { creatingNew = false },
            onSave = { titleText, newBlocks ->
                val cleaned = trimTrailingEmptyParas(newBlocks)
                if (titleText.isNotBlank() || cleaned.isNotEmpty()) {
                    notes?.upsert(
                        StudyNote(
                            section = section,
                            title = titleText,
                            blocks = cleaned,
                            content = cleaned.filterIsInstance<com.dhuers.app.data.local.NoteBlock.Para>()
                                .joinToString("\n") { it.text },
                            images = cleaned.filterIsInstance<com.dhuers.app.data.local.NoteBlock.Image>()
                                .map { it.path },
                        )
                    )
                    refresh()
                }
                creatingNew = false
            },
            onDelete = { creatingNew = false },
            noteStore = notes,
        )
    }
}

/**
 * 一张便签卡：白底 + 左侧品牌色短竖线 + 右下时间。
 */
@Composable
private fun StickyCard(
    note: StudyNote,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val headline = note.title.ifBlank { note.content }

    Row(
        modifier
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
            .clickable { onClick() }
            .padding(CdsSpace.md),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(CdsRadius.xs))
                .background(BrandGreen)
        )
        Spacer(Modifier.width(CdsSpace.md))

        Column(Modifier.fillMaxWidth()) {
            Text(
                headline,
                fontSize = CdsType.body,
                lineHeight = 20.sp,
                color = InkDark,
                maxLines = 4,
            )
            Spacer(Modifier.height(CdsSpace.sm))
            Text(shortDate(note.updatedAt), fontSize = CdsType.caption, color = InkGray)
        }
    }
}

/**
 * 全屏笔记页。阅读态与编辑态是**同一个页面**，靠 [editing] 切换。
 *
 * 主人明确要的交互：
 *   1. 状态栏沉浸（decorFitsSystemWindows=false，内容铺到状态栏下，自己加 statusBarsPadding）
 *   2. 不要右上角「编辑」按钮 —— 直接点已有的文字就进编辑，键盘自动弹出
 *   3. 标题与正文分开两个输入区
 *   4. 新建走同一页面，进来即可输入，右上角「保存」
 */
@Composable
private fun NoteScreen(
    initial: StudyNote,
    haptic: () -> Unit,
    onClose: () -> Unit,
    onSave: (title: String, blocks: List<com.dhuers.app.data.local.NoteBlock>) -> Unit,
    onDelete: () -> Unit,
    isNew: Boolean = false,
    noteStore: StudyNoteStore? = null,
) {
    var title by remember { mutableStateOf(initial.title) }
    // 正文改为块序列：文字与图片可以交替。
    // 旧便签（没有 blocks）由 resolvedBlocks 现场拼出「整段文字 + 末尾图片」。
    val blocks = remember {
        mutableStateListOf<com.dhuers.app.data.local.NoteBlock>().apply {
            addAll(initial.resolvedBlocks)
        }
    }
    // 末尾始终留一个可编辑文字块：这样插完图片可以直接在下面接着写
    LaunchedEffect(Unit) {
        val last = blocks.lastOrNull()
        if (last !is com.dhuers.app.data.local.NoteBlock.Para) {
            blocks.add(com.dhuers.app.data.local.NoteBlock.Para(""))
        }
    }
    // 新建进来直接编辑；看已有笔记先阅读，点文字才编辑
    var editing by remember { mutableStateOf(isNew) }
    /** 正在全屏预览的图片路径 */
    var previewing by remember { mutableStateOf<String?>(null) }
    /** 退出确认弹窗：侧滑/返回时不再直接保存，改为询问 */
    var exitConfirm by remember { mutableStateOf(false) }
    /** LazyColumn 状态：用 animateScrollToItem/scrollToItem 定位到光标所在块 */
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 系统图片选择器。选中后立刻把字节复制进 files/study_notes/：
    // content:// 是临时授权，进程重启或原图被删就会失效，存 URI 会把图变成破图。
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull()
            } ?: return@launch
            val mime = context.contentResolver.getType(uri).orEmpty()
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                else -> "jpg"
            }
            val path = withContext(Dispatchers.IO) { noteStore?.addImageBytes(bytes, ext) }
                ?: return@launch
            // 插到末尾文字块之前，并在后面补一个新的空文字块，
            // 这样「选完图 → 立刻能在图下面接着写」
            val last = blocks.lastOrNull()
            if (last is com.dhuers.app.data.local.NoteBlock.Para && last.text.isBlank()) {
                blocks.add(blocks.lastIndex, com.dhuers.app.data.local.NoteBlock.Image(path))
            } else {
                blocks.add(com.dhuers.app.data.local.NoteBlock.Image(path))
                blocks.add(com.dhuers.app.data.local.NoteBlock.Para(""))
            }
            haptic()
        }
    }

    val titleFocus = remember { FocusRequester() }
    val bodyFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    // 进入编辑态自动弹键盘：新建时聚焦标题，改已有笔记时聚焦正文
    LaunchedEffect(editing) {
        if (editing) {
            runCatching {
                if (isNew && title.isBlank()) titleFocus.requestFocus()
                else bodyFocus.requestFocus()
            }
        }
    }

    // 返回键等价于「编辑中保存 / 阅读态关闭」
    // 侧滑/返回不再直接保存 —— 那样「保存」按钮就失去意义了。
    // 统一走确认弹窗，由用户决定「退出」还是「保存并退出」。
    androidx.activity.compose.BackHandler {
        if (editing) exitConfirm = true else onClose()
    }

    // 用 Dialog + 手工配置 window，而不是 Popup。
    //
    // 三种方案的取舍（都踩过）：
    //   1. 就地当普通 Composable → 被 StudyScreen 那个带 verticalScroll 的
    //      Column 包住，内部再 verticalScroll 直接抛
    //      「infinity maximum height constraints」闪退。
    //   2. Popup → 能脱离父布局，但它不接管 IME：键盘弹出时窗口尺寸不同步，
    //      imePadding 一推，图片被下移、收起后原位留白，还会露出主底栏。
    //   3. Dialog + decorFitsSystemWindows=false + adjustResize → 窗口自己
    //      跟随 IME 缩放，收起后立刻恢复，状态栏也能沉浸。这是现在的方案。
    androidx.compose.ui.window.Dialog(
        onDismissRequest = {
            if (editing) exitConfirm = true else onClose()
        },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        SyncSystemBarIcons()
        // Dialog 默认窗口宽度不是满屏、也不能自适应 IME，必须拿到它自己的
        // window 显式设置：MATCH_PARENT + adjustResize + 透明背景。
        val dialogView = LocalView.current
        androidx.compose.runtime.SideEffect {
            var ctx: android.content.Context? = dialogView.context
            var win: android.view.Window? = null
            while (ctx != null) {
                if (ctx is androidx.compose.ui.window.DialogWindowProvider) {
                    win = ctx.window
                    break
                }
                ctx = (ctx as? android.content.ContextWrapper)?.baseContext
            }
            win?.let { w ->
                w.setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                )
                w.setBackgroundDrawableResource(android.R.color.transparent)
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
                // 关键：让窗口随输入法缩放。没有这行，键盘弹出只会盖住内容，
                // 我们再用 imePadding 去补就会出现「图片被推下去、收起后留白」。
                w.setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                )
                @Suppress("DEPRECATION")
                w.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                w.navigationBarColor = android.graphics.Color.TRANSPARENT
                val controller = androidx.core.view.WindowCompat.getInsetsController(w, dialogView)
                controller.isAppearanceLightStatusBars = !IsDark
                controller.isAppearanceLightNavigationBars = !IsDark
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(appBackground()),
        ) {
            // 折射源与被折射对象必须是**两个不同的 LayerBackdrop**。
            //
            // 踩过的坑：把同一个 LayerBackdrop 既喂给内容层的 layerBackdrop()，
            // 又喂给工具栏的 drawBackdrop()，会导致渲染层无限递归，
            // 最终在 libhwui 的 computeTransformImpl 栈溢出闪退（真机 #1..#351 同一帧）。
            //
            // 主底栏也是这样分的：屏幕层 backdrop 作折射源，底栏自己另建 barBackdrop 注册。
            val contentBackdrop = rememberLayerBackdrop()
            val toolBarBackdrop = rememberLayerBackdrop()

            Column(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(contentBackdrop)
            ) {
                // ── 顶部工具行：只有返回 + 保存 / 删除
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(
                        icon = CdsIcons.ArrowBack,
                        label = "返回",
                        onClick = {
                            haptic()
                            focusManager.clearFocus()
                            if (editing) exitConfirm = true
                            else onClose()
                        },
                    )

                    Spacer(Modifier.weight(1f))

                    if (editing) {
                        // 编辑态：保存（主人要求的右上角保存）
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(CdsRadius.xl))
                                .background(
                                    if (title.isNotBlank() || blocks.any { it !is com.dhuers.app.data.local.NoteBlock.Para || it.text.isNotBlank() })
                                        BrandGreen
                                    else BrandGreen.copy(alpha = 0.35f)
                                )
                                .clickable {
                                    haptic()
                                    focusManager.clearFocus()
                                    onSave(title.trim(), blocks.toList())
                                }
                                .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm),
                        ) {
                            Text(
                                "保存",
                                fontSize = CdsType.body,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                            )
                        }
                    } else {
                        // 阅读态：删除（编辑按钮按主人要求去掉了）
                        RoundIconButton(
                            icon = CdsIcons.DeleteOutline,
                            label = "删除",
                            onClick = {
                                haptic()
                                onDelete()
                            },
                        )
                    }
                }

                // ── 内容区
                //
                // 这里必须有 imePadding：否则键盘弹出时 Column 仍按整屏高度排版，
                // 滚到底部也停在键盘背后，图片下面那块文字就被盖住。
                // 窗口设了 adjustResize 只让 host 变矮，Compose 侧还要自己让位。
                // ★ 顺序是整个问题的关键，四版失败的真正原因就在这里：
                //
                //   .verticalScroll(scrollState).imePadding()   ← 错误（之前一直这样写）
                //
                // imePadding 放在 verticalScroll 之后，它会把「内边距」加到滚动内容上，
                // 而不是缩短可视区。结果是：键盘弹出时内容区并没有变矮，
                // 只是内部多了一段空白，滚到底仍然停在键盘背后。
                // 所以无论我怎么改滚动计算都无效 —— 容器本身从未让位。
                //
                //   .imePadding().verticalScroll(scrollState)   ← 正确
                //
                // 先让容器按键盘高度缩短，再在这个矮容器里滚动，滚到底就是键盘上沿。
                // ★ 最终方案：LazyColumn + animateScrollToItem
                //
                // 前五版都在「手算偏移 + verticalScroll」这条路上打转，全部失败。
                // 根本矛盾：滚动过程中 positionInWindow 一直在变，而 animateScrollTo 是异步的，
                // 两者互相触发形成永不收敛的循环，表现出来就是「滚上去又被拉回」。
                //
                // LazyColumn 的 animateScrollToItem 由框架维护 item 索引与偏移，
                // 不依赖我们自己测量，能稳定把指定块滚进视野。这是唯一可靠的做法。
                androidx.compose.foundation.lazy.LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(horizontal = CdsSpace.xl),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        top = 6.dp,
                        bottom = 140.dp,
                    ),
                ) {
                    item { Spacer(Modifier.height(CdsSpace.hairline)) }

                    item {
                        if (editing) {
                            EditableTitle(
                                value = title,
                                onValueChange = { title = it },
                                focusRequester = titleFocus,
                            )
                        } else {
                            Text(
                                title.ifBlank { "无标题" },
                                fontSize = CdsType.numLg,
                                lineHeight = 38.sp,
                                fontWeight = FontWeight.Bold,
                                color = InkDark,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptic()
                                        editing = true
                                    },
                            )
                        }
                    }

                    item { Spacer(Modifier.height(CdsSpace.sm)) }

                    item {
                        Text(
                            if (isNew) "新建" else "${longDate(initial.updatedAt)}  共 ${title.length + plainTextLen(blocks)} 字",
                            fontSize = CdsType.body,
                            color = InkGray,
                        )
                    }

                    item { Spacer(Modifier.height(CdsSpace.lg)) }

                    // ── 块序列渲染
                    //
                    // 文字与图片按 blocks 里的顺序依次铺开，图片插在哪就显示在哪，
                    // 图片后面可以继续写字（末尾那个空文字块就是用来接着写的）。
                    // 阅读态点文字进入编辑；编辑态每个文字块自己可编辑，
                    // 图片块右上角可删。
                    // item 索引 = 头部固定项(5) + 块索引
                    itemsIndexed(blocks) { index, block ->
                        when (block) {
                            is com.dhuers.app.data.local.NoteBlock.Para -> {
                                if (editing) {
                                    EditablePara(
                                        value = block.text,
                                        onValueChange = { newText ->
                                            blocks[index] =
                                                com.dhuers.app.data.local.NoteBlock.Para(newText)
                                        },
                                        // 只有最后一个文字块自动聚焦，避免抢焦点
                                        focusRequester = if (index == blocks.lastIndex) bodyFocus else null,
                                        listState = listState,
                                        itemIndex = index + 5,
                                    )
                                } else {
                                    Text(
                                        block.text.ifBlank {
                                            if (blocks.size == 1) "点这里开始写…" else ""
                                        },
                                        fontSize = CdsType.titleLg,
                                        lineHeight = 28.sp,
                                        color = if (block.text.isBlank()) InkGray else InkDark,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                haptic()
                                                editing = true
                                            },
                                    )
                                }
                                Spacer(Modifier.height(CdsSpace.md))
                            }

                            is com.dhuers.app.data.local.NoteBlock.Image -> {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 420.dp)
                                ) {
                                    androidx.compose.foundation.Image(
                                        bitmap = remember(block.path) { decodeBitmap(block.path) },
                                        contentDescription = "便签配图",
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(CdsRadius.xl))
                                            .clickable {
                                                haptic()
                                                previewing = block.path
                                            },
                                    )
                                    if (editing) {
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(CdsSpace.xs)
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.55f))
                                                .clickable {
                                                    haptic()
                                                    blocks.removeAt(index)
                                                    runCatching { java.io.File(block.path).delete() }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                CdsIcons.Close,
                                                contentDescription = "移除图片",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(CdsSpace.md))
                            }
                        }
                    }

                    // 全部文字块清空后，编辑态下也要有个落点
                    if (editing && blocks.none { it is com.dhuers.app.data.local.NoteBlock.Para }) {
                        item {
                            EditablePara(
                                value = "",
                                onValueChange = {
                                    blocks.add(com.dhuers.app.data.local.NoteBlock.Para(it))
                                },
                                focusRequester = bodyFocus,
                                listState = listState,
                                itemIndex = 5,
                            )
                        }
                    }

                    item {
                        Box(Modifier.navigationBarsPadding())
                    }
                }
            }

            // ── 右下角悬浮相册按钮
            NoteFab(
                backdrop = contentBackdrop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 20.dp),
                onClick = {
                    haptic()
                    // 必须真正拉起系统图片选择器；之前这里是个空 lambda，
                    // 所以点下去什么都没发生。
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
            )
        }
    }

    // 全屏预览
    previewing?.let { path ->
        FullScreenImage(path = path, onDismiss = { previewing = null })
    }

    // 退出确认：两个选项
    //   「退出」       → 直接关闭，改动不保存
    //   「保存并退出」 → 保存后关闭
    // 这样右上角「保存」按钮才有独立意义（保存但不退出）。
    if (exitConfirm) {
        ExitConfirmDialog(
            onCancel = { exitConfirm = false },
            onExit = {
                exitConfirm = false
                onClose()
            },
            onSaveAndExit = {
                exitConfirm = false
                onSave(title.trim(), blocks.toList())
            },
        )
    }
}

/**
 * 退出确认弹窗。
 *
 * 三按钮布局（取消 / 退出 / 保存并退出），「保存并退出」用品牌色强调，
 * 「退出」用次要色 —— 默认引导用户保存，但不强迫。
 */
@Composable
private fun ExitConfirmDialog(
    onCancel: () -> Unit,
    onExit: () -> Unit,
    onSaveAndExit: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onCancel) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(20.dp),
        ) {
            Text(
                "要保存这次修改吗？",
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            )
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "直接退出会丢掉刚才的改动。",
                fontSize = CdsType.bodySm,
                lineHeight = 19.sp,
                color = InkGray,
            )

            Spacer(Modifier.height(CdsSpace.lg))

            // 保存并退出（主操作）
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(BrandGreen)
                    .clickable { onSaveAndExit() }
                    .padding(vertical = CdsSpace.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "保存并退出",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                )
            }

            Spacer(Modifier.height(CdsSpace.sm))

            // 退出（不保存）
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(CdsPalette.studyErrorBannerBgRed.copy(alpha = 0.08f))
                    .clickable { onExit() }
                    .padding(vertical = CdsSpace.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "退出",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = CdsPalette.studyCatalogCardFgRed,
                )
            }

            Spacer(Modifier.height(CdsSpace.sm))

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .clickable { onCancel() }
                    .padding(vertical = CdsSpace.md),
                contentAlignment = Alignment.Center,
            ) {
                Text("继续编辑", fontSize = CdsType.body, color = InkMid)
            }
        }
    }
}

/** 去掉尾部连续的空文字块，保留中间的空行（那可能是用户故意留的间距） */
private fun trimTrailingEmptyParas(
    blocks: List<com.dhuers.app.data.local.NoteBlock>,
): List<com.dhuers.app.data.local.NoteBlock> {
    var end = blocks.size
    while (end > 0) {
        val b = blocks[end - 1]
        if (b is com.dhuers.app.data.local.NoteBlock.Para && b.text.isBlank()) end--
        else break
    }
    return blocks.subList(0, end)
}

/** 块序列里的纯文字字数 */
private fun plainTextLen(blocks: List<com.dhuers.app.data.local.NoteBlock>): Int =
    blocks.filterIsInstance<com.dhuers.app.data.local.NoteBlock.Para>()
        .sumOf { it.text.length }

/**
 * 可编辑文字块。
 *
 * ★ 输入法遮挡问题的最终解法（前面五版全错，教训写在这里）：
 *
 * 失败路线（手算偏移 + verticalScroll）：
 *   ① bringIntoView —— 语义是「让元素露出一点边缘」，推不到键盘上方
 *   ② 每次 onValueChange 都 bringIntoView —— 同上，只是更频繁
 *   ③ 用 onGloballyPositioned 自己算 overflow —— 滚动时 positionInWindow
 *      持续变化，与异步 animateScrollTo 互相触发，永不收敛 → 「滚上去又被拉回」
 *   ④ imePadding 顺序修正（这条是对的，保留）—— 但仍解决不了收敛问题
 *
 * 成功路线：LazyColumn + animateScrollToItem(index)。
 *   item 索引由框架维护，不依赖自己测量位置；滚动是「滚到第 N 项」这种绝对语义，
 *   不会因为滚动过程中的位置变化而反复修正。
 *
 * 余量：scrollToItem 之后再用 animateScrollBy 补一段，让光标离键盘更远。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EditablePara(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester?,
    listState: androidx.compose.foundation.lazy.LazyListState? = null,
    itemIndex: Int = 0,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scope = rememberCoroutineScope()

    /**
     * ★ 抄自 androidx.compose.foundation 的官方实现（TextFieldScroll.kt + BringIntoView）
     *
     * 官方处理「光标跟随键盘」只做三件事，没有一处是手算偏移：
     *   1. onTextLayout 拿到 TextLayoutResult
     *   2. TextLayoutResult.getCursorRect(offset) 取光标精确矩形
     *   3. bringIntoView(rect) 把这个矩形推进视口
     *
     * 之前的 8 次失败全部卡在第 3 步：调的是**无参** bringIntoView()，
     * 它只保证「元素边缘可见」，推不到键盘上方；带 Rect 的重载才是精确语义。
     *
     * 另外官方的 BringIntoViewResponder 会在**视口尺寸变化时自动重派发**，
     * 所以不需要「等键盘动画稳定」——键盘每长高一帧，框架自己会重算一次。
     * 原方案里的 260ms 强等、连续 6 次视口不变、16 字折行估算、180ms 防抖，
     * 都是在自己模拟这件事，现在整块删掉。
     */
    val bringIntoView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var layoutResult by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    /** 获焦时强制重算一次的触发器 */
    var scrollTrigger by remember { mutableStateOf(0) }
    val cursorMarginPx = with(density) { 120.dp.toPx() }

    var current by remember {
        mutableStateOf(
            androidx.compose.ui.text.input.TextFieldValue(
                text = value,
                selection = androidx.compose.ui.text.TextRange(value.length),
            )
        )
    }

    LaunchedEffect(value) {
        if (current.text != value) {
            current = androidx.compose.ui.text.input.TextFieldValue(
                text = value,
                selection = androidx.compose.ui.text.TextRange(value.length),
            )
        }
    }

    /**
     * ★ 官方做法：把光标矩形交给 bringIntoView（对应 TextFieldScroll.kt 的思路）。
     *
     * 不再手算行号、不再估算折行、不再等键盘动画：
     *   - 光标矩形由 TextLayoutResult.getCursorRect 给出，精确到像素
     *   - 底部留 cursorMarginPx 余量，让光标离键盘有一段距离
     *   - LazyColumn 的 BringIntoViewResponder 负责滚动，视口变化会自动重派发
     *
     * 关键收益：官方 defaultCalculateScrollDistance 在「矩形已完整可见」时返回 0，
     * 所以连续打字时只要光标没越界就**一次都不滚**——
     * 原来「每变一个字符滚一点点」造成的分段弹，从这里被根除。
     */
    fun scrollToCursor() {
        val tr = layoutResult ?: return
        val offset = current.selection.start.coerceIn(0, current.text.length)
        val rect = runCatching { tr.getCursorRect(offset) }.getOrNull() ?: return
        scope.launch {
            runCatching {
                bringIntoView.bringIntoView(
                    androidx.compose.ui.geometry.Rect(
                        left = rect.left,
                        top = rect.top,
                        right = rect.right,
                        bottom = rect.bottom + cursorMarginPx,
                    )
                )
            }
        }
    }

    // 光标移动 / 文本变化 / 获焦 全部走同一条官方路径，不再分成 scrollHere / scrollNow 两套。
    LaunchedEffect(current.selection, current.text, scrollTrigger) {
        kotlinx.coroutines.yield()   // 让 TextLayoutResult 跟上最新文本
        scrollToCursor()
    }


    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 28.dp)
    ) {
        if (current.text.isEmpty()) {
            Text(
                "写点什么…",
                fontSize = CdsType.titleLg,
                lineHeight = 28.sp,
                color = InkGray,
            )
        }
        // ★ 去掉「选中文字时出现的圆手柄」
        //
        // 那个圆是 Compose 内置的 text selection handle，没有开关参数。
        // 唯一可靠的公开手段是把 LocalTextSelectionColors 换成透明：
        // 手柄与选中高亮都按这个色画，设成透明后就看不见了。
        // 光标本身不受影响，仍由 cursorBrush 控制（品牌绿竖线）。
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.text.selection.LocalTextSelectionColors provides
                androidx.compose.foundation.text.selection.TextSelectionColors(
                    handleColor = Color.Transparent,
                    backgroundColor = BrandGreen.copy(alpha = 0.22f),
                )
        ) {
        BasicTextField(
            value = current,
            onValueChange = { nv ->
                current = nv
                onValueChange(nv.text)
                // 不再需要 scrollHere()：selection/text 变化会触发上面的 LaunchedEffect
            },
            onTextLayout = { layoutResult = it },   // ★ 官方第 1 步：拿到 TextLayoutResult
            textStyle = TextStyle(
                fontSize = CdsType.titleLg,
                lineHeight = 28.sp,
                color = InkDark,
            ),
            cursorBrush = SolidColor(BrandGreen),
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoView)   // ★ 挂上 requester
                .onFocusChanged { st ->
                    if (st.isFocused) scrollTrigger++   // 获焦时强制重算一次
                }
                .then(
                    if (focusRequester != null) Modifier.focusRequester(focusRequester)
                    else Modifier
                ),
        )
        }
    }
}

/**
 * 右下角悬浮相册按钮。
 *
 * 主人要求：工具栏收成一个相册入口，只占一个位置，放右下角。
 * 材质仍沿用主底栏那套 liquidGlassSurface（Chrome 层），只是把形状收成圆形，
 * 这样它和底部导航栏是同一块玻璃语言，而不像另贴了一个 FAB。
 *
 * 折射关系：传入的 [backdrop] 是**折射源**（内容层），
 * 按钮自己在内部另建 LayerBackdrop 注册，两者绝不能是同一个对象——
 * 同一个对象既当源又当被折射体，会让 drawBackdrop 无限递归并栈溢出闪退。
 */
@Composable
private fun NoteFab(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val selfBackdrop = rememberLayerBackdrop()

    Box(
        modifier
            .size(56.dp)
            .layerBackdrop(selfBackdrop)
            .liquidGlassSurface(
                backdrop = backdrop,
                elevation = GlassElevation.Chrome,
                lensDp = 22.dp,
                chromatic = true,
                corner = 28.dp,
                shadowAlpha = 0.12f,
                onSurface = {
                    drawRect(BarScrim)
                    drawRect(
                        Brush.verticalGradient(
                            listOf(BarTopGlint, Color.Transparent),
                            startY = 0f,
                            endY = 2f.dp.toPx(),
                        )
                    )
                },
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            CdsIcons.Image,
            contentDescription = "相册",
            tint = InkDark,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * 便签配图网格。
 *
 * 两个以上就两列铺开，单张占满整行（图片多是截图，占满才看得清文字）。
 * 编辑态每张右上角带删除按钮；阅读态点击进入全屏大图。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteImages(
    images: List<String>,
    editable: Boolean,
    onRemove: (String) -> Unit,
) {
    var preview by remember { mutableStateOf<String?>(null) }

    if (images.size == 1) {
        NoteImageThumb(
            path = images[0],
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp),
            editable = editable,
            onRemove = { onRemove(images[0]) },
            onClick = { preview = images[0] },
        )
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 8.dp
            val cell = (maxWidth - gap) / 2 - 1.dp
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
                maxItemsInEachRow = 2,
            ) {
                images.forEach { path ->
                    NoteImageThumb(
                        path = path,
                        modifier = Modifier
                            .width(cell)
                            .height(cell),
                        editable = editable,
                        onRemove = { onRemove(path) },
                        onClick = { preview = path },
                    )
                }
            }
        }
    }

    preview?.let { path ->
        FullScreenImage(path = path, onDismiss = { preview = null })
    }
}

/** 单张缩略图：圆角裁切 + 可选删除角标 */
@Composable
private fun NoteImageThumb(
    path: String,
    modifier: Modifier = Modifier,
    editable: Boolean,
    onRemove: () -> Unit,
    onClick: () -> Unit,
) {
    Box(modifier) {
        // 直接用文件路径加载：这些图已经复制进 files/study_notes/，
        // 不依赖 content:// 的临时授权，进程重启后也还能显示。
        androidx.compose.foundation.Image(
            bitmap = remember(path) { decodeBitmap(path) },
            contentDescription = "便签配图",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(CdsRadius.xl))
                .clickable { onClick() },
        )

        if (editable) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(CdsSpace.xs)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { onRemove() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.Close,
                    contentDescription = "移除图片",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 全屏看图：黑底 + 双指缩放 + 双击放大 + 单指拖动平移。
 *
 * 手势分工（这是关键，做错就互相抢事件）：
 *   - 双指：缩放，同时按缩放比例同步平移，保证捏合中心不跑偏
 *   - 单指：仅在已放大时平移；未放大时单指抬起 = 关闭
 *   - 双击：在 1x 与 2.5x 之间切换，并对齐到点击位置
 * 缩放区间限制在 1x..5x，回弹钳制在边界内，避免图片被拖出屏幕外找不回来。
 */
@Composable
private fun FullScreenImage(path: String, onDismiss: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            // 让内容铺到状态栏下方，才能把它一起盖住
            decorFitsSystemWindows = false,
        ),
    ) {
        SyncSystemBarIcons()
        // 看图时彻底隐藏状态栏与导航栏：黑底图片不该被系统栏切出白条。
        // DisposableEffect 保证退出时一定恢复，否则会污染整个 App 的状态栏。
        val dialogView = LocalView.current
        androidx.compose.runtime.DisposableEffect(Unit) {
            var win: android.view.Window? = null
            var ctx: android.content.Context? = dialogView.context
            while (ctx != null) {
                if (ctx is androidx.compose.ui.window.DialogWindowProvider) {
                    win = ctx.window
                    break
                }
                ctx = (ctx as? android.content.ContextWrapper)?.baseContext
            }
            win?.let { w ->
                w.setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                )
                w.setBackgroundDrawableResource(android.R.color.transparent)
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
                @Suppress("DEPRECATION")
                w.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                w.navigationBarColor = android.graphics.Color.TRANSPARENT
                val controller = androidx.core.view.WindowCompat.getInsetsController(w, dialogView)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
                controller.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat
                        .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                win?.let { w ->
                    androidx.core.view.WindowCompat.getInsetsController(w, dialogView)
                        .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                }
            }
        }

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) {
                    // 双指缩放 + 单指平移
                    detectTransformGestures { _, pan, zoom, _ ->
                        val next = (scale * zoom).coerceIn(1f, 5f)
                        // 缩放同步修正位移，让捏合点保持不动
                        offset = if (next == 1f) {
                            androidx.compose.ui.geometry.Offset.Zero
                        } else {
                            offset + pan
                        }
                        scale = next
                    }
                }
                .pointerInput(Unit) {
                    // 双击缩放：1x ⇄ 2.5x
                    detectTapGestures(
                        onDoubleTap = { tap ->
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = androidx.compose.ui.geometry.Offset.Zero
                            } else {
                                scale = 2.5f
                                // 把点击点移到屏幕中心
                                offset = androidx.compose.ui.geometry.Offset(
                                    (size.width / 2f - tap.x) * 1.5f,
                                    (size.height / 2f - tap.y) * 1.5f,
                                )
                            }
                        },
                        onTap = {
                            // 未放大时单击关闭；放大状态下单击不关闭，避免误触
                            if (scale <= 1.05f) onDismiss()
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // 平移边界：放大后最多露出 (scale-1)/2 的余量，防止拖飞。
            // maxWidth/maxHeight 是 Dp，必须经 Density 才能换算成像素。
            val density = androidx.compose.ui.platform.LocalDensity.current
            val maxX = with(density) { (maxWidth.toPx() * (scale - 1f)) / 2f }
            val maxY = with(density) { (maxHeight.toPx() * (scale - 1f)) / 2f }

            androidx.compose.foundation.Image(
                bitmap = remember(path) { decodeBitmap(path) },
                contentDescription = "查看大图",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x.coerceIn(-maxX, maxX)
                        translationY = offset.y.coerceIn(-maxY, maxY)
                    },
            )
        }
    }
}

/** 按降采样解码，避免大图直接进内存导致 OOM */
private fun decodeBitmap(path: String): ImageBitmap {
    return runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        // 按最长边 1600px 采样，够清晰又不吃内存
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > 1600) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        android.graphics.BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
            ?: ImageBitmap(1, 1)
    }.getOrDefault(ImageBitmap(1, 1))
}

/** 可编辑标题：无边框大字，与阅读态视觉一致，切换时版面不跳 */
@Composable
private fun EditableTitle(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester,
) {
    Box(Modifier.fillMaxWidth()) {
        if (value.isEmpty()) {
            Text(
                "标题",
                fontSize = CdsType.numLg,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
                color = InkGray,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(
                fontSize = CdsType.numLg,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
                color = InkDark,
            ),
            cursorBrush = SolidColor(BrandGreen),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
    }
}


/** 圆形半透明图标按钮 */
@Composable
private fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(InkDark.copy(alpha = 0.06f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = InkDark,
            modifier = Modifier.size(20.dp),
        )
    }
}

private fun shortDate(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))

private fun longDate(ts: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(ts))
