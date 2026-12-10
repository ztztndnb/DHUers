package com.dhuers.app.ui.common

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.IsDark
import com.dhuers.app.ui.theme.SageBg
import com.dhuers.app.ui.theme.cds.CdsBrand

/**
 * 通用卡片容器（CDS 化）。
 *
 * ── 从「纯色块」改成「有边界的薄片」────────────────────────────
 * 原来只有白底 + 圆角，在浅色画布上边界是「颜色跳变」，显得硬。
 * CDS 的做法是：底色微对比 + 0.5dp 发丝边 + 双层阴影，
 * 边界由细线和阴影共同定义，观感更薄、更沉。
 *
 * ── 圆角 20dp → CDS composer 档 ────────────────────────────────
 * 20dp 在原版对应「聊天输入框外框」，是最大的容器圆角。
 * 卡片用同档，与内部 12dp 控件形成同心关系。
 */
@Composable
internal fun LifeCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(com.dhuers.app.ui.theme.cds.CdsRadius.composer)
    Column(
        Modifier
            .fillMaxWidth()
            .then(com.dhuers.app.ui.theme.cds.CdsShadow.sm(shape))
            .clip(shape)
            .background(CardWhite).cdsTopHighlight()
            .border(
                0.5.dp,
                com.dhuers.app.ui.theme.cds.CdsBorder.hairline,
                shape,
            )
            .padding(20.dp),
        content = content,
    )
}

/** 卡片内联提示条：message 为空时不占位。 */
@Composable
internal fun ServiceMessage(
    message: String?,
    error: Boolean,
    retry: Boolean = false,
    busy: Boolean = false,
    onRetry: () -> Unit = {},
) {
    if (message == null) return
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(
                if (error) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.primaryContainer
            )
            .padding(CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message,
            color = if (error) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onPrimaryContainer,
            fontSize = CdsType.body,
            modifier = Modifier.weight(1f),
        )
        if (retry) TextButton(onClick = onRetry, enabled = !busy) { Text("重试", fontSize = CdsType.bodySm) }
    }
}

/** 欢迎流程沿用同一套配色，单独包一层 MaterialTheme。 */
@Composable
internal fun LifeTheme(kind: Color = Color.Unspecified, content: @Composable () -> Unit) {
    val primary = if (kind == Color.Unspecified) {
        if (IsDark) CdsBrand.onSoft else com.dhuers.app.ui.theme.BrandGreen
    } else {
        kind
    }
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = primary,
            surface = CardWhite,
            onSurface = InkDark,
            onSurfaceVariant = InkMid,
            background = SageBg,
            onBackground = InkDark,
        ),
        content = content,
    )
}
