package com.dhuers.app.ui.discover

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsRole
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dhuers.app.data.model.ChangeType
import com.dhuers.app.data.model.CourseChange
import com.dhuers.app.ui.MainViewModel
import com.dhuers.app.ui.stats.StatsContent
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 卡片底色：与统计区包裹框一致 */
private val CARD: Color get() = CdsPalette.sharedBgGray
private val TEXT_MAIN: Color get() = CdsPalette.sharedBgBlue
private val TEXT_SUB: Color get() = CdsPalette.sharedBgBlue2
private val TEXT_WEAK: Color get() = CdsPalette.sharedBgBlue3
private val INDIGO = CdsPalette.sharedGlassBottomBarToneBlue
private val GREEN_SOFT: Color get() = if (IsDark) CdsRole.successSoft else com.dhuers.app.ui.theme.TintSuccess
private val GREEN_DEEP: Color get() = CdsPalette.sharedBgGreen
private val AMBER_SOFT: Color get() = if (IsDark) CdsRole.warningSoft else com.dhuers.app.ui.theme.TintWarning
private val AMBER_DEEP: Color get() = if (IsDark) CdsPalette.sharedToneAmber else CdsRole.warning
private val RED_SOFT: Color get() = if (IsDark) CdsRole.dangerSoft else com.dhuers.app.ui.theme.TintDanger
private val RED_DEEP: Color get() = CdsPalette.sharedBgRed

/**
 * 课程表洞察：课程异动（置顶）+ 课表统计，由“我的”进入。
 * 整页 LazyColumn 滚动；课程异动与统计卡片统一使用统计区的 CARD 包裹框风格。
 */
@Composable
fun DiscoverScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val changes = state.courseChanges
    val loaded = state.courseChangesLoaded

    // 进入页面 / 一次同步结束后重新读取
    LaunchedEffect(state.syncing, state.backgroundSyncing, state.settings.lastSyncAt) {
        if (!state.syncing && !state.backgroundSyncing) {
            viewModel.loadCourseChanges()
        }
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            .statusBarsPadding()
    ) {
        item {
            onBack?.let { TextButton(onClick = it) { Text("返回", color = INDIGO) } }
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "课程表洞察",
                fontSize = CdsType.numLg,
                fontWeight = FontWeight.Bold,
                color = InkDark,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                "课程异动 · 课表统计",
                fontSize = CdsType.bodySm,
                color = TEXT_WEAK,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(top = CdsSpace.hairline),
            )
            Spacer(Modifier.height(CdsSpace.md))
        }

        // ---- 课程异动（置顶，CARD 包裹框）----
        item {
            Column(
                Modifier
                    .padding(horizontal = CdsSpace.lg)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xxl))
                    .background(CARD)
                    .padding(CdsSpace.lg)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        CdsIcons.SwapHoriz,
                        contentDescription = null,
                        Modifier.size(22.dp),
                        tint = INDIGO,
                    )
                    Spacer(Modifier.width(CdsSpace.sm))
                    Text("课程异动", fontSize = CdsType.title, fontWeight = FontWeight.Bold, color = TEXT_MAIN)
                }
                Text(
                    "课表同步时自动对比新旧课表，记录每处变化",
                    fontSize = CdsType.caption,
                    color = TEXT_WEAK,
                    modifier = Modifier.padding(top = CdsSpace.hairline),
                )
                Spacer(Modifier.height(CdsSpace.md))
                when {
                    state.syncing -> ChangeEmptyLine("正在同步课表…")
                    changes.isEmpty() -> ChangeEmptyLine(if (loaded) "暂无课程异动" else "正在读取…")
                    else -> {
                        Text(
                            "最近一次同步 · ${changes.size} 条变化",
                            fontSize = CdsType.caption,
                            color = TEXT_WEAK,
                            modifier = Modifier.padding(bottom = CdsSpace.sm),
                        )
                        changes.forEachIndexed { i, change ->
                            ChangeRow(change)
                            if (i != changes.lastIndex) {
                                Spacer(Modifier.height(CdsSpace.sm))
                            }
                        }
                        Text(
                            "仅保留最近一次同步检测到的变化；重新同步将自动更新",
                            fontSize = CdsType.caption,
                            color = TEXT_WEAK,
                            modifier = Modifier.padding(top = CdsSpace.sm),
                        )
                    }
                }
            }
        }

        // ---- 课表统计（迁移自原「统计」页）----
        item {
            Spacer(Modifier.height(CdsSpace.md))
            StatsContent(viewModel)
        }
    }
}

/** 异动卡内的空态行 */
@Composable
private fun ChangeEmptyLine(text: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            CdsIcons.SwapHoriz,
            null,
            Modifier.size(18.dp),
            tint = InkGray,
        )
        Spacer(Modifier.width(CdsSpace.sm))
        Text(text, fontSize = CdsType.bodySm, color = InkGray)
    }
}

/** 异动条目行：不带自身卡片底，由外层 CARD 包裹 */
@Composable
private fun ChangeRow(change: CourseChange) {
    val (badgeBg, badgeColor, badgeText) = when (change.type) {
        ChangeType.ADDED -> Triple(GREEN_SOFT, GREEN_DEEP, "新增")
        ChangeType.CHANGED -> Triple(AMBER_SOFT, AMBER_DEEP, "调整")
        ChangeType.REMOVED -> Triple(RED_SOFT, RED_DEEP, "取消")
        else -> Triple(com.dhuers.app.ui.theme.TintNeutral, TEXT_SUB, "变化")
    }
    val timeText = remember(change.detectedAt) {
        SimpleDateFormat("M.d HH:mm", Locale.CHINA).format(Date(change.detectedAt))
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(badgeBg)
                .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline)
        ) {
            Text(badgeText, fontSize = CdsType.caption, fontWeight = FontWeight.Medium, color = badgeColor)
        }
        Spacer(Modifier.width(CdsSpace.sm))
        Column(Modifier.weight(1f)) {
            Text(
                change.course,
                fontSize = CdsType.title,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                change.detail,
                fontSize = CdsType.bodySm,
                color = TEXT_SUB,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = CdsSpace.hairline),
            )
            Text(
                timeText,
                fontSize = CdsType.caption,
                color = TEXT_WEAK,
                modifier = Modifier.padding(top = CdsSpace.hairline),
            )
        }
    }
}
