package com.dhuers.app.data.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.dhuers.app.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 本地位备份与恢复。
 *
 * 只做一件事：把应用私有目录里「值得带走」的东西打成一个 zip，能原样放回去。
 *
 * 为什么不按模块拆成一堆小文件：
 *   本 App 的数据面很散 —— 课表在 files/schedule_cache.json 与 schedule_terms/，
 *   笔记/收藏/工具栏各自一个 json，而设置与账户在 files/datastore 的 preferences_pb 里。
 *   它们全都落在同一个 filesDir 下，所以「按目录整体打包」就是最不会漏的做法，
 *   再加一份 manifest 记账，恢复时按 schemaVersion 判断兼容性。
 *
 * 打包内容：filesDir 下所有常规文件，排除 backups/ 自己（不然包会越滚越大）。
 * 单个文件上限 8MB、总量上限 60MB，超了跳过并在结果里说明。
 *
 * 恢复后必须重启进程：DataStore 在内存里有缓存，只覆盖文件不会生效。
 */
class BackupManager(private val context: Context) {

    companion object {
        /** 备份包格式版本。加字段不用动它，改语义才需要 +1 */
        const val SCHEMA_VERSION = 1

        private const val DIR_NAME = "backups"
        private const val MANIFEST = "manifest.json"
        private const val META_FILE = "backup_meta.json"
        private const val MAX_FILE_BYTES = 8L * 1024 * 1024
        private const val MAX_TOTAL_BYTES = 60L * 1024 * 1024
        /** 最多留几份，超了从最旧的删 */
        private const val KEEP = 8
        /** 自动备份间隔 */
        private const val AUTO_INTERVAL_MS = 24L * 60 * 60 * 1000

        private val stampFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

        fun formatTime(ms: Long): String =
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(ms))

        fun formatSize(bytes: Long): String = when {
            bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
            bytes >= 1024 -> "%d KB".format(bytes / 1024)
            else -> "$bytes B"
        }
    }

    /** 列表项：名称、时间、大小、来源版本、是否含账户 */
    data class Entry(
        val file: File,
        val createdAt: Long,
        val sizeBytes: Long,
        val appVersion: String,
        val schemaVersion: Int,
        val fileCount: Int,
        val includesAccounts: Boolean,
        val auto: Boolean,
    ) {
        val title: String get() = if (auto) "自动备份" else "手动备份"
    }

    data class Result(val ok: Boolean, val message: String, val needRestart: Boolean = false)

    private val dir: File get() = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    // ── 读列表 ────────────────────────────────────────────────────────────

    fun list(): List<Entry> = dir.listFiles { f -> f.isFile && f.name.endsWith(".zip") }
        ?.mapNotNull { readEntry(it) }
        ?.sortedByDescending { it.createdAt }
        .orEmpty()

    private fun readEntry(file: File): Entry? = runCatching {
        ZipFile(file).use { zip ->
            val e = zip.getEntry(MANIFEST) ?: return@use null
            val o = JSONObject(zip.getInputStream(e).readBytes().toString(Charsets.UTF_8))
            Entry(
                file = file,
                createdAt = o.optLong("createdAt", file.lastModified()),
                sizeBytes = file.length(),
                appVersion = o.optString("appVersionName"),
                schemaVersion = o.optInt("schemaVersion", 0),
                fileCount = o.optInt("fileCount", 0),
                includesAccounts = o.optBoolean("includesAccounts", true),
                auto = o.optBoolean("auto", false),
            )
        }
    }.getOrNull()

    // ── 备份 ──────────────────────────────────────────────────────────────

    /**
     * 生成一份备份。
     *
     * @param auto           自动备份（名称前缀 auto-，界面上单独标记）
     * @param includeAccounts 是否包含 files/datastore（设置、教务/学习通/U净的登录态）
     */
    suspend fun create(auto: Boolean = false, includeAccounts: Boolean = true): Result =
        withContext(Dispatchers.IO) {
            runCatching {
                val name = (if (auto) "auto-" else "backup-") + stampFormat.format(Date()) + ".zip"
                val out = File(dir, name)
                var count = 0
                var total = 0L
                var skipped = 0
                ZipOutputStream(out.outputStream().buffered()).use { zos ->
                    collect(includeAccounts).forEach { (rel, file) ->
                        if (total + file.length() > MAX_TOTAL_BYTES) {
                            skipped++
                            return@forEach
                        }
                        runCatching {
                            zos.putNextEntry(ZipEntry(rel))
                            file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                            count++
                            total += file.length()
                        }.onFailure { skipped++ }
                    }
                    val manifest = JSONObject()
                        .put("schemaVersion", SCHEMA_VERSION)
                        .put("createdAt", System.currentTimeMillis())
                        .put("appVersionName", BuildConfig.VERSION_NAME)
                        .put("appVersionCode", BuildConfig.VERSION_CODE)
                        .put("fileCount", count)
                        .put("includesAccounts", includeAccounts)
                        .put("auto", auto)
                    zos.putNextEntry(ZipEntry(MANIFEST))
                    zos.write(manifest.toString().toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                prune()
                val tail = if (skipped > 0) "，跳过 $skipped 个（超限或读取失败）" else ""
                Result(true, "已备份 $count 个文件 · ${formatSize(out.length())}$tail")
            }.getOrElse { Result(false, "备份失败：${it.message}") }
        }

    /** filesDir 下的常规文件；跳过 backups 自身与超限文件 */
    private fun collect(includeAccounts: Boolean): List<Pair<String, File>> {
        val root = context.filesDir
        val out = ArrayList<Pair<String, File>>()
        root.walkTopDown()
            .onEnter { it == root || it.name != DIR_NAME }
            .filter { it.isFile && it.length() <= MAX_FILE_BYTES }
            .forEach { f ->
                val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
                // 不含账户时，把 DataStore 整块排除：设置与登录态都在里面
                if (!includeAccounts && rel.startsWith("datastore/")) return@forEach
                out += rel to f
            }
        // ★ SharedPreferences 在 dataDir/shared_prefs，不在 filesDir ——
        //   学习通 cookie、开发者开关这些都存这儿，只打 filesDir 会漏掉。
        //   包里统一放 sp/ 前缀，恢复时按前缀写回原位置。
        val spDir = File(context.dataDir, "shared_prefs")
        if (includeAccounts) {
            spDir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }?.forEach { f ->
                if (f.length() <= MAX_FILE_BYTES) out += ("sp/" + f.name) to f
            }
        }
        return out
    }

    // ── 恢复 ──────────────────────────────────────────────────────────────

    suspend fun restore(file: File): Result = withContext(Dispatchers.IO) {
        runCatching {
            var schema = 0
            var appVersion = ""
            var count = 0
            ZipFile(file).use { zip ->
                val me = zip.getEntry(MANIFEST)
                    ?: return@withContext Result(false, "这不是本 App 的备份（缺 manifest）")
                val meta = JSONObject(zip.getInputStream(me).readBytes().toString(Charsets.UTF_8))
                schema = meta.optInt("schemaVersion", 0)
                appVersion = meta.optString("appVersionName")
                if (schema > SCHEMA_VERSION) {
                    return@withContext Result(
                        false,
                        "备份来自更新的版本（schema $schema），当前只支持到 $SCHEMA_VERSION",
                    )
                }
                // 恢复前先给现在的数据留一份，恢复错了还能退回来
                create(auto = true, includeAccounts = true)

                val root = context.filesDir
                val names = zip.entries().toList()
                names.forEach { e ->
                    if (e.isDirectory || e.name == MANIFEST) return@forEach
                    val rel = e.name.replace('\\', '/')
                    if (rel.contains("..") || rel.startsWith("/")) return@forEach
                    if (rel.startsWith("$DIR_NAME/")) return@forEach
                    val target = if (rel.startsWith("sp/")) {
                        File(File(context.dataDir, "shared_prefs"), rel.removePrefix("sp/"))
                    } else {
                        File(root, rel)
                    }
                    target.parentFile?.mkdirs()
                    runCatching {
                        zip.getInputStream(e).use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                        count++
                    }
                }
            }
            Result(
                true,
                "已恢复 $count 个文件（备份版本 ${appVersion.ifBlank { "未知" }}）",
                needRestart = true,
            )
        }.getOrElse { Result(false, "恢复失败：${it.message}") }
    }

    // ── 删除 / 清理 / 分享 ─────────────────────────────────────────────────

    fun delete(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    fun prune(keep: Int = KEEP) {
        val all = dir.listFiles { f -> f.isFile && f.name.endsWith(".zip") } ?: return
        all.sortedByDescending { it.lastModified() }.drop(keep).forEach { it.delete() }
    }

    /** 分享到微信/QQ/网盘，用已有的 FileProvider 授权 */
    fun shareIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // ── 自动备份 ──────────────────────────────────────────────────────────

    private val metaFile: File get() = File(context.filesDir, META_FILE)

    private fun readAutoEnabled(): Boolean = runCatching {
        if (!metaFile.exists()) true
        else JSONObject(metaFile.readText()).optBoolean("autoEnabled", true)
    }.getOrDefault(true)

    private fun lastAutoAt(): Long = runCatching {
        if (!metaFile.exists()) 0L
        else JSONObject(metaFile.readText()).optLong("lastAutoAt", 0L)
    }.getOrDefault(0L)

    fun autoBackupEnabled(): Boolean = readAutoEnabled()

    fun setAutoBackupEnabled(enabled: Boolean) {
        runCatching {
            val o = if (metaFile.exists()) JSONObject(metaFile.readText()) else JSONObject()
            o.put("autoEnabled", enabled)
            metaFile.writeText(o.toString())
        }
    }

    /** 一天最多一次；App 启动时调用，失败静默（备份不该挡住主流程） */
    suspend fun autoBackupIfNeeded(): Result? {
        if (!readAutoEnabled()) return null
        val now = System.currentTimeMillis()
        if (now - lastAutoAt() < AUTO_INTERVAL_MS) return null
        val r = create(auto = true, includeAccounts = true)
        if (r.ok) {
            runCatching {
                val o = if (metaFile.exists()) JSONObject(metaFile.readText()) else JSONObject()
                o.put("autoEnabled", true)
                o.put("lastAutoAt", now)
                metaFile.writeText(o.toString())
            }
        }
        return r
    }
}
