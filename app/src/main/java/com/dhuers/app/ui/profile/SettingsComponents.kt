package com.dhuers.app.ui.profile

import androidx.compose.foundation.background
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsPalette
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsRole
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.theme.*

internal val DangerBg: Color get() = if (IsDark) CdsRole.danger.copy(alpha = 0.2f) else com.dhuers.app.ui.theme.TintDangerSoft
internal val DangerFg: Color get() = if (IsDark) CdsPalette.profileToneRed else CdsRole.danger

@Composable
internal fun SettingsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = BrandGreen, onPrimary = Color.White,
        surface = CardWhite, onSurface = InkDark, onSurfaceVariant = InkMid, background = SageBg, onBackground = InkDark), content = content)
}

@Composable
internal fun SettingsPage(title: String, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(appBackground()).statusBarsPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(horizontal = CdsSpace.lg).padding(top = CdsSpace.sm, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(CdsSpace.lg)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onClick = onBack) {
                Icon(CdsIcons.AutoMirroredArrowBack, "返回", tint = InkDark, modifier = Modifier.size(24.dp))
            }
            Text(title, color = InkDark, fontSize = if (onBack == null) 28.sp else 22.sp, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

@Composable
internal fun SettingsSection(title: String? = null, danger: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) Text(title, color = InkGray, fontSize = CdsType.body,
            modifier = Modifier.padding(start = CdsSpace.xs, top = CdsSpace.xs, bottom = CdsSpace.sm))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(CdsRadius.xxl)).background(if (danger) DangerBg else CardWhite), content = content)
    }
}

@Composable
internal fun SettingsItem(title: String, icon: ImageVector, subtitle: String? = null, value: String? = null,
    enabled: Boolean = true, danger: Boolean = false, divider: Boolean = false,
    valueColor: Color = InkGray, iconTint: Color = BrandGreen, onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit) {
    SettingsRow(title, icon, subtitle, enabled, danger, onClick, iconTint = iconTint, onLongClick = onLongClick) {
        if (value != null) Text(
            value,
            color = valueColor,
            fontSize = CdsType.caption,
            lineHeight = 15.sp,
            textAlign = TextAlign.End,
            maxLines = 2,
            modifier = Modifier.widthIn(max = 148.dp),
        )
        Spacer(Modifier.width(CdsSpace.hairline))
        Icon(CdsIcons.AutoMirroredKeyboardArrowRight, null, tint = if (danger) DangerFg else InkGray, modifier = Modifier.size(20.dp))
    }
    if (divider) SettingsDivider()
}

@Composable
internal fun SettingsSwitchItem(title: String, icon: ImageVector, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit,
    enabled: Boolean = true, divider: Boolean = false, subtitleColor: Color = InkGray) {
    SettingsRow(title, icon, subtitle, enabled, false, { onChange(!checked) }, subtitleColor) {
        Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = BrandGreen))
    }
    if (divider) SettingsDivider()
}

@Composable
internal fun AccountItem(title: String, icon: ImageVector, account: String, loggedIn: Boolean, busy: Boolean, onClick: () -> Unit, divider: Boolean = false) {
    SettingsRow(title, icon, account.ifBlank { "未登录" }, true, false, onClick) {
        val tint = if (loggedIn) BrandGreen else InkGray
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = BrandGreen)
        else Text(if (loggedIn) "已登录" else "未登录", color = tint, fontSize = CdsType.caption,
            modifier = Modifier.clip(RoundedCornerShape(CdsRadius.composer)).background(tint.copy(alpha = 0.10f)).padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs))
        Icon(CdsIcons.AutoMirroredKeyboardArrowRight, null, tint = InkGray, modifier = Modifier.size(20.dp))
    }
    if (divider) SettingsDivider()
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SettingsRow(title: String, icon: ImageVector, subtitle: String?, enabled: Boolean, danger: Boolean,
    onClick: () -> Unit, subtitleColor: Color = InkGray, iconTint: Color = BrandGreen,
    onLongClick: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().let { base ->
            if (onLongClick != null) base.combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
            else base.clickable(enabled = enabled, onClick = onClick)
        }.heightIn(min = if (subtitle == null) 56.dp else 72.dp)
        .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.sm), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
        Icon(icon, null, tint = (if (danger) DangerFg else iconTint).copy(alpha = if (enabled) 1f else .4f), modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = CdsType.title, fontWeight = FontWeight.Medium, color = if (danger) DangerFg else InkDark)
            if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = CdsType.bodySm, lineHeight = 17.sp, color = subtitleColor, modifier = Modifier.padding(top = CdsSpace.hairline))
        }
        trailing()
    }
}

@Composable
internal fun SettingsDivider() { HorizontalDivider(Modifier.padding(start = 52.dp), thickness = .5.dp, color = Hairline) }

@Composable
internal fun SettingsValue(label: String, value: String, valueColor: Color = InkGray) {
    Row(Modifier.fillMaxWidth().padding(CdsSpace.lg), horizontalArrangement = Arrangement.spacedBy(CdsSpace.md)) {
        Text(label, color = InkMid, fontSize = CdsType.body, modifier = Modifier.weight(1f))
        Text(value.ifBlank { "暂无信息" }, color = valueColor, fontSize = CdsType.body, modifier = Modifier.weight(1.5f))
    }
}

@Composable
internal fun SettingsHint(text: String, error: Boolean = false) {
    // 说明文字：独立成块，不再贴着卡片边缘。
    // 旧写法只有 4dp 横向内边距，正文几乎顶到边框，读起来局促；
    // 现在给 16dp 外边距 + 12dp 内边距 + 轻底色 + 圆角，
    // 视觉上作为一个「注释块」存在，和上方的开关行明确分层。
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CdsSpace.lg, vertical = CdsSpace.xs)
            .clip(RoundedCornerShape(CdsRadius.xl))
            .background(
                if (error) MaterialTheme.colorScheme.errorContainer.copy(alpha = .35f)
                else if (IsDark) com.dhuers.app.ui.theme.CardWhite else com.dhuers.app.ui.theme.FillRaised
            )
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
    ) {
        Text(
            text,
            color = if (error) MaterialTheme.colorScheme.error else InkGray,
            fontSize = CdsType.bodySm,
            lineHeight = 19.sp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun StudentAvatar(name: String, large: Boolean = false) {
    Box(Modifier.size(if (large) 76.dp else 52.dp).clip(CircleShape).background(BrandGreen), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).ifBlank { "学" }, color = Color.White, fontSize = if (large) 30.sp else 22.sp, fontWeight = FontWeight.Bold)
    }
}
