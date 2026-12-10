package com.dhuers.app.ui.ujing

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import com.dhuers.app.ui.theme.cds.CdsRole
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.common.SyncSystemBarIcons

/**
 * U净 手机号登录。
 *
 * 与 Tgu 内的教务登录完全隔离：U净 是消费账号，走自己的网关与 token。
 * 验证码 60 秒倒计时，支持语音验证码兜底。
 */
@Composable
internal fun UJingLoginDialog(s: UJingUiState, model: UJingViewModel) {
    val phoneFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = { if (!s.loginBusy) model.closeLogin() },
        properties = DialogProperties(decorFitsSystemWindows = false),
    ) {
        SyncSystemBarIcons()
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .border(0.5.dp, com.dhuers.app.ui.theme.cds.CdsBorder.hairline, RoundedCornerShape(CdsRadius.composer))
                .padding(CdsSpace.xl),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(CdsRadius.xl)).background(UJingSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(CdsIcons.PhoneAndroid, null, tint = UJingInk, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.height(CdsSpace.md))
            Text("登录 U净", fontSize = CdsType.titleLg, fontWeight = FontWeight.Bold, color = InkDark)
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                "使用 U净 手机号登录，用于取水、洗浴、吹风与洗衣",
                fontSize = CdsType.bodySm, lineHeight = 18.sp, color = InkMid,
            )
            Spacer(Modifier.height(CdsSpace.lg))

            // 手机号
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .background(if (IsDark) Color.White.copy(alpha = 0.06f) else com.dhuers.app.ui.theme.FillFaint)
                    .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
            ) {
                if (s.loginPhone.isEmpty()) Text("手机号", fontSize = CdsType.title, color = InkGray)
                BasicTextField(
                    value = s.loginPhone,
                    onValueChange = model::setLoginPhone,
                    singleLine = true,
                    enabled = !s.loginBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    textStyle = TextStyle(fontSize = CdsType.title, color = InkDark),
                    cursorBrush = SolidColor(UJingInk),
                    modifier = Modifier.fillMaxWidth().focusRequester(phoneFocus),
                )
            }

            Spacer(Modifier.height(CdsSpace.sm))

            // 验证码 + 发送按钮
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(if (IsDark) Color.White.copy(alpha = 0.06f) else com.dhuers.app.ui.theme.FillFaint)
                        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
                ) {
                    if (s.loginCaptcha.isEmpty()) Text("短信验证码", fontSize = CdsType.title, color = InkGray)
                    BasicTextField(
                        value = s.loginCaptcha,
                        onValueChange = model::setLoginCaptcha,
                        singleLine = true,
                        enabled = !s.loginBusy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(fontSize = CdsType.title, color = InkDark, letterSpacing = 2.sp),
                        cursorBrush = SolidColor(UJingInk),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.width(CdsSpace.sm))
                Column(
                    Modifier
                        .width(96.dp)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .background(
                            if (s.captchaCountdown > 0 || s.loginBusy) InkGray.copy(alpha = 0.15f) else UJingSoft
                        )
                        .clickable(enabled = s.captchaCountdown == 0 && !s.loginBusy) {
                            model.sendCaptcha()
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        if (s.captchaCountdown > 0) "${s.captchaCountdown}s" else "获取验证码",
                        fontSize = CdsType.bodySm,
                        fontWeight = FontWeight.Medium,
                        color = if (s.captchaCountdown > 0) InkGray else UJingInk,
                    )
                }
            }

            // 错误提示
            if (s.loginError != null) {
                Spacer(Modifier.height(CdsSpace.sm))
                Text(s.loginError, fontSize = CdsType.bodySm, lineHeight = 18.sp, color = com.dhuers.app.ui.theme.cds.CdsRole.danger)
            }

            Spacer(Modifier.height(20.dp))

            UJingPrimaryButton(
                text = if (s.loginBusy) "登录中…" else "登录",
                enabled = s.loginPhone.length == 11 && s.loginCaptcha.isNotBlank(),
                busy = s.loginBusy,
                onClick = model::doLogin,
            )

            Spacer(Modifier.height(CdsSpace.sm))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "收不到短信？用语音验证码",
                    fontSize = CdsType.caption, color = UJingInk,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .clickable(enabled = s.captchaCountdown == 0 && !s.loginBusy) {
                            model.sendCaptcha(voice = true)
                        }
                        .padding(vertical = CdsSpace.xs),
                )
                Text(
                    "取消",
                    fontSize = CdsType.bodySm, color = InkMid,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .clickable(enabled = !s.loginBusy) { model.closeLogin() }
                        .padding(vertical = CdsSpace.xs),
                )
            }
        }
    }

    LaunchedEffect(Unit) { runCatching { phoneFocus.requestFocus() } }
}
