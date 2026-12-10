package com.schedule.rachelding.ui.study

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.schedule.rachelding.data.ScoreCache
import com.schedule.rachelding.data.UrpRepository
import com.schedule.rachelding.data.dhu.DhuRepository
import com.schedule.rachelding.data.dhu.DhuResult
import com.schedule.rachelding.data.dhu.DhuSession
import com.schedule.rachelding.data.local.DHU_BASE_URL
import com.schedule.rachelding.data.local.StudyNoteStore
import com.schedule.rachelding.data.local.StudySection
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.login.DhuCasLoginSheet
import com.schedule.rachelding.ui.theme.FillSubtle
import com.schedule.rachelding.ui.theme.Hairline
import com.schedule.rachelding.ui.theme.InkGray
import com.schedule.rachelding.ui.theme.cds.CdsIcons
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 东华大学成绩区（5.0 制绩点与全学期筛选）。
 *
 * 交互与 URP 保持一致：进入时优先秒开本地缓存，仅在用户主动刷新时发起联网抓取；
 * 若教务会话失效则弹出全屏 CAS 认证页，认证完成后自动续抓并整表覆盖本账号缓存。
 */
@Composable
internal fun DhuScoreSection(
    dhu: DhuRepository?,
    cache: ScoreCache?,
    haptic: () -> Unit,
    baseUrl: String = DHU_BASE_URL,
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<UrpRepository.ScoreItem>>(emptyList()) }
    var fetchedAt by remember { mutableLongStateOf(0L) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showLogin by remember { mutableStateOf(false) }
    /** 当前选中的学期键；空串表示展示「全部」学期 */
    var selectedTerm by remember { mutableStateOf("") }

    // 按当前缓存命名空间读取本地快照，避免切学校或换账号后混用旧成绩
    LaunchedEffect(cache, cache?.scope) {
        val (cached, at) = withContext(Dispatchers.IO) {
            cache?.loadScores() ?: (emptyList<UrpRepository.ScoreItem>() to 0L)
        }
        // 避免登录后刚切完 scope 并发起刷新时，异步回填把新状态覆盖掉
        if (!loading) {
            items = cached
            fetchedAt = at
        }
    }

    fun fetch() {
        if (loading) return
        if (dhu == null) {
            error = "东华教务模块未初始化"
            return
        }
        loading = true
        error = null
        scope.launch {
            try {
                when (val res = dhu.fetchScores()) {
                    is DhuResult.Ok -> {
                        val (saved, at) = withContext(Dispatchers.IO) {
                            syncDhuCacheScope(cache, dhu, baseUrl)
                            // 东华成绩接口每次拉取全学期完整快照，必须整表覆盖以清除退课或旧数据
                            cache?.saveScores(res.data, source = "dhu", merge = false)
                            cache?.loadScores() ?: (res.data to System.currentTimeMillis())
                        }
                        items = saved
                        fetchedAt = if (at > 0L) at else System.currentTimeMillis()
                        error = null
                    }
                    is DhuResult.NeedsLogin -> {
                        showLogin = true
                    }
                    is DhuResult.Error -> {
                        error = res.message
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                error = e.message ?: "获取东华成绩失败"
            } finally {
                loading = false
            }
        }
    }

    Column {
        StudyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardSectionTitle(
                    icon = CdsIcons.EmojiEvents,
                    title = "成绩单",
                    trailing = if (items.isNotEmpty()) "${items.size} 门" else "",
                )
                Spacer(Modifier.weight(1f))
                IconAction(
                    icon = CdsIcons.Refresh,
                    label = "刷新",
                    onClick = {
                        haptic()
                        fetch()
                    },
                )
            }

            // 固定 20dp 高度占位，避免无时间戳与有时间戳切换时下方内容抖动
            Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
                if (fetchedAt > 0L) {
                    Text(
                        "更新于 ${formatStudyTime(fetchedAt)}",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            if (loading) {
                LoadingRow("正在从东华教务获取历年成绩…")
            }

            error?.let { msg ->
                ErrorBanner(msg) {
                    haptic()
                    fetch()
                }
                Spacer(Modifier.height(CdsSpace.md))
            }

            if (items.isNotEmpty()) {
                // 将「未知」垫底，避免其 Unicode 码位在降序排列时抢占最新学期位置
                val terms = remember(items) {
                    items.map { termKey(it.term) }
                        .distinct()
                        .sortedByDescending { key -> if (key == "未知") "" else key }
                }
                val activeTerm = selectedTerm.takeIf { it.isNotBlank() && it in terms }.orEmpty()
                val shownItems = remember(items, activeTerm) {
                    if (activeTerm.isEmpty()) items else items.filter { termKey(it.term) == activeTerm }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                ) {
                    TermChip(
                        label = "全部",
                        selected = activeTerm.isEmpty(),
                        onClick = {
                            haptic()
                            selectedTerm = ""
                        },
                    )
                    terms.forEach { key ->
                        TermChip(
                            label = termLabel(key),
                            selected = activeTerm == key,
                            onClick = {
                                haptic()
                                selectedTerm = key
                            },
                        )
                    }
                }

                Spacer(Modifier.height(CdsSpace.md))

                DhuScoreOverview(remember(shownItems) { dhuScoreStatsOf(shownItems) })
                Spacer(Modifier.height(CdsSpace.xs))
                val scopeLabel = if (activeTerm.isEmpty()) "全部学期" else termLabel(activeTerm)
                Text(
                    "$scopeLabel 共 ${shownItems.size} 门",
                    fontSize = CdsType.caption,
                    color = InkGray,
                )
                Spacer(Modifier.height(CdsSpace.sm))

                Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                Spacer(Modifier.height(CdsSpace.xs))
                shownItems.forEachIndexed { index, item ->
                    if (index > 0) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                    }
                    ScoreRow(item)
                }
            } else if (!loading) {
                HintBlock(
                    title = "暂无东华成绩",
                    desc = "点击刷新连接东华教务拉取全学期成绩",
                    action = "立即刷新",
                    onAction = {
                        haptic()
                        fetch()
                    },
                )
            }
        }
    }

    if (showLogin && dhu != null) {
        DhuCasLoginDialog(
            dhu = dhu,
            onSuccess = { session ->
                // 认证拿到学号后立即收窄缓存命名空间，确保本次落盘与下次冷启动命中同一份文件
                cache?.scope = ScoreCache.scopeOf(baseUrl, session.studentCode)
                showLogin = false
                fetch()
            },
            onDismiss = { showLogin = false },
        )
    }
}

/**
 * 东华 5.0 制成绩概览卡片：按教务官方 SFJRJD / SFJXF 标记统计均分、绩点、已获学分与通过数。
 */
@Composable
private fun DhuScoreOverview(stats: DhuScoreStats) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(FillSubtle)
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        OverviewCell(
            value = if (stats.gpaCredit > 0) format1(stats.gpaWeightedAverage) else "—",
            label = "计绩点均分",
        )
        OverviewCell(
            value = stats.weightedGpa?.let { format2(it) } ?: "—",
            label = "东华绩点",
        )
        OverviewCell(
            value = if (stats.earnedCredit > 0) format1(stats.earnedCredit) else "—",
            label = "已获学分",
        )
        OverviewCell(
            value = if (stats.passCount + stats.failCount > 0) {
                "${stats.passCount}/${stats.passCount + stats.failCount}"
            } else "—",
            label = "通过",
        )
    }
    if (stats.excludedFromGpaCount > 0) {
        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "另有 ${stats.excludedFromGpaCount} 门标记为不计绩点，未计入均分与绩点",
            fontSize = CdsType.caption,
            color = InkGray,
        )
    }
    if (stats.unknownCount > 0) {
        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "另有 ${stats.unknownCount} 门为等级制或非数值成绩，未计入均分与绩点",
            fontSize = CdsType.caption,
            color = InkGray,
        )
    }
}

/**
 * 东华大学考试安排区：读取当前学期考场并按开考时间升序展示，下方复用考试便签墙。
 */
@Composable
internal fun DhuExamSection(
    dhu: DhuRepository?,
    cache: ScoreCache?,
    notes: StudyNoteStore?,
    haptic: () -> Unit,
    baseUrl: String = DHU_BASE_URL,
) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<UrpRepository.ExamItem>>(emptyList()) }
    var fetchedAt by remember { mutableLongStateOf(0L) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showLogin by remember { mutableStateOf(false) }

    LaunchedEffect(cache, cache?.scope) {
        val (cached, at) = withContext(Dispatchers.IO) {
            cache?.loadExams() ?: (emptyList<UrpRepository.ExamItem>() to 0L)
        }
        if (!loading) {
            items = sortExams(cached)
            fetchedAt = at
        }
    }

    fun fetch() {
        if (loading) return
        if (dhu == null) {
            error = "东华教务模块未初始化"
            return
        }
        loading = true
        error = null
        scope.launch {
            try {
                when (val res = dhu.fetchExams()) {
                    is DhuResult.Ok -> {
                        val sorted = sortExams(res.data)
                        val at = withContext(Dispatchers.IO) {
                            syncDhuCacheScope(cache, dhu, baseUrl)
                            cache?.saveExams(sorted, source = "dhu")
                            cache?.loadExams()?.second ?: System.currentTimeMillis()
                        }
                        items = sorted
                        fetchedAt = if (at > 0L) at else System.currentTimeMillis()
                        error = null
                    }
                    is DhuResult.NeedsLogin -> {
                        showLogin = true
                    }
                    is DhuResult.Error -> {
                        error = res.message
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                error = e.message ?: "获取东华考场信息失败"
            } finally {
                loading = false
            }
        }
    }

    Column {
        StudyCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardSectionTitle(
                    icon = CdsIcons.School,
                    title = "考试安排",
                    trailing = if (items.isNotEmpty()) "${items.size} 场" else "",
                )
                Spacer(Modifier.weight(1f))
                IconAction(
                    icon = CdsIcons.Refresh,
                    label = "刷新",
                    onClick = {
                        haptic()
                        fetch()
                    },
                )
            }

            Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
                if (fetchedAt > 0L) {
                    Text(
                        "更新于 ${formatStudyTime(fetchedAt)}",
                        fontSize = CdsType.caption,
                        color = InkGray,
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.md))

            if (loading) {
                LoadingRow("正在从东华教务获取考场安排…")
            }

            error?.let { msg ->
                ErrorBanner(msg) {
                    haptic()
                    fetch()
                }
                Spacer(Modifier.height(CdsSpace.md))
            }

            if (items.isNotEmpty()) {
                items.forEachIndexed { index, item ->
                    if (index > 0) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                    }
                    ExamRow(item)
                }
            } else if (!loading) {
                HintBlock(
                    title = "暂无已发布的考场安排",
                    desc = "当前学期考场安排尚未公布，或点击刷新重新查询",
                    action = "立即刷新",
                    onAction = {
                        haptic()
                        fetch()
                    },
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        StickyNoteWall(
            section = StudySection.EXAM,
            notes = notes,
            haptic = haptic,
            title = "考试便签",
            hint = "复习重点、要带的证件、找辅导员问的事…",
        )
    }

    if (showLogin && dhu != null) {
        DhuCasLoginDialog(
            dhu = dhu,
            onSuccess = { session ->
                cache?.scope = ScoreCache.scopeOf(baseUrl, session.studentCode)
                showLogin = false
                fetch()
            },
            onDismiss = { showLogin = false },
        )
    }
}

/**
 * 全屏承载东华 CAS 登录覆盖层，复用统一认证页并在认证后回到当前学习页续抓。
 */
@Composable
private fun DhuCasLoginDialog(
    dhu: DhuRepository,
    onSuccess: (DhuSession) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        SyncSystemBarIcons()
        DhuCasLoginSheet(
            dhu = dhu,
            onSuccess = onSuccess,
            onDismiss = onDismiss,
        )
    }
}

/** 仅在已持有东华学号时同步更新 ScoreCache 命名空间，避免写回空账号分区。 */
private fun syncDhuCacheScope(
    cache: ScoreCache?,
    dhu: DhuRepository,
    baseUrl: String,
) {
    val studentCode = dhu.cachedSession()?.studentCode.orEmpty()
    if (studentCode.isNotBlank()) {
        cache?.scope = ScoreCache.scopeOf(baseUrl, studentCode)
    }
}
