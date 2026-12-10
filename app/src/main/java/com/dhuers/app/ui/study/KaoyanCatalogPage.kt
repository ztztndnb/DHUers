package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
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
import com.dhuers.app.data.kaoyan.SchoolItem
import com.dhuers.app.data.kaoyan.SchoolScoreRepository
import com.dhuers.app.data.kaoyan.SchoolTier
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid

/**
 * 招生目录。
 *
 * 数据换成 schools.json（870 条 / 301 个专业），不再用之前的 408 专项集。
 * 原因很直接：408 那份只覆盖 9 个计算机专业，搜「机械」只能命中
 * 学院名里带机械的 2 条，看着像坏了，其实是数据范围不够。
 * 现在换成跨专业数据集，机械有 13 条、计算机 17 条，检索才符合直觉。
 */
@Composable
internal fun KaoyanCatalogPage(
    repo: SchoolScoreRepository?,
    haptic: () -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    var tier by remember { mutableStateOf<SchoolTier?>(null) }
    var rows by remember { mutableStateOf<List<SchoolItem>>(emptyList()) }

    LaunchedEffect(keyword, tier, repo) {
        rows = repo?.search(keyword, tier) ?: emptyList()
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        // ── 搜索框
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                CdsIcons.Search,
                contentDescription = null,
                tint = InkGray,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(CdsSpace.sm))
            StudyTextField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = "专业 / 院校 / 省份，如「机械」「北京」",
                fontSize = CdsType.body,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(CdsSpace.sm))

        // ── 层次筛选（可取消）
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs),
        ) {
            TierChip("全部", tier == null) {
                haptic()
                tier = null
            }
            listOf(SchoolTier.C9, SchoolTier.PROJECT_985, SchoolTier.PROJECT_211).forEach { t ->
                TierChip(t.label, tier == t) {
                    haptic()
                    tier = if (tier == t) null else t
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.sm))

        Text("${rows.size} 条", fontSize = CdsType.caption, color = InkGray)

        Spacer(Modifier.height(CdsSpace.sm))

        if (rows.isEmpty()) {
            Text(
                if (keyword.isBlank()) "没有数据" else "没找到「$keyword」，试试「机械」「计算机」「北京」",
                fontSize = CdsType.bodySm,
                lineHeight = 18.sp,
                color = InkGray,
                modifier = Modifier.padding(vertical = CdsSpace.xxl),
            )
        } else {
            // 用普通 Column：外层 StudyScreen 已 verticalScroll，
            // 这里再放 LazyColumn 会触发无限高度约束闪退（踩过）。
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
            ) {
                rows.take(200).forEach { s ->
                    CatalogCard(s)
                }
            }
        }

        Spacer(Modifier.height(120.dp))
    }
}

@Composable
private fun TierChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(if (on) BrandGreen else CardWhite)
            .clickable { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            label,
            fontSize = CdsType.bodySm,
            color = if (on) Color.White else InkMid,
            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

/** 一条目录记录 */
@Composable
private fun CatalogCard(s: SchoolItem) {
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
            if (s.tierRaw.isNotBlank()) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .background(tierBg(s.tier))
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                ) {
                    Text(s.tier.label, fontSize = CdsType.caption, color = tierFg(s.tier))
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.xs))
        Text(
            "${s.majorCode} ${s.majorName}",
            fontSize = CdsType.body,
            color = InkMid,
        )
        Spacer(Modifier.height(CdsSpace.hairline))
        Text(
            s.province + if (s.city.isNotBlank() && s.city != s.province) " · ${s.city}" else "",
            fontSize = CdsType.caption,
            color = InkGray,
        )

        Spacer(Modifier.height(CdsSpace.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.lg)) {
            SmallStat("去年校线", if (s.scoreLast > 0) "${s.scoreLast}" else "—")
            SmallStat("招生名额", if (s.quota > 0) "${s.quota}" else "—")
            SmallStat("报考人数", if (s.applicants > 0) "${s.applicants}" else "—")
        }

        if (s.tagList.isNotEmpty()) {
            Spacer(Modifier.height(CdsSpace.sm))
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
    }
}

@Composable
private fun SmallStat(label: String, value: String) {
    Column {
        Text(value, fontSize = CdsType.body, fontWeight = FontWeight.SemiBold, color = InkDark)
        Text(label, fontSize = CdsType.caption, color = InkGray)
    }
}

private fun tierBg(t: SchoolTier): Color = when (t) {
    SchoolTier.C9 -> CdsPalette.sharedFriendMenuDialToneRed.copy(alpha = 0.1f)
    SchoolTier.PROJECT_985 -> CdsPalette.studytierBgToneAmber.copy(alpha = 0.1f)
    SchoolTier.PROJECT_211 -> BrandGreenSoft
    SchoolTier.DOUBLE_FIRST_CLASS -> BrandGreenSoft
    SchoolTier.REGULAR -> Color.Black.copy(alpha = 0.04f)
}

private fun tierFg(t: SchoolTier): Color = when (t) {
    SchoolTier.C9 -> CdsPalette.sharedFriendMenuDialToneRed
    SchoolTier.PROJECT_985 -> CdsPalette.studytierBgToneAmber
    SchoolTier.PROJECT_211 -> BrandGreen
    SchoolTier.DOUBLE_FIRST_CLASS -> BrandGreen
    SchoolTier.REGULAR -> InkGray
}
