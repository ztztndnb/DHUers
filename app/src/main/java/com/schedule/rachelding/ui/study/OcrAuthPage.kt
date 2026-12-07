package com.schedule.rachelding.ui.study

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedule.rachelding.data.OcrAuth

/**
 * 设备授权弹窗（含赞赏码）。
 *
 * 未授权时点「后台保持登录」的开关或齿轮就会弹它：
 * 顶部说明、设备编码（可复制）、赞赏码图片、当前状态、刷新按钮。
 */
@Composable
fun OcrAuthDialog(
    state: OcrAuth.State,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val zan = remember {
        runCatching { ctx.assets.open("zan.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
            ?: runCatching { ctx.assets.open("zan.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("需要设备授权", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "此功能因成本问题仅供内测用户使用。请赞赏时备注编码，等待管理员人工审核。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(12.dp))

                // 设备编码
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("设备编码（赞赏备注里填这个）", fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.code,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                        )
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = {
                            runCatching {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("设备编码", state.code))
                            }
                        }) { Text("复制编码") }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 赞赏码
                if (zan != null) {
                    Image(
                        bitmap = zan.asImageBitmap(),
                        contentDescription = "赞赏码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp),
                    )
                } else {
                    Text(
                        "（赞赏码加载失败，请直接联系管理员）",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text("当前状态：${state.title}", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (state.note.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(state.note, fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.error.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text("查询失败：${state.error}", fontSize = 11.sp,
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
