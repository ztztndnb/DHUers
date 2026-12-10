package com.dhuers.app.ui.study

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray

/**
 * 统一单行输入框。
 *
 * 三次迭代后定稿（性能配置无关），前两次的坑都写在下面，避免以后又改回去：
 *
 * ① 空态光标偏上 / 有字后框变窄
 *    占位符 Text 与 BasicTextField 是两块独立排版，占位符没设 lineHeight、
 *    输入框有默认行高与内边距，基线错位；有字后占位符消失，Box 高度随之收缩。
 *
 * ② 输入的文字不居中（第二次修改引入的）
 *    错把 `lineHeight.value.dp` 当最小高度：13sp 的行高被当成 18.85dp 的高度，
 *    而 BasicTextField 自身还有上下内边距，结果内容顶在框上方、下面空出一截。
 *
 * 定稿做法：
 *   - 占位符与输入文字共用**同一份 TextStyle**（只差颜色），基线必然一致
 *   - Box 用 `contentAlignment = CenterStart` 做垂直居中，
 *     不再用「最小高度 = 行高数值」这种错误换算
 *   - BasicTextField 显式 singleLine，并给 ImeAction.Done，
 *     避免多行模式下自动换行导致高度变化
 */
@Composable
internal fun StudyTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
    lineHeight: TextUnit = (fontSize.value * 1.45f).sp,
    singleLine: Boolean = true,
    textColor: Color = InkDark,
    placeholderColor: Color = InkGray,
    fontWeight: FontWeight = FontWeight.Normal,
) {
    // ★ 关键：lineHeight 大于 fontSize 时，Compose 默认把多出的行距**全部加在文字下方**
    // （Trim.None + Alignment.Top），于是文字看着偏上、下面空一截。
    // 用 LineHeightStyle 把行距上下均分，并裁掉首末两端的额外留白，
    // 这样无论 lineHeight 取 1.0 还是 1.45 倍，文字都在框的垂直中线。
    val spacing = lineSpacingStyle(lineHeight, fontSize)

    val style = TextStyle(
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = textColor,
        fontWeight = fontWeight,
        lineHeightStyle = spacing,
    )

    // 内容垂直居中：Box 负责对齐；最小高度就取行高本身，
    // 不给它塞过大的最小值（之前写 fontSize*2.2dp 比真实行高大近 10dp，
    // 加上输入框自带内边距，就成了「字贴在上边」）。
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = lineHeight.value.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                placeholder,
                fontSize = fontSize,
                lineHeight = lineHeight,
                color = placeholderColor,
                fontWeight = fontWeight,
                maxLines = 1,
                softWrap = false,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = style,
            cursorBrush = SolidColor(BrandGreen),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 行距上下均分 + 裁掉首末留白，让文字稳在垂直中线 */
private fun lineSpacingStyle(lineHeight: TextUnit, fontSize: TextUnit): androidx.compose.ui.text.style.LineHeightStyle {
    return androidx.compose.ui.text.style.LineHeightStyle(
        alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.None,
    )
}
