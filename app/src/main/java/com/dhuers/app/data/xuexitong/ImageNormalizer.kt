package com.dhuers.app.data.xuexitong

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * 上传前的图片规范化。
 *
 * ── 为什么必须做 ────────────────────────────────────────────────
 * 学习通答案区用的是 UE(ueditor) 编辑器。它对 <img> 的排版规则是：
 *
 *   · 有 width / height 属性 → 直接按属性排版，容器多宽不管
 *   · 只有 max-width:100%    → 不重新测量，高度塌成默认值
 *
 * 第二条是「图片只显示中间一条」的真正原因：
 * 竖版 A4 照片按容器宽度算出来的高度应该在 800px 以上，
 * 但 UE 不知道这个高度，按默认高度排版 → 上下都被裁掉，只露中间横条。
 * 网页版和 App 版用的是同一套渲染逻辑，所以两边一模一样。
 *
 * 解决：本地先把图转成 JPEG 并算出真实像素尺寸，
 * 再把 width / height 直接写进 <img> 属性里，让两端都能算对高度。
 *
 * ── 顺带解决的三个坑 ────────────────────────────────────────────
 * 1) 文件名/MIME 写死 png，但相册里多是 JPEG/HEIC —— 服务端转存时按
 *    PNG 解码 JPEG 字节，有概率直接截断。这里统一转成真正的 JPEG。
 * 2) 手机原图动辄 4000x3000，学习通有尺寸上限，超限时它是裁切不是缩放。
 *    这里把最长边压到 1600，既清晰又远低于上限。
 * 3) 相机照片带 EXIF 旋转，不处理会上传成躺着的样子。
 */
object ImageNormalizer {

    /** 最长边上限。1600 在手机上放大看手写笔记仍然清晰。 */
    private const val MAX_EDGE = 1600

    /** JPEG 质量。92 基本无可见损失，体积约为原图一半。 */
    private const val QUALITY = 92

    data class Normalized(
        /** JPEG 字节 */
        val bytes: ByteArray,
        /** 处理后真实宽度（px） */
        val width: Int,
        /** 处理后真实高度（px） */
        val height: Int,
    ) {
        /** 宽高比，用于写 CSS aspect-ratio 兜底 */
        val ratio: Float get() = if (height <= 0) 1f else width.toFloat() / height
    }

    /**
     * 把任意图片 URI 规范化成 JPEG 并算出真实尺寸。
     *
     * 解码失败（文件损坏、格式不支持、Uri 失效）时返回 null，
     * 由调用方决定是报错还是退回原始字节。
     */
    fun normalize(ctx: Context, uri: Uri): Normalized? = runCatching {
        // ── 阶段一：只读边界，算出采样率（避免 4000x3000 直接 OOM）
        //
        // ★ 这里有个极容易踩的坑：
        //   inJustDecodeBounds=true 时 decodeStream 的设计就是**返回 null**，
        //   它只负责把尺寸填进 opts。所以绝不能写成
        //       openInputStream(uri)?.use { decodeStream(...) } ?: return null
        //   —— use 的返回值是 null，?: 会立刻命中，整个函数直接返回 null。
        //   判断只看 opts.outWidth / outHeight。
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val probe = ctx.contentResolver.openInputStream(uri) ?: return null
        probe.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        val sample = sampleSize(opts.outWidth, opts.outHeight)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val body = ctx.contentResolver.openInputStream(uri) ?: return null
        var bmp: Bitmap = body.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        // 2) EXIF 旋转
        bmp = applyExif(ctx, uri, bmp)

        // 3) 最长边压到 MAX_EDGE
        bmp = scaleDown(bmp)

        // 4) 转 JPEG
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        val bytes = out.toByteArray()
        val w = bmp.width
        val h = bmp.height
        bmp.recycle()
        if (bytes.isEmpty()) return null
        Normalized(bytes, w, h)
    }.getOrNull()

    /** 2 的幂采样率，保证解码后不低于目标尺寸。 */
    private fun sampleSize(w: Int, h: Int): Int {
        var s = 1
        var longEdge = max(w, h)
        while (longEdge / 2 >= MAX_EDGE) {
            longEdge /= 2
            s *= 2
        }
        return s
    }

    private fun applyExif(ctx: Context, uri: Uri, src: Bitmap): Bitmap {
        val orientation = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                ExifInterface(ins).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return src
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            if (rotated != src) src.recycle()
            rotated
        }.getOrDefault(src)
    }

    private fun scaleDown(src: Bitmap): Bitmap {
        val longEdge = max(src.width, src.height)
        if (longEdge <= MAX_EDGE) return src
        val k = MAX_EDGE.toFloat() / longEdge
        val w = (src.width * k).toInt().coerceAtLeast(1)
        val h = (src.height * k).toInt().coerceAtLeast(1)
        return runCatching {
            val scaled = Bitmap.createScaledBitmap(src, w, h, true)
            if (scaled != src) src.recycle()
            scaled
        }.getOrDefault(src)
    }

    /**
     * 生成学习通能正确排版的 img 标签。
     *
     * 关键：width / height 必须是真实像素值，不能省略。
     *
     *   只写 max-width:100% 时 UE 不测量高度，竖图只显示中间一条（实测）。
     *   写上真实 width/height 后，UE 会按比例算出显示高度，两端都完整显示。
     *
     *   同时保留 max-width:100%;height:auto，让图在小屏上自动缩到容器宽度，
     *   而 height:auto 又能保证缩放后不拉伸。
     */
    fun imgTag(url: String, w: Int, h: Int): String {
        val ratio = if (h <= 0) 1f else w.toFloat() / h
        return "<img src=\"$url\" width=\"$w\" height=\"$h\" " +
            "style=\"max-width:100%;height:auto;aspect-ratio:$w/$h;\" " +
            "data-w=\"$w\" data-h=\"$h\" data-ratio=\"$ratio\" />"
    }
}
