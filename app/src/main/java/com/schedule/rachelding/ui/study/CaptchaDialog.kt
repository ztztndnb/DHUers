package com.schedule.rachelding.ui.study

import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.schedule.rachelding.ui.common.GlassDialog
import com.schedule.rachelding.ui.common.GlassDialogButton
import com.schedule.rachelding.ui.theme.cds.CdsBrand
import com.schedule.rachelding.ui.theme.cds.CdsPalette
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsRole
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsSurface
import com.schedule.rachelding.ui.theme.cds.CdsText
import com.schedule.rachelding.ui.theme.cds.CdsType

/** 教务验证码：聚焦输入、换图和提交由原回调处理。 */
@Composable
internal fun CaptchaDialog(
    image: ByteArray?,
    busy: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onCancel: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    // 自动聚焦：弹窗一出来就能直接打字
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
    }

    val bitmap = remember(image) {
        image?.let { bytes ->
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    GlassDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = "教务系统需要验证",
        description = "登录状态已保存，只是这次会话过期了。输入图中 4 位字符即可继续读取。",
        actions = {
            GlassDialogButton("取消", onClick = { onCancel() }, modifier = Modifier.weight(1f), enabled = !busy)
            val canSubmit = !busy && code.trim().length >= 4
            GlassDialogButton(
                "确定",
                onClick = { onSubmit(code.trim()) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = canSubmit,
                loading = busy,
            )
        },
    ) {
        // 在弹窗自己的窗口设置键盘缩放模式。
        val view = LocalView.current
        SideEffect {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            dialogWindow.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
            Text("验证码图片", fontSize = CdsType.label, color = CdsText.secondary)
            Row(
                Modifier.fillMaxWidth().clip(CdsRadius.shapeXl).background(CdsSurface.s1).padding(CdsSpace.sm),
                horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.weight(1f).height(64.dp)
                        .clip(CdsRadius.shapeXl)
                        .background(if (bitmap == null) CdsBrand.soft else Color.Transparent)
                        .clickable(enabled = !busy) { onRefresh() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "验证码，点击换一张",
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        )
                    } else if (busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = CdsBrand.ink)
                    } else {
                        Text("点击获取", fontSize = CdsType.bodySm, color = CdsBrand.ink)
                    }
                }
                GlassDialogButton("换一张", onClick = { onRefresh() }, enabled = !busy)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
            Text("验证码", fontSize = CdsType.label, color = CdsText.secondary)
            BasicTextField(
                value = code,
                onValueChange = {
                    code = it.filter(Char::isLetterOrDigit).take(6)
                },
                enabled = !busy,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = CdsType.titleLg,
                    fontWeight = FontWeight.Medium,
                    color = CdsText.primary,
                    letterSpacing = 6.sp,
                ),
                cursorBrush = SolidColor(CdsBrand.ink),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorationBox = { innerTextField ->
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CdsRadius.shapeXl)
                            .background(CdsSurface.s1).padding(horizontal = CdsSpace.lg, vertical = CdsSpace.md),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (code.isEmpty()) {
                            Text("输入图中字符", fontSize = CdsType.title, color = CdsText.secondary)
                        }
                        innerTextField()
                    }
                },
            )
            if (error != null) {
                Text(
                    error,
                    fontSize = CdsType.bodySm,
                    lineHeight = 18.sp,
                    color = CdsRole.danger,
                    modifier = Modifier.fillMaxWidth().clip(CdsRadius.shapeXl)
                        .background(CdsRole.dangerSoft).padding(CdsSpace.md),
                )
            }
        }
    }
}

/** 统一的错误提示条：只显示一次，读一眼就知道失败原因 */
@Composable
internal fun ErrorBanner(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(CdsPalette.studyErrorBannerBgRed.copy(alpha = 0.08f))
            .padding(CdsSpace.md),
    ) {
        Text(
            message,
            fontSize = CdsType.bodySm,
            lineHeight = 19.sp,
            color = CdsPalette.studyErrorBannerFgRed,
        )
        Spacer(Modifier.height(CdsSpace.sm))
        Row(
            Modifier
                .clip(RoundedCornerShape(CdsRadius.lg))
                .background(CdsPalette.studyErrorBannerBgRed)
                .clickable { onRetry() }
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        ) {
            Text("重试", fontSize = CdsType.bodySm, color = Color.White, fontWeight = FontWeight.Medium)
        }
    }
}
