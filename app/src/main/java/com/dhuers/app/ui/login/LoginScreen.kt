package com.dhuers.app.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dhuers.app.data.local.DHU_BASE_URL
import com.dhuers.app.data.local.SCHOOL_PRESETS
import com.dhuers.app.ui.MainViewModel
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.BrandGreenSoft
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.SageBg
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.cdsTopHighlight

@Composable
fun LoginScreen(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Box(
        Modifier
            .fillMaxSize()
            .background(SageBg)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CdsSpace.xl)
        ) {
            Spacer(Modifier.height(40.dp))

            Box(
                Modifier.size(64.dp).clip(CircleShape).background(BrandGreenSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CdsIcons.CalendarMonth,
                    contentDescription = null,
                    tint = BrandGreen,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(CdsSpace.md))
            Text("DHUers", fontSize = CdsType.numLg, fontWeight = FontWeight.Bold, color = InkDark)
            Text("登录东华大学本科教务系统，导入本学期课表", fontSize = CdsType.body, color = InkMid)
            Spacer(Modifier.height(CdsSpace.xl))

            TeachingLoginForm(viewModel)

            Spacer(Modifier.height(CdsSpace.md))
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.md),
            ) {
                TextButton(onClick = { viewModel.reopenWelcome() }, enabled = !state.loginBusy) {
                    Text("欢迎与初次设置", fontSize = CdsType.bodySm, color = InkMid)
                }
                // 避免冷启动登录页按钮文案含「跳过」，防止全局开屏跳广告规则误点进入访客模式
                TextButton(onClick = { viewModel.enterGuestMode() }, enabled = !state.loginBusy) {
                    Text("暂不登录", fontSize = CdsType.bodySm, color = InkGray)
                }
            }
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "仅保存系统级加密会话，不保存教务密码，\n课表数据直连东华大学教务系统获取",
                fontSize = CdsType.caption,
                lineHeight = 16.sp,
                color = InkGray,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun TeachingLoginForm(viewModel: MainViewModel, submitLabel: String = "前往东华统一身份认证登录") {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val school = SCHOOL_PRESETS.first()

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.composer))
            .background(CardWhite).cdsTopHighlight()
            .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
            .padding(20.dp)
    ) {
        Text(
            "学校",
            fontSize = CdsType.caption,
            fontWeight = FontWeight.Medium,
            color = InkMid,
            modifier = Modifier.padding(bottom = CdsSpace.xs),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(CdsRadius.xl))
                .background(BrandGreenSoft.copy(alpha = 0.45f))
                .border(0.5.dp, CdsBorder.hairline, RoundedCornerShape(CdsRadius.xl))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                CdsIcons.School,
                contentDescription = null,
                tint = BrandGreen,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(CdsSpace.sm))
            Text(
                school.name,
                fontSize = CdsType.body,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(CdsRadius.sm))
                    .background(BrandGreenSoft)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    school.short,
                    fontSize = CdsType.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandGreen,
                )
            }
        }

        Spacer(Modifier.height(CdsSpace.md))
        Text(
            "通过东华大学统一身份认证网页登录，支持学号密码与企业微信扫码，密码不保存在应用内。",
            fontSize = CdsType.bodySm,
            lineHeight = 19.sp,
            color = InkMid,
        )

        state.loginError?.let {
            Spacer(Modifier.height(CdsSpace.sm))
            Text(it, fontSize = CdsType.bodySm, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(CdsSpace.lg))
        Button(
            onClick = { viewModel.beginDhuLogin(state.settings.baseUrl.ifBlank { DHU_BASE_URL }) },
            enabled = !state.loginBusy && !state.syncing,
            shape = RoundedCornerShape(CdsRadius.composer),
            colors = ButtonDefaults.buttonColors(containerColor = BrandGreen, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(submitLabel, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold)
        }
    }
}
