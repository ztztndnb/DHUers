package com.dhuers.app.data.xuexitong.homework

/**
 * 答案 HTML 的三件事：拆图、剥文本、再拼回。
 *
 * 背景：学习通的简答/填空答案在网页端是 UEditor 富文本，草稿里存的是
 * `<p><img class="ans-ued-img" src="..."/></p>` 这种串。之前 App 把这一整串
 * 直接塞进输入框，用户看到的是 HTML 源码；提交时又把它转义成纯文本
 * （`&lt;img ...&gt;`），图片就被写死成一段字。
 *
 * 处理口径：
 * - 界面只显示「文本 + 缩略图」，不显示标签；
 * - 编辑只改文本，图片标签原样保留；
 * - 提交时如果是富文本就原样发，不再转义、不再套 `<p>`。
 */
object HomeworkAnswerHtml {

    /** 取出所有 `<img ...>` 原始标签（属性一并保留，提交时才能原样回传）。 */
    fun imageTags(raw: String): List<String> =
        if (!raw.contains("<")) emptyList()
        else Regex("(?is)<img\\b[^>]*>").findAll(raw).map { it.value }.toList()

    /** 取出所有图片地址，供缩略图与看图用。 */
    fun imageUrls(raw: String): List<String> =
        imageTags(raw).mapNotNull { tag ->
            Regex("(?is)\\bsrc\\s*=\\s*[\"']?([^\"'\\s>]+)").find(tag)?.groupValues?.get(1)
        }.map { it.trim() }.filter { it.isNotBlank() }.distinct()

    /** 是否是一段富文本（有标签就算）。 */
    fun looksLikeHtml(raw: String): Boolean =
        raw.contains("<") && Regex("(?is)<(img|p|div|br|span|font)\\b").containsMatchIn(raw)

    /** 给人看的纯文本：剥标签、换行还原、反转义。 */
    fun plainText(raw: String): String {
        if (!looksLikeHtml(raw)) return raw
        var s = raw
        s = s.replace(Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1\\s*>"), "")
        s = s.replace(Regex("(?is)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?is)</(p|div)\\s*>"), "\n")
        s = s.replace(Regex("(?is)<[^>]+>"), "")
        s = s.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
        return s.lines().joinToString("\n") { it.trim() }.trim()
    }

    /**
     * 删掉答案里某一张图（作答框缩略图右上角的 ×）。
     *
     * 只删匹配的那个 `<img>`，顺带清掉留下的空 `<p></p>`，
     * 免得提交一串空段落上去。
     */
    fun removeImage(raw: String, url: String): String {
        val tags = imageTags(raw)
        if (tags.isEmpty()) return raw
        var out = raw
        tags.forEach { tag ->
            val src = Regex("(?is)\\bsrc\\s*=\\s*[\"']?([^\"'\\s>]+)").find(tag)
                ?.groupValues?.get(1)?.trim()
            if (src == url) out = out.replace(tag, "")
        }
        out = out.replace(Regex("(?is)<p[^>]*>\\s*</p>"), "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        return out
    }

    /**
     * 编辑文本后，把图片标签拼回去。
     *
     * 没有图片时原样返回纯文本（提交层会自己套 `<p>`）；
     * 有图片时按「文本段 + 每图一段」重建，顺序与口袋一致：文字在前、图片在后。
     */
    fun rebuild(originalRaw: String, newText: String): String {
        val tags = imageTags(originalRaw)
        if (tags.isEmpty()) return newText
        val text = newText.trim()
        val sb = StringBuilder()
        if (text.isNotEmpty()) {
            sb.append("<p>")
                .append(text.replace("&", "&amp;").replace("<", "&lt;"))
                .append("</p>")
        }
        tags.forEach { sb.append("<p>").append(it).append("</p>") }
        return sb.toString()
    }
}
