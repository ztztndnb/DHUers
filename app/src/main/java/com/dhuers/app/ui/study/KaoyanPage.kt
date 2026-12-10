package com.dhuers.app.ui.study

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.kaoyan.KaoyanPlanStore
import com.dhuers.app.data.kaoyan.KaoyanRepository
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid

/**
 * 考研页。
 *
 * 三块内容按「先定学校、再看目录、最后排计划」的实际顺序组织，
 * 但只放两个 Tab：择校（内含院校库 + 专业目录切换）与备考规划。
 * 塞三个 Tab 会让顶部菜单栏和这条里层切换挤在一起，视觉上互相打架。
 */
@Composable
internal fun KaoyanPage(
    repo: KaoyanRepository?,
    scoreRepo: com.dhuers.app.data.kaoyan.SchoolScoreRepository?,
    profileStore: com.dhuers.app.data.kaoyan.KaoyanProfileStore? = null,
    planStore: KaoyanPlanStore?,
    notes: com.dhuers.app.data.local.StudyNoteStore?,
    haptic: () -> Unit,
) {
    // 0 = 择校  1 = 备考规划  2 = 便签
    var tab by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxWidth()) {
        // ── 里层分段控件
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
        ) {
            listOf("推荐", "目录", "规划", "便签").forEachIndexed { i, label ->
                val on = i == tab
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(if (on) BrandGreen else CardWhite)
                        .clickable {
                            haptic()
                            tab = i
                        }
                        .padding(vertical = CdsSpace.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = CdsType.bodySm,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) Color.White else InkMid,
                    )
                }
            }
        }

        Spacer(Modifier.height(CdsSpace.md))

        when (tab) {
            0 -> KaoyanRecommendPage(
                repo = scoreRepo,
                profileStore = profileStore,
                haptic = haptic,
            )
            1 -> KaoyanCatalogPage(repo = scoreRepo, haptic = haptic)
            2 -> KaoyanPlanPage(store = planStore, haptic = haptic)
            else -> StickyNoteWall(
                section = com.dhuers.app.data.local.StudySection.KAOYAN,
                notes = notes,
                haptic = haptic,
                title = "考研便签",
                hint = "目标院校线索、导师信息、每日任务，想到什么贴什么。",
            )
        }
    }
}

/**
 * 择校 Tab 内部再分「专业目录 / 院校库」。
 *
 * 为什么分两层而不是平铺：
 *   专业目录 1671 条（能看某校某专业招几人），
 *   院校库 936 条（能看地区、双一流、自划线）。
 *   两者查询维度不同，混在一个列表里会互相干扰。
 */
@Composable
private fun KaoyanSchoolTab(
    repo: KaoyanRepository?,
    haptic: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("专业目录", "院校库").forEachIndexed { i, label ->
                val on = i == mode
                Box(
                    Modifier
                        .clip(RoundedCornerShape(CdsRadius.panel))
                        .background(if (on) InkDark.copy(alpha = 0.06f) else Color.Transparent)
                        .clickable {
                            haptic()
                            mode = i
                        }
                        .padding(horizontal = CdsSpace.md, vertical = CdsSpace.xs),
                ) {
                    Text(
                        label,
                        fontSize = CdsType.bodySm,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) InkDark else InkGray,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text("数据：研招网 2026", fontSize = CdsType.caption, color = InkGray)
        }

        Spacer(Modifier.height(CdsSpace.sm))

        if (mode == 0) KaoyanSchoolPage(repo = repo, haptic = haptic)
        else KaoyanSchoolListPage(repo = repo, haptic = haptic)
    }
}
