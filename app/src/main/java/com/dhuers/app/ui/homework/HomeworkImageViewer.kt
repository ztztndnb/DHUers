package com.dhuers.app.ui.homework

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.ViewCompat
import com.dhuers.app.ui.common.emilTap
import com.dhuers.app.ui.theme.cds.CdsIcons

/**
 * 全屏查看作业图片。
 *
 * 行为：
 *   · 宽度铺满、保持比例（不拉伸不裁切）
 *   · 双指缩放 1~5 倍；放大后平移限制在图片范围内，拖不到黑边外面
 *   · 1 倍时单指左右滑切换上一张 / 下一张
 *   · 点图片以外的黑色区域或右上角关闭按钮退出；返回键同样退出
 */
@Composable
fun HomeworkImageViewer(
    images: List<String>,
    startIndex: Int,
    loader: suspend (String) -> ByteArray,
    onClose: () -> Unit,
) {
    if (images.isEmpty()) return
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            val controller = ViewCompat.getWindowInsetsController(view) ?: return@SideEffect
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }

        val pager = rememberPagerState(
            initialPage = startIndex.coerceIn(0, images.size - 1),
            pageCount = { images.size },
        )
        var zoomed by remember { mutableStateOf(false) }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pager,
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ZoomablePage(
                    url = images[page],
                    loader = loader,
                    onClose = onClose,
                ) { z -> zoomed = z }
            }

            // 顶部页码 + 右上角关闭按钮
            Box(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    "${pager.currentPage + 1} / ${images.size}",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .emilTap(onTap = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = CdsIcons.Close,
                        contentDescription = "关闭",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** 单张图：按比例居中、双指缩放、放大后平移限制在图片内。 */
@Composable
private fun ZoomablePage(
    url: String,
    loader: suspend (String) -> ByteArray,
    onClose: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    var bytes by remember(url) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(url) {
        if (url.isNotBlank()) bytes = runCatching { loader(url) }.getOrNull()
    }
    val bmp = remember(bytes) {
        bytes?.takeIf { it.isNotEmpty() }?.let {
            runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }
                .getOrNull()?.asImageBitmap()
        }
    }

    var scale by remember(url) { mutableStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var imgW by remember(url) { mutableStateOf(0f) }
    var imgH by remember(url) { mutableStateOf(0f) }

    LaunchedEffect(scale) { onZoomChanged(scale > 1.02f) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 5f)
        scale = next
        if (next <= 1.02f) {
            offset = Offset.Zero
        } else {
            val maxX = (imgW * (next - 1f)) / 2f
            val maxY = (imgH * (next - 1f)) / 2f
            offset = Offset(
                (offset.x + panChange.x).coerceIn(-maxX, maxX),
                (offset.y + panChange.y).coerceIn(-maxY, maxY),
            )
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .transformable(state = transformState, canPan = { scale > 1.02f }),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onClose() } },
        )

        if (bmp != null) {
            BoxWithConstraints(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                val imgRatio = bmp.width.toFloat() / bmp.height.toFloat()
                val boxRatio = maxWidth.value / maxHeight.value
                val w = if (imgRatio >= boxRatio) maxWidth else maxHeight * imgRatio
                val h = if (imgRatio >= boxRatio) maxWidth / imgRatio else maxHeight
                Image(
                    bitmap = bmp,
                    contentDescription = "作业图片",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(w, h)
                        .onSizeChanged {
                            imgW = it.width.toFloat()
                            imgH = it.height.toFloat()
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        )
                        .pointerInput(Unit) { detectTapGestures { } },
                )
            }
        } else {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.75f),
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
