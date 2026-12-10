package com.dhuers.app.ui.login

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.SageBg

/**
 * 登录后的首次课表获取进度页：进度条 + 实时日志，获取完成才进入主界面。
 * 失败时停留本页，提供「重试」与「跳过（用缓存进入）」。
 */
@Composable
fun FetchProgressScreen(
    logs: List<String>,
    failed: Boolean,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    skipLabel: String = "跳过进入",
) {
    // 日志区自动滚到最底部（最新一条始终可见）
    val logScroll = rememberScrollState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) logScroll.animateScrollTo(logScroll.maxValue)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(SageBg)
            .statusBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xl)
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(CdsSpace.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (failed) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(com.dhuers.app.ui.theme.TintDanger),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        CdsIcons.ErrorOutline,
                        contentDescription = null,
                        tint = CdsPalette.loginFetchProgressSFgRed,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(Modifier.height(CdsSpace.md))
                Text("课表获取失败", fontSize = CdsType.display, fontWeight = FontWeight.Bold, color = InkDark)
                Text("请检查网络与账号密码后重试", fontSize = CdsType.body, color = InkMid)
            } else {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(com.dhuers.app.ui.theme.BrandGreenSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        CdsIcons.CloudDownload,
                        contentDescription = null,
                        tint = BrandGreen,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.height(CdsSpace.md))
                Text("正在获取课表", fontSize = CdsType.display, fontWeight = FontWeight.Bold, color = InkDark)
                Text("正在从教务系统同步最新课表，请稍候", fontSize = CdsType.body, color = InkMid)
            }

            Spacer(Modifier.height(CdsSpace.lg))
            if (!failed) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = BrandGreen,
                    trackColor = com.dhuers.app.ui.theme.TintSuccess,
                )
            } else {
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.fillMaxWidth(),
                    color = CdsPalette.loginFetchProgressSFgRed,
                    trackColor = com.dhuers.app.ui.theme.TintSuccess,
                )
            }

            // 实时日志（最新在底部，自动滚动）
            Spacer(Modifier.height(CdsSpace.md))
            // 实时日志：可滚动 + 可长按复制。
            //
            // 原来三处问题，导致看不到完整诊断：
            //   1. .height(132.dp) 写在 .verticalScroll() **之后** ——
            //      高度约束加在滚动容器外面，内容被硬裁，手指滑不动；
            //   2. logs.takeLast(8) —— 只渲染最后 8 条，
            //      「登录诊断」这种多行 JSON 直接被截掉大半；
            //   3. 没有 SelectionContainer —— 文字选不中，复制不了。
            //
            // 现在顺序改成 height -> verticalScroll，滚动容器有确定高度才滚得动；
            // 条数放宽到 40；外层套 SelectionContainer，长按即可选中复制。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(com.dhuers.app.ui.theme.TintSuccess),
            ) {
                SelectionContainer {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(logScroll)
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                    ) {
                        val shown = remember(logs) { logs.takeLast(40) }
                        shown.forEachIndexed { i, line ->
                            Text(
                                line,
                                fontSize = CdsType.caption,
                                lineHeight = 16.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (i == shown.lastIndex) InkDark else InkGray,
                                fontWeight = if (i == shown.lastIndex) FontWeight.Medium else FontWeight.Normal,
                            )
                            Spacer(Modifier.height(CdsSpace.hairline))
                        }
                    }
                }
            }

            if (failed) {
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onSkip,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(CdsRadius.xl),
                    ) {
                        Text(skipLabel, color = InkMid)
                    }
                    Spacer(Modifier.size(12.dp))
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(CdsRadius.xl),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGreen),
                    ) {
                        Text("重试")
                    }
                }
            } else {
                Spacer(Modifier.height(CdsSpace.lg))
                CircularProgressIndicator(
                    color = BrandGreen,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
