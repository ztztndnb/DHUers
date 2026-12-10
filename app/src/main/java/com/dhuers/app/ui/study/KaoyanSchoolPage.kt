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
import com.dhuers.app.data.kaoyan.KaoyanRepository
import com.dhuers.app.data.kaoyan.Offering
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 考研择校。
 *
 * 只展示**真实存在**的字段：院校、学院、专业、学位类型、地区、2026 拟招生人数，
 * 以及双一流 / 自划线标记。这里刻意**不显示复试线和报录比** ——
 * 内置数据里这两个字段全是空的（0/1748），编一个数字比不显示更糟。
 *
 * 排序即「参考价值」：自划线 > 双一流 > 有研究生院 > 招生人数多。
 * 这是平台层级的粗略代理，不等于录取概率，界面上也这么写，不误导。
 */
@Composable
internal fun KaoyanSchoolPage(
    repo: KaoyanRepository?,
    haptic: () -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    var onlyDoubleFirst by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Offering>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    // 搜索放到 IO：1671 条过滤 + 936 条索引，主线程做会掉帧
    LaunchedEffect(keyword, onlyDoubleFirst, repo) {
        if (repo == null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        results = withContext(Dispatchers.IO) {
            repo.search(keyword, onlyDoubleFirst)
        }
        loading = false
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
                placeholder = "院校 / 专业 / 地区，如「北京」「计算机」",
                fontSize = CdsType.body,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(CdsSpace.sm))

        // ── 筛选 + 结果数
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip("只看双一流", onlyDoubleFirst) {
                haptic()
                onlyDoubleFirst = !onlyDoubleFirst
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (loading) "检索中…" else "${results.size} 个招生方向",
                fontSize = CdsType.caption,
                color = InkGray,
            )
        }

        Spacer(Modifier.height(CdsSpace.md))

        // ── 结果列表
        //
        // 这里**不能**用 LazyColumn：外层 StudyScreen 的内容区已经是
        // verticalScroll，LazyColumn 嵌进去会被测成无限高度，直接
        // 抛 "Vertically scrollable component was measured with an infinity
        // maximum height constraints" 闪退（真机 20:01:14 复现）。
        // 结果已截断到 200 条，用普通 Column 铺开、由外层统一滚动即可。
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            results.take(200).forEach { item ->
                OfferingCard(item)
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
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
            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
            color = if (on) Color.White else InkMid,
        )
    }
}

/** 一个招生方向 */
@Composable
private fun OfferingCard(o: Offering) {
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
                o.school,
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            if (o.region.isNotBlank()) {
                Text(o.region, fontSize = CdsType.caption, color = InkGray)
            }
        }

        Spacer(Modifier.height(CdsSpace.xs))

        Text(
            "${o.majorCode} ${o.majorName}" + if (o.degreeType.isNotBlank()) " · ${o.degreeType}" else "",
            fontSize = CdsType.bodySm,
            color = InkMid,
        )

        if (o.college.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.hairline))
            Text(o.college, fontSize = CdsType.caption, color = InkGray)
        }

        if (o.enrollment.isNotBlank()) {
            Spacer(Modifier.height(CdsSpace.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .background(BrandGreenSoft)
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                ) {
                    Text(
                        "2026 拟招 ${o.enrollment} 人",
                        fontSize = CdsType.caption,
                        color = BrandGreen,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/**
 * 院校库（不按专业筛的那种，用于先定城市/层次）。
 *
 * 与择校页分开：很多人第一步是「先圈城市和层次」，第二步才是看专业。
 */
@Composable
internal fun KaoyanSchoolListPage(
    repo: KaoyanRepository?,
    haptic: () -> Unit,
) {
    var keyword by remember { mutableStateOf("") }
    var onlyDoubleFirst by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<com.dhuers.app.data.kaoyan.School>>(emptyList()) }

    LaunchedEffect(keyword, onlyDoubleFirst, repo) {
        if (repo == null) return@LaunchedEffect
        rows = withContext(Dispatchers.IO) { repo.searchSchools(keyword, onlyDoubleFirst) }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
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
                CdsIcons.School,
                contentDescription = null,
                tint = InkGray,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(CdsSpace.sm))
            StudyTextField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = "院校名或省份",
                fontSize = CdsType.body,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(CdsSpace.sm))

        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip("只看双一流", onlyDoubleFirst) {
                haptic()
                onlyDoubleFirst = !onlyDoubleFirst
            }
            Spacer(Modifier.weight(1f))
            Text("${rows.size} 所", fontSize = CdsType.caption, color = InkGray)
        }

        Spacer(Modifier.height(CdsSpace.md))

        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            rows.take(300).forEach { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(CardWhite).cdsTopHighlight()
                        .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
                        .padding(CdsSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontSize = CdsType.title, fontWeight = FontWeight.Medium, color = InkDark)
                        Spacer(Modifier.height(CdsSpace.hairline))
                        Text(
                            buildList {
                                if (s.region.isNotBlank()) add(s.region)
                                if (s.department.isNotBlank()) add(s.department)
                            }.joinToString(" · "),
                            fontSize = CdsType.caption,
                            color = InkGray,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.xs)) {
                        if (s.selfMarking) TagBadge("自划线", CdsPalette.sharedFriendMenuDialToneRed)
                        if (s.doubleFirstClass) TagBadge("双一流", BrandGreen)
                    }
                }
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}

@Composable
private fun TagBadge(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(CdsRadius.lg))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
    ) {
        Text(text, fontSize = CdsType.caption, color = color, fontWeight = FontWeight.Medium)
    }
}
