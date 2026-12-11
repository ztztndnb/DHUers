package com.dhuers.app.ui.study

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.R
import com.dhuers.app.data.ScoreCache
import com.dhuers.app.data.dhu.DhuRepository
import com.dhuers.app.data.local.AppSettings
import com.dhuers.app.data.local.SCHOOL_PRESETS
import com.dhuers.app.data.local.SchoolPreset
import com.dhuers.app.data.local.StudyNoteStore
import com.dhuers.app.data.local.StudySection
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 学习页：东华大学学业相关内容的聚合入口。
 *
 * 结构：
 *   1. 顶部校徽 + 校名
 *   2. 菜单栏（成绩 / 考试 / 六级 / 考研）
 *   3. 选中项的内容区
 */
@Composable
fun StudyScreen(
    dhu: DhuRepository? = null,
    notes: StudyNoteStore? = null,
    cache: ScoreCache? = null,
    /** 「回家」日历：默认隐藏，开发者模式里打开后才有这一栏 */
    showHome: Boolean = false,
    pickStore: PickOverrideStore? = null,
    kaoyanRepo: com.dhuers.app.data.kaoyan.KaoyanRepository? = null,
    kaoyanPlan: com.dhuers.app.data.kaoyan.KaoyanPlanStore? = null,
    kaoyanScore: com.dhuers.app.data.kaoyan.SchoolScoreRepository? = null,
    kaoyanProfile: com.dhuers.app.data.kaoyan.KaoyanProfileStore? = null,
    settings: AppSettings = AppSettings(),
    /** 首页常用应用跳过来时指定的栏位（0 成绩 / 1 考试 / 2 六级 / 3 考研 / 4 回家） */
    focusSection: Int? = null,
    onFocusConsumed: () -> Unit = {},
) {
    var selected by rememberSaveable { mutableStateOf(0) }

    LaunchedEffect(focusSection) {
        val target = focusSection ?: return@LaunchedEffect
        selected = target.coerceIn(0, 4)
        onFocusConsumed()
    }
    val view = LocalView.current
    val ctx = LocalContext.current

    // 校徽：默认内置东华校徽，点击可从相册换图，长按复原
    val badgeFile = remember { java.io.File(ctx.filesDir, "school_badge.png") }
    var badgeTick by remember { mutableIntStateOf(0) }
    val badgePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    badgeFile.outputStream().use { outs -> ins.copyTo(outs) }
                }
            }
            badgeTick++
        }
    }
    val badgeBitmap: ImageBitmap? = remember(badgeTick) {
        if (badgeFile.exists()) {
            android.graphics.BitmapFactory.decodeFile(badgeFile.absolutePath)
                ?.let { it.asImageBitmap() }
        } else null
    }

    val school = SCHOOL_PRESETS.first()
    val haptic: () -> Unit = {
        view.performHapticFeedback(
            android.view.HapticFeedbackConstants.KEYBOARD_TAP,
            android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
        )
    }

    val menus = buildList {
        add(StudyMenu("成绩", CdsIcons.EmojiEvents))
        add(StudyMenu("考试", CdsIcons.School))
        add(StudyMenu("六级", null, customIcon = R.drawable.ic_cet))
        add(StudyMenu("考研", CdsIcons.TrendingUp))
        if (showHome) add(StudyMenu("回家", CdsIcons.Home))
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding(),
    ) {
        Spacer(Modifier.height(CdsSpace.md))

        SchoolHeader(
            school = school,
            badge = badgeBitmap,
            defaultBadge = R.drawable.dhu_badge,
            onPickBadge = {
                badgePicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            onResetBadge = {
                runCatching { badgeFile.delete() }
                badgeTick++
            },
        )

        Spacer(Modifier.height(CdsSpace.lg))

        StudyMenuBar(
            menus = menus,
            selected = selected,
            onSelect = { selected = it },
            haptic = haptic,
        )

        Spacer(Modifier.height(CdsSpace.lg))

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            // 在 IO 线程异步解析东华会话学号，避免在组合阶段触发文件读取与 Keystore 解密阻塞主线程
            val dhuAccount by produceState(
                initialValue = settings.account,
                dhu,
                settings.baseUrl,
                settings.account,
            ) {
                value = withContext(Dispatchers.IO) {
                    dhu?.cachedSession()?.studentCode
                }?.takeIf { it.isNotBlank() } ?: settings.account
            }

            val studyCacheScope = remember(dhuAccount, settings.baseUrl) {
                ScoreCache.scopeOf(settings.baseUrl, dhuAccount)
            }
            LaunchedEffect(cache, studyCacheScope) {
                cache?.scope = studyCacheScope
            }

            when (selected) {
                0 -> DhuScoreSection(
                    dhu = dhu,
                    cache = cache,
                    haptic = haptic,
                    baseUrl = settings.baseUrl,
                    cacheScope = studyCacheScope,
                )
                1 -> DhuExamSection(
                    dhu = dhu,
                    cache = cache,
                    notes = notes,
                    haptic = haptic,
                    baseUrl = settings.baseUrl,
                    cacheScope = studyCacheScope,
                )
                2 -> StickyNotePage(StudySection.SIX, notes = notes, haptic = haptic)
                3 -> KaoyanPage(
                    repo = kaoyanRepo,
                    scoreRepo = kaoyanScore,
                    profileStore = kaoyanProfile,
                    planStore = kaoyanPlan,
                    notes = notes,
                    haptic = haptic,
                )
                else -> if (showHome) HomeCalendarScreen(store = pickStore, haptic = haptic)
            }

            Spacer(Modifier.height(120.dp))
        }
    }
}

private data class StudyMenu(
    val label: String,
    val icon: ImageVector?,
    val customIcon: Int? = null,
)

@Composable
private fun SchoolHeader(
    school: SchoolPreset,
    badge: ImageBitmap?,
    defaultBadge: Int,
    onPickBadge: () -> Unit,
    onResetBadge: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .combinedClickable(onClick = onPickBadge, onLongClick = onResetBadge),
        ) {
            if (badge != null) {
                Image(
                    bitmap = badge,
                    contentDescription = "校徽（自定义，长按复原）",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Image(
                    painter = painterResource(id = defaultBadge),
                    contentDescription = "校徽（点击可更换）",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }

        Spacer(Modifier.width(CdsSpace.md))

        Column(Modifier.padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline)) {
            Text(
                school.name,
                fontSize = CdsType.display,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(
                school.english,
                fontSize = CdsType.caption,
                fontWeight = FontWeight.Medium,
                color = InkGray,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StudyMenuBar(
    menus: List<StudyMenu>,
    selected: Int,
    onSelect: (Int) -> Unit,
    haptic: () -> Unit,
) {
    val scrollable = menus.size > 4
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
    ) {
        menus.forEachIndexed { i, menu ->
            val on = i == selected
            Row(
                Modifier
                    .then(if (scrollable) Modifier.width(88.dp) else Modifier.weight(1f))
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(if (on) BrandGreen else CardWhite)
                    .then(
                        if (on) Modifier
                        else Modifier.border(
                            0.5.dp,
                            CdsBorder.hairline,
                            RoundedCornerShape(CdsRadius.xl),
                        )
                    )
                    .clickable {
                        haptic()
                        onSelect(i)
                    }
                    .padding(vertical = CdsSpace.sm),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (menu.customIcon != null) {
                    Icon(
                        painter = painterResource(menu.customIcon),
                        contentDescription = null,
                        tint = if (on) Color.White else InkMid,
                        modifier = Modifier.size(15.dp),
                    )
                } else if (menu.icon != null) {
                    Icon(
                        menu.icon,
                        contentDescription = null,
                        tint = if (on) Color.White else InkMid,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(CdsSpace.xs))
                Text(
                    menu.label,
                    fontSize = CdsType.body,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) Color.White else InkMid,
                )
            }
        }
    }
}

/** 通用白卡外壳：所有内容区都用它，保证圆角与内边距一致 */
@Composable
internal fun StudyCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
            .padding(CdsSpace.lg),
    ) {
        content()
    }
}

/** 卡片内的分区标题 */
@Composable
internal fun CardSectionTitle(icon: ImageVector, title: String, trailing: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(CdsRadius.panel))
                .background(InkDark.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = InkMid, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(CdsSpace.sm))
        Text(title, fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
        if (trailing.isNotBlank()) {
            Spacer(Modifier.width(CdsSpace.sm))
            Text(trailing, fontSize = CdsType.caption, color = InkGray)
        }
    }
}
