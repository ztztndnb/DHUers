package com.schedule.rachelding.ui.study

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 「后台保持登录」不可用说明。
 *
 * ★ 原先是设备授权弹窗（设备编码 + 赞赏审核 + 状态查询）。
 *   授权服务端已不可达（de2.nodaroo.fun:26020 连不上，8s 超时），
 *   且该功能本身已下线，故改为纯说明页：不再请求网络、不再展示设备编码与状态。
 *   恢复时把本函数的 state/onRefresh 参数加回来，并在 StudySections 里恢复
 *   LaunchedEffect { authState = OcrAuth.query(appCtx) } 即可，data/OcrAuth.kt 未改动。
 */
@Composable
fun OcrAuthDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val zan = remember {
        runCatching { ctx.assets.open("zan.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
            ?: runCatching { ctx.assets.open("zan.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("此功能暂不可用", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    "后台保持登录（成绩自动刷新）暂不可用。\n对此 App 满意的话，欢迎赞助。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(12.dp))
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
                        "赞赏码加载失败",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("知道了") }
        },
    )
}
