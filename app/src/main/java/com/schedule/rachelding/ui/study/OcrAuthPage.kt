package com.schedule.rachelding.ui.study

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.OcrAuth

/**
 * 设备授权弹窗。
 *
 * 未授权时点「后台保持登录」的开关或齿轮就会弹它：
 * 显示本机编码与当前状态，可复制、可刷新。批准后关掉再点就能正常用。
 */
@Composable
fun OcrAuthDialog(
    state: OcrAuth.State,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("需要设备授权", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "「后台保持登录」需要设备授权后才能使用。把下面的编码发给管理员，" +
                        "批准后开关与设置即可正常打开。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("设备编码", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.code,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = {
                            runCatching {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("设备编码", state.code))
                            }
                        }) { Text("复制编码") }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("当前状态：${state.title}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (state.note.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(state.note, fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.error.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text("查询失败：${state.error}", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(onClick = onRefresh, shape = RoundedCornerShape(12.dp)) { Text("刷新状态") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("关闭") }
        },
    )
}
