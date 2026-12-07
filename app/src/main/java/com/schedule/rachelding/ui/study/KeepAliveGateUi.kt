package com.schedule.rachelding.ui.study

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.schedule.rachelding.data.KeepAliveGate

/**
 * 未开通时的确认弹窗。只有「取消」和「申请」两个出口，
 * 不给「稍后再说」这类第三条路，避免用户点掉后再也找不到入口。
 */
@Composable
fun KeepAliveGateDialog(
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("需要申请开通", fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                "「后台保持登录」需要设备授权后才能开启。\n\n" +
                    "申请后你会得到一个设备编码，用赞赏码赞赏并在备注里填上它，" +
                    "管理员核实后即可开通。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
        },
        confirmButton = {
            Button(onClick = onApply, shape = RoundedCornerShape(12.dp)) { Text("申请") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("取消") }
        },
    )
}

/**
 * 申请页：设备编码 + 赞赏码 + 当前状态。
 *
 * 编码同时支持点按复制——用户要在赞赏备注里手动输入，
 * 手抄一串 UUID 基本等于让他放弃。
 */
@Composable
fun KeepAliveApplyPage(
    state: KeepAliveGate.State,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val zan = remember {
        runCatching {
            ctx.assets.open("zan.png").use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: runCatching {
            ctx.assets.open("zan.jpg").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }

    // 必须用 Dialog 承载：本页会被嵌进外层的可滚动容器里，
    // 直接用 Column(verticalScroll) 会被测成无限高度约束 → IllegalStateException 闪退。
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Text("开通后台保持登录", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "本设备编码如下。赞赏时把编码填进备注，审核通过后回到这里点一次「刷新状态」即可开启。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))

            // 编码块：点一下复制
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "设备编码",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.code.ifBlank { "----" },
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 4.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = {
                        runCatching {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("设备编码", state.code))
                        }
                    }) { Text("复制编码") }
                }
            }

            Spacer(Modifier.height(20.dp))

            // 赞赏码
            Text("赞赏码", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            if (zan != null) {
                Image(
                    bitmap = zan.asImageBitmap(),
                    contentDescription = "赞赏码",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(12.dp),
                        )
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(12.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "赞赏码待放入\n（assets/zan.png）",
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "赞赏备注里一定要填 ${state.code.ifBlank { "上面的编码" }}，否则无法核对。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))

            // 当前状态
            val statusText = when {
                state.granted -> "已开通"
                state.pending -> "等待审核"
                state.revoked -> "已停用"
                state.error.isNotBlank() -> "查询失败：${state.error}"
                else -> "尚未申请"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("状态：$statusText", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(12.dp))
                if (state.granted) {
                    Text("✔", fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("刷新状态") }
                Button(
                    onClick = onBack,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) { Text(if (state.granted) "完成" else "返回") }
            }

            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Spacer(Modifier.height(12.dp))
            Text(
                "审核通常几小时内完成。编码只与本设备绑定，" +
                    "换机后需要重新申请；同一台设备删除重装仍会保留原编码。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    }
}
