package com.dhuers.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * 学习页笔记：考试 / 六级 / 考研三块的自由记录。
 *
 * 为什么不复用 [CourseNoteStore]：那是「某门课下的作业/笔记/考点」，
 * 主键是课程名；学习页的内容挂不到具体课程上（六级、考研压根不是课），
 * 塞进去会把 schedule 页的笔记列表污染成杂物堆。所以独立一份文件，
 * 用 [StudySection] 分区，各区互不干扰。
 */
@Serializable
enum class StudySection(val key: String, val label: String) {
    EXAM("exam", "考试备忘"),
    SIX("six", "六级备考"),
    KAOYAN("kaoyan", "考研备考"),
}

@Serializable
data class StudyNote(
    val id: String = UUID.randomUUID().toString(),
    val section: StudySection,
    val title: String = "",
    val content: String = "",
    /** 图片的本地绝对路径（复制到 files/study_notes/ 后存，原图被删也没影响） */
    val images: List<String> = emptyList(),
    /**
     * 正文的块序列：文字与图片可以交替排列。
     *
     * 为什么加这个：原来只有「一个 content + 一个 images 列表」，
     * 渲染时图片只能整体堆在正文末尾，用户没法「图下面接着写字」。
     * 现在把正文拆成有序块，图片插在哪就渲染在哪。
     *
     * 兼容旧数据：blocks 为空时，用 content + images 现场拼出一份
     * （见 [resolvedBlocks]），老便签打开照常显示，不需要迁移脚本。
     */
    val blocks: List<NoteBlock> = emptyList(),
    val done: Boolean = false,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    /**
     * 取实际用于渲染的块序列。
     *
     * 优先用 blocks；为空则回落到「整段文字 + 末尾图片」的旧布局，
     * 这样历史便签不用动数据也能继续打开。
     */
    val resolvedBlocks: List<NoteBlock>
        get() {
            if (blocks.isNotEmpty()) return blocks
            val out = mutableListOf<NoteBlock>()
            if (content.isNotBlank()) out += NoteBlock.Para(content)
            images.forEach { out += NoteBlock.Image(it) }
            return out
        }

    /** 纯文字部分（给搜索、字数统计用） */
    val plainText: String
        get() = resolvedBlocks.filterIsInstance<NoteBlock.Para>()
            .joinToString("\n") { it.text }

    /** 全部图片（给分享、删除时清理用） */
    val allImages: List<String>
        get() = resolvedBlocks.filterIsInstance<NoteBlock.Image>().map { it.path }
}

/**
 * 一个正文块。
 *
 * 只做两种：文字、图片。刻意不引入标题/列表/引用等富文本——
 * 便签的定位是「随手记」，层级一多就变成了编辑器，
 * 反而拖慢输入、也难在手机上排版。
 */
@Serializable
sealed class NoteBlock {
    @Serializable
    @kotlinx.serialization.SerialName("para")
    data class Para(val text: String = "") : NoteBlock()

    @Serializable
    @kotlinx.serialization.SerialName("image")
    data class Image(val path: String = "") : NoteBlock()
}


class StudyNoteStore(context: Context) {

    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "study_notes.json")
    /** 便签配图目录：与课程笔记的 notes/ 分开，避免清理时互相牵连 */
    private val imageDir = File(appContext.filesDir, "study_notes").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    /** 把选中的图片落盘，返回绝对路径；失败返回 null */
    fun addImageBytes(bytes: ByteArray, ext: String = "jpg"): String? = runCatching {
        val target = File(imageDir, "sn_${UUID.randomUUID()}.$ext")
        target.writeBytes(bytes)
        target.absolutePath
    }.getOrNull()

    fun all(): List<StudyNote> = runCatching {
        if (!file.exists()) return emptyList()
        json.decodeFromString(ListSerializer(StudyNote.serializer()), file.readText())
    }.getOrDefault(emptyList())

    fun forSection(section: StudySection): List<StudyNote> =
        all().filter { it.section == section }.sortedWith(
            compareBy<StudyNote>(
                // 置顶的在前，然后未完成的在前，最后按更新时间倒序
                { if (it.pinned) 0 else 1 },
                { if (it.done) 1 else 0 },
                { -it.updatedAt },
            )
        )

    fun save(notes: List<StudyNote>) {
        runCatching {
            file.writeText(json.encodeToString(ListSerializer(StudyNote.serializer()), notes))
        }
    }

    fun upsert(note: StudyNote) {
        val next = all().toMutableList()
        val index = next.indexOfFirst { it.id == note.id }
        val stamped = note.copy(updatedAt = System.currentTimeMillis())
        if (index >= 0) next[index] = stamped else next += stamped
        save(next)
    }

    fun delete(id: String) {
        val next = all().toMutableList()
        val removed = next.firstOrNull { it.id == id }
        next.removeAll { it.id == id }
        save(next)
        // 连带删掉配图文件，避免删除便签后图片永久占着存储
        removed?.images?.forEach { path -> runCatching { File(path).delete() } }
    }

    fun setDone(id: String, done: Boolean) = update(id) { it.copy(done = done) }

    fun setPinned(id: String, pinned: Boolean) = update(id) { it.copy(pinned = pinned) }

    private fun update(id: String, transform: (StudyNote) -> StudyNote) {
        val note = all().firstOrNull { it.id == id } ?: return
        upsert(transform(note))
    }
}
