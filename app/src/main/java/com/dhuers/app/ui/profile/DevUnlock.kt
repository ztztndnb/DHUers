package com.dhuers.app.ui.profile

import androidx.compose.foundation.layout.Column
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsRole
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.local.DevFlagsState
import com.dhuers.app.ui.common.AppAlertDialog
import com.dhuers.app.ui.theme.InkMid

/**
 * 开发者模式口令框。
 *
 * 两个入口共用：关于页顶部长按、设置列表里「关于」那一行长按。
 * 口令在 [DevFlagsState.PASSWORD]，改那一处即可。
 */
@Composable
internal fun DevUnlockDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var pwd by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("开发者模式", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "输入口令后可在「高级设置」里打开隐藏功能（例如「回家」日历）。",
                    fontSize = CdsType.bodySm, color = InkMid, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(CdsSpace.sm))
                OutlinedTextField(
                    value = pwd,
                    onValueChange = { pwd = it; error = false },
                    singleLine = true,
                    isError = error,
                    placeholder = { Text("口令") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error) {
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text("口令不对", fontSize = CdsType.caption, color = CdsRole.danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (DevFlagsState.unlock(pwd)) {
                    android.widget.Toast.makeText(ctx, "开发者模式已开启", android.widget.Toast.LENGTH_SHORT).show()
                    onDismiss()
                } else {
                    error = true
                }
            }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
