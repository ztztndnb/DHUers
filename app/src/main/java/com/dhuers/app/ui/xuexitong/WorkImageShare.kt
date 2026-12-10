package com.dhuers.app.ui.xuexitong

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * 作业图片的分享。
 *
 * 需求：把作答图片 / 老师批改图片通过微信发给别人。
 *
 * 实现要点：
 *  ① 微信不接收 `content://` 形式的图片流，也不接受 http URL，
 *     必须给出一个**真实文件**（FileProvider 授权的 content URI 才被允许）。
 *     所以这里先把图片字节落到 cacheDir/share/ 下的临时文件；
 *  ② FileProvider 的 authority 必须是 `包名.fileprovider`，
 *     且 provider_paths.xml 里要声明对应目录，否则接收方拿不到读权限；
 *  ③ 用 ACTION_SEND + MIME 类型 image 星号 交给系统，让用户自己选微信
 *     —— 直接 setPackage("com.tencent.mm") 在未安装时会抛异常，
 *     交给选择器更稳，也更符合用户预期；
 *  ④ 分享完不立刻删文件：微信是异步读取的，删早了会发出去一张空白图。
 *     临时文件放在 cacheDir，系统空间紧张时会自行清理。
 */
object WorkImageShare {

    /**
     * 分享单张图片。
     *
     * @param bytes 图片字节（调用方已有，避免重复下载）
     * @param fileName 建议文件名，不带扩展名也行
     * @return 成功提交分享返回 true
     */
    fun share(context: Context, bytes: ByteArray, fileName: String): Boolean {
        // 同步版本：给「已在后台线程」的调用方用。
        // UI 点击请用 shareAsync，否则写盘会卡住主线程。
        val file = writeToCache(context, bytes, fileName) ?: return false
        return runCatching {
            launchChooser(context, listOf(file))
            true
        }.getOrDefault(false)
    }

    /**
     * 异步分享单张：先把「解码+写盘+拉起选择器」全部挪到后台线程。
     *
     * 之前为什么卡：`share()` 直接在点击回调（主线程）里跑
     * `BitmapFactory.decodeByteArray` + `compress(PNG)`，
     * 一张几 MB 的作业照片要几百毫秒到几秒，期间界面完全无响应；
     * 点下去「没反应」，过一会儿选择器才突然弹出来，就是主线程被占死。
     *
     * 现在：解码/写盘在线程池里做，startActivity 回到主线程。
     */
    fun shareAsync(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        onFailure: ((String) -> Unit)? = null,
    ) {
        val app = context.applicationContext
        // 选择器必须用 Activity 上下文起，否则部分 ROM 会丢窗口动画；
        // 这里保留原 context 用于 startActivity，后台只做文件 IO。
        val uiContext = context
        Thread {
            val file = writeToCache(app, bytes, fileName)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (file == null) {
                    onFailure?.invoke("图片处理失败")
                    return@post
                }
                val ok = runCatching { launchChooser(uiContext, listOf(file)) }.isSuccess
                if (!ok) onFailure?.invoke("无法打开分享面板")
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * 把图片字节写到 cacheDir/share 下，返回文件；失败返回 null。
     *
     * ★ 不再 decode + 重新 compress。
     *   学习通给的就是标准 PNG/JPEG，原样落盘即可；
     *   重新编码既慢（主线程卡顿的主因），又会让图片变大（PNG 100% 质量）。
     *   文件扩展名按字节头判断，避免把 JPEG 存成 .png 导致部分应用不认。
     */
    private fun writeToCache(context: Context, bytes: ByteArray, fileName: String): File? =
        runCatching {
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val safeName = fileName
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .take(60)
                .ifBlank { "work_image_${System.currentTimeMillis()}" }
            val ext = detectExt(bytes)
            val file = File(dir, "$safeName.$ext")
            file.outputStream().use { it.write(bytes) }
            file
        }.getOrNull()

    /** 按文件头判断真实图片格式，给文件一个正确的扩展名。 */
    private fun detectExt(b: ByteArray): String = when {
        b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 0x50.toByte() -> "png"
        b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
        b.size >= 3 && b[0] == 0x47.toByte() && b[1] == 0x49.toByte() -> "gif"
        b.size >= 12 && b[8] == 0x57.toByte() && b[9] == 0x45.toByte() -> "webp"
        else -> "png"
    }

    /** 起系统分享选择器。调用方保证在主线程。 */
    private fun launchChooser(context: Context, files: List<File>) {
        val uris = files.map {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
        }
        if (uris.isEmpty()) return

        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val chooser = Intent.createChooser(send, "分享图片").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (context !is android.app.Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }


    /**
     * 分享**一组**图片（多图一起发）。
     *
     * 这是修掉「分享这组图片只发出第一张」的关键：
     * 单图用 ACTION_SEND + EXTRA_STREAM；多图必须用 ACTION_SEND_MULTIPLE +
     * EXTRA_STREAM(ArrayList<Uri>)，否则系统只会取第一个 URI。
     */
    fun shareGroup(context: Context, bytesList: List<ByteArray>, namePrefix: String): Boolean {
        // 同步版本：调用方自己保证在后台线程。UI 用 shareGroupAsync。
        if (bytesList.isEmpty()) return false
        if (bytesList.size == 1) return share(context, bytesList.first(), namePrefix)

        val files = ArrayList<File>()
        bytesList.forEachIndexed { i, bytes ->
            writeToCache(context, bytes, "${namePrefix}_${i + 1}")?.let { files += it }
        }
        if (files.isEmpty()) return false
        return runCatching {
            launchChooser(context, files)
            true
        }.getOrDefault(false)
    }

    /**
     * 异步分享一组图片。
     *
     * 与 [shareAsync] 同样的原因：多图时要把每张都落盘，
     * 在主线程做等于用户点了之后界面冻住，过很久才弹选择器 ——
     * 这正是用户反馈的「点分享会卡住，过一段时间才弹出来」。
     */
    fun shareGroupAsync(
        context: Context,
        bytesList: List<ByteArray>,
        namePrefix: String,
        onFailure: ((String) -> Unit)? = null,
    ) {
        if (bytesList.isEmpty()) {
            onFailure?.invoke("没有可分享的图片")
            return
        }
        val app = context.applicationContext
        val uiContext = context
        Thread {
            val files = ArrayList<File>()
            bytesList.forEachIndexed { i, bytes ->
                writeToCache(app, bytes, "${namePrefix}_${i + 1}")?.let { files += it }
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (files.isEmpty()) {
                    onFailure?.invoke("图片处理失败")
                    return@post
                }
                val ok = runCatching { launchChooser(uiContext, files) }.isSuccess
                if (!ok) onFailure?.invoke("无法打开分享面板")
            }
        }.apply { isDaemon = true }.start()
    }

    /** 分享原生渲染出的文字摘要（作业名 / 分数 / 链接），没有图片时用 */
    fun shareText(context: Context, title: String, body: String, link: String): Boolean =
        runCatching {
            val text = buildString {
                appendLine(title)
                if (body.isNotBlank()) appendLine(body)
                if (link.isNotBlank()) appendLine(link)
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text.trim())
            }
            val chooser = Intent.createChooser(send, "分享").apply {
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)

    /** 取一个可分享的 content URI（缩略图长按"保存/分享"时复用） */
    fun uriFor(context: Context, bytes: ByteArray): Uri? = runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "w${System.currentTimeMillis()}.png")
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}
