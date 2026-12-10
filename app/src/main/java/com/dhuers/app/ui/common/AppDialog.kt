package com.dhuers.app.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dhuers.app.ui.theme.cds.CdsBorder
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsShadow
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsSurface
import com.dhuers.app.ui.theme.cds.CdsText
import com.dhuers.app.ui.theme.cds.CdsType

/**
 * App 自己的弹窗。
 *
 * 改造前全 App 的弹窗都是 Material 的默认 AlertDialog：淡紫底、蓝色文字按钮、
 * 和 App 的卡片材质不是一套。这里换成和验证码弹窗同一套做法：
 * Dialog + Surface + 圆角 + 发丝边 + 柔和投影，标题/正文用 CDS 字阶，
 * 明暗两套都跟着语义令牌走。
 *
 * 参数与 Material 的 AlertDialog 保持一致，所以 [AppAlertDialog] 和各处调用不用改。
 */
@Composable
fun CdsDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = CdsRadius.shapeXxl,
    containerColor: Color = CdsSurface.s2,
    iconContentColor: Color = CdsText.secondary,
    titleContentColor: Color = CdsText.primary,
    textContentColor: Color = CdsText.secondary,
    /** 兼容 Material 的签名；本实现用发丝边 + 投影表达层级，不用色调抬升 */
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(),
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        // 弹层自己的 Window 里同步系统栏图标明暗
        SyncSystemBarIcons()
        Surface(
            shape = shape,
            color = containerColor,
            border = BorderStroke(0.5.dp, CdsBorder.hairline),
            modifier = modifier.then(CdsShadow.popover(shape)),
        ) {
            Column(
                modifier = Modifier.padding(CdsSpace.xl),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.md),
            ) {
                icon?.let {
                    ProvideTextStyle(TextStyle(color = iconContentColor)) { it() }
                }
                title?.let {
                    ProvideTextStyle(
                        TextStyle(
                            color = titleContentColor,
                            fontSize = CdsType.titleLg,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    ) { it() }
                }
                text?.let {
                    ProvideTextStyle(
                        TextStyle(color = textContentColor, fontSize = CdsType.bodySm),
                    ) { it() }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}
