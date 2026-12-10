package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.kaoyan.Ambition
import com.dhuers.app.data.kaoyan.KaoyanProfile
import com.dhuers.app.data.kaoyan.RecommendEngine
import com.dhuers.app.data.kaoyan.Recommendation
import com.dhuers.app.data.kaoyan.SchoolItem
import com.dhuers.app.data.kaoyan.SchoolScoreRepository
import com.dhuers.app.data.kaoyan.SchoolTier
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * 考研择校（推荐版）。
 *
 * 与之前的「专业目录」页并存但定位不同：
 *   专业目录 = 研招网真实数据，只回答「这学校这专业招几人」
 *   本页      = 按「冲刺/稳妥/保底」三档给建议，需要用户先填画像
 *
 * 交互链路：填画像（本科层次 / 专业 / 地区 / 是否接受数学）→ 生成推荐 → 按档分组看。
 *
 * ★ 数据可信度必须在界面明示：内置数据集自带「示例数据」标注，
 *   分数与名额未经官方逐条核实，所以页脚固定显示这句提示。
 */
@Composable
internal fun KaoyanRecommendPage(
    repo: SchoolScoreRepository?,
    profileStore: com.dhuers.app.data.kaoyan.KaoyanProfileStore? = null,
    haptic: () -> Unit,
) {
    // 画像从磁盘读，不再每次重建（否则刷新就丢）
    var profile by remember {
        mutableStateOf(profileStore?.load() ?: KaoyanProfile())
    }
    // 冲/稳/保 三栏
    var tierTab by remember { mutableStateOf(Ambition.REACH) }
    var results by remember { mutableStateOf<List<Recommendation>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var totalCount by remember { mutableStateOf(0) }

    fun generate() {
        if (repo == null) return
        loading = true
    }

    LaunchedEffect(loading, profile, repo) {
        if (!loading || repo == null) return@LaunchedEffect
        val all = withContext(Dispatchers.IO) { repo.all() }
        totalCount = all.size
        results = withContext(Dispatchers.IO) {
            RecommendEngine.recommend(profile, all, limit = 80)
        }
        loading = false
    }

    LaunchedEffect(repo) {
        // 首次进来自动跑一次，别让人对着空屏
        if (repo != null) generate()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        // ── 画像卡
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xxl))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xxl))
                .padding(CdsSpace.lg),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("我的情况", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = InkDark)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .background(BrandGreen)
                        .clickable {
                            haptic()
                            editing = true
                        }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                ) {
                    Text("修改", fontSize = CdsType.bodySm, color = Color.White)
                }
            }
            Spacer(Modifier.height(CdsSpace.sm))
            Text(
                buildList {
                    add("本科 ${profile.undergraduateTier.label}")
                    if (profile.major.isNotBlank()) add(profile.major)
                    add(if (profile.region.isBlank()) "地区不限" else profile.region)
                    add(if (profile.acceptMath) "接受数学" else "不考数学")
                    add("倾向${profile.ambition.label}")
                }.joinToString(" · "),
                fontSize = CdsType.caption,
                lineHeight = 17.sp,
                color = InkGray,
            )

            Spacer(Modifier.height(CdsSpace.md))

            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(BrandGreen)
                    .clickable {
                        haptic()
                        generate()
                    }
                    .padding(vertical = CdsSpace.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (loading) "正在匹配…" else "生成推荐",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.lg))

        // ── 分档结果：三栏切换，不再一路往下滑
        if (results.isEmpty() && !loading) {
            Text(
                "点「生成推荐」查看结果",
                fontSize = CdsType.bodySm,
                color = InkGray,
                modifier = Modifier.padding(vertical = CdsSpace.xxl),
            )
        } else {
            // 专业不对口的不要展示：这类条目要么是同一院校别的专业，
            // 要么评分被 -20 拖到底，留在列表里只是噪音。
            val matched = remember(results, profile.major) {
                if (profile.major.isBlank()) results
                else results.filter { r ->
                    r.school.majorName.contains(profile.major, true) ||
                        r.school.majorCode.startsWith(profile.major)
                }
            }

            val counts = Ambition.entries.associateWith { t ->
                matched.count { it.tier == t }
            }

            // 三栏（等宽，选中实心）
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(CardWhite).cdsTopHighlight()
                    .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
                    .padding(CdsSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs),
            ) {
                Ambition.entries.forEach { t ->
                    val on = tierTab == t
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(if (on) tierColor(t) else Color.Transparent)
                            .clickable {
                                haptic()
                                tierTab = t
                            }
                            .padding(vertical = CdsSpace.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                t.label,
                                fontSize = CdsType.body,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (on) Color.White else InkMid,
                            )
                            Spacer(Modifier.width(CdsSpace.xs))
                            Text(
                                "${counts[t] ?: 0}",
                                fontSize = CdsType.caption,
                                color = if (on) Color.White.copy(alpha = 0.8f) else InkGray,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.sm))
            Text(
                tierTab.hint,
                fontSize = CdsType.caption,
                color = InkGray,
            )
            Spacer(Modifier.height(CdsSpace.sm))

            val shown = matched.filter { it.tier == tierTab }
            if (shown.isEmpty()) {
                Text(
                    if (profile.major.isNotBlank())
                        "「${tierTab.label}」里没有对口「${profile.major}」的院校，换个档或放宽专业"
                    else
                        "「${tierTab.label}」暂无匹配结果",
                    fontSize = CdsType.bodySm,
                    lineHeight = 18.sp,
                    color = InkGray,
                    modifier = Modifier.padding(vertical = CdsSpace.xl),
                )
            } else {
                shown.forEach { r ->
                    RecommendCard(r)
                    Spacer(Modifier.height(CdsSpace.sm))
                }
            }

            Text(
                "共 ${matched.size} 条匹配 · 分数线与招生计划为示例数据，请以研招网和院校研究生院公告为准",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
                modifier = Modifier.padding(vertical = CdsSpace.sm),
            )
        }

        Spacer(Modifier.height(120.dp))
    }

    if (editing) {
        ProfileDialog(
            initial = profile,
            onDismiss = { editing = false },
            onConfirm = { p ->
                profile = p
                // 立刻落盘，刷新/切 Tab/杀进程都不会丢
                profileStore?.save(p)
                editing = false
                generate()
            },
        )
    }
}

/** 三档统一取色，徽标与分栏按钮共用 */
private fun tierColor(tier: Ambition): Color = when (tier) {
    Ambition.REACH -> CdsPalette.sharedFriendMenuDialToneRed
    Ambition.MATCH -> BrandGreen
    Ambition.SAFE -> CdsPalette.studytierColorToneBlue
}

/** 冲刺 / 稳妥 / 保底 徽标 */
@Composable
private fun TierBadge(tier: Ambition) {
    val color = tierColor(tier)
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.lg))
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
    ) {
        Text(
            tier.label,
            fontSize = CdsType.caption,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

/** 一条推荐 */
@Composable
private fun RecommendCard(r: Recommendation) {
    val s: SchoolItem = r.school
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
            .padding(CdsSpace.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.name,
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            // 评分：直接给数字，不藏在里面
            Text(
                "${r.score.score}",
                fontSize = CdsType.title,
                fontWeight = FontWeight.Bold,
                color = when {
                    r.score.score >= 70 -> BrandGreen
                    r.score.score >= 45 -> InkDark
                    else -> InkGray
                },
            )
        }

        Spacer(Modifier.height(CdsSpace.hairline))
        Text(
            "${s.majorCode} ${s.majorName} · ${s.tier.label}",
            fontSize = CdsType.bodySm,
            color = InkMid,
        )
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(
            "${s.province}${if (s.city != s.province && s.city.isNotBlank()) " · ${s.city}" else ""}",
            fontSize = CdsType.caption,
            color = InkGray,
        )

        if (s.tagList.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                s.tagList.forEach { tag ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(CdsRadius.md))
                            .background(if (tag.contains("自划线")) CdsPalette.studyErrorBannerBgRed.copy(alpha = 0.08f) else BrandGreenSoft)
                            .padding(horizontal = CdsSpace.xs, vertical = CdsSpace.hairline),
                    ) {
                        Text(
                            tag,
                            fontSize = CdsType.caption,
                            color = if (tag.contains("自划线")) CdsPalette.studyCatalogCardFgRed else BrandGreen,
                        )
                    }
                }
            }
        }

        // 数据行
        Spacer(Modifier.height(CdsSpace.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
            StatCell("去年校线", if (s.scoreLast > 0) "${s.scoreLast}" else "—")
            StatCell("前年校线", if (s.scorePrev > 0) "${s.scorePrev}" else "—")
            StatCell("拟招", if (s.quota > 0) "${s.quota}" else "—")
            StatCell("报录比", if (s.admitRatio > 0) String.format("%.1f", s.admitRatio) else "—")
        }

        // 理由 / 风险：只显示前两条，避免刷屏
        val notes = r.score.reasons.take(2) + r.score.warnings.take(2)
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.sm))
            Text(
                notes.joinToString(" · "),
                fontSize = CdsType.caption,
                lineHeight = 15.sp,
                color = if (r.score.warnings.isEmpty()) InkGray else CdsPalette.studyRecommendCardFgAmber,
            )
        }
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    Column {
        Text(value, fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
        Text(label, fontSize = CdsType.caption, color = InkGray)
    }
}

/** 画像编辑 */
@Composable
private fun ProfileDialog(
    initial: KaoyanProfile,
    onDismiss: () -> Unit,
    onConfirm: (KaoyanProfile) -> Unit,
) {
    var tier by remember { mutableStateOf(initial.undergraduateTier) }
    var major by remember { mutableStateOf(initial.major) }
    var region by remember { mutableStateOf(initial.region) }
    var acceptMath by remember { mutableStateOf(initial.acceptMath) }
    var ambition by remember { mutableStateOf(initial.ambition) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(20.dp)
                .heightIn(max = 640.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("我的情况", fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "用于判断冲刺/稳妥/保底，越准确建议越靠谱",
                fontSize = CdsType.caption,
                color = InkGray,
            )

            Spacer(Modifier.height(CdsSpace.lg))

            // 本科层次
            Text("本科院校层次", fontSize = CdsType.bodySm, color = InkMid)
            Spacer(Modifier.height(CdsSpace.sm))
            Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                SchoolTier.entries.forEach { t ->
                    PickRow(
                        label = t.label,
                        selected = tier == t,
                        onClick = { tier = t },
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            LabeledField("意向专业", major, "如 计算机 / 0812") { major = it }
            Spacer(Modifier.height(CdsSpace.sm))
            LabeledField("意向地区", region, "如 山东，留空为不限") { region = it }

            Spacer(Modifier.height(CdsSpace.md))

            Text("倾向", fontSize = CdsType.bodySm, color = InkMid)
            Spacer(Modifier.height(CdsSpace.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                Ambition.entries.forEach { a ->
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(if (ambition == a) InkDark else InkDark.copy(alpha = 0.05f))
                            .clickable { ambition = a }
                            .padding(vertical = CdsSpace.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            a.label,
                            fontSize = CdsType.body,
                            color = if (ambition == a) Color.White else InkMid,
                            fontWeight = if (ambition == a) FontWeight.Medium else FontWeight.Normal,
                        )
                    }
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            PickRow(
                label = if (acceptMath) "接受考数学" else "不考数学",
                selected = acceptMath,
                onClick = { acceptMath = !acceptMath },
            )

            Spacer(Modifier.height(CdsSpace.lg))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "取消", fontSize = CdsType.body, color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .clickable { onDismiss() }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                )
                Spacer(Modifier.width(CdsSpace.sm))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(BrandGreen)
                        .clickable {
                            onConfirm(
                                initial.copy(
                                    undergraduateTier = tier,
                                    major = major.trim(),
                                    region = region.trim(),
                                    acceptMath = acceptMath,
                                    ambition = ambition,
                                )
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = CdsSpace.sm),
                ) {
                    Text("应用", fontSize = CdsType.body, color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun PickRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (selected) BrandGreen.copy(alpha = 0.10f) else InkDark.copy(alpha = 0.04f))
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = CdsType.body,
            color = if (selected) BrandGreen else InkDark,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(RoundedCornerShape(CdsRadius.sm))
                    .background(BrandGreen)
            )
        }
    }
}

@Composable
private fun LabeledField(label: String, value: String, placeholder: String, onChange: (String) -> Unit) {
    Column {
        Text(label, fontSize = CdsType.bodySm, color = InkMid)
        Spacer(Modifier.height(CdsSpace.xs))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(InkDark.copy(alpha = 0.04f))
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        ) {
            StudyTextField(
                value = value,
                onValueChange = onChange,
                placeholder = placeholder,
                fontSize = CdsType.body,
            )
        }
    }
}
