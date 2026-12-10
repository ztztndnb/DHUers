package com.dhuers.app.data.xuexitong.homework

import android.content.Context
import okhttp3.CookieJar
import java.io.File

/**
 * 把「会话 → API → 仓库」串起来的唯一入口。
 *
 * 之所以单独放一个工厂，而不是在 ViewModel 里手搓：
 * `HomeworkRepository.attachSession` 是个闭包注入，顺序错了会 lateinit 崩，
 * 收敛到一处就不会有第二个人写错。
 */
object HomeworkRepositoryFactory {

    fun create(context: Context, jar: CookieJar): HomeworkRepository {
        val session = HomeworkSession(jar)
        val api = HomeworkApi(session)
        // 被挡住时把正文存到 App 私有目录，便于事后核对
        HomeworkApi.blockedPageWriter = { html ->
            runCatching {
                File(context.filesDir, "blocked_last.html").writeText(html)
            }
        }
        // 列表页原件：解析口径对不上时，直接拿这份 HTML 复核
        HomeworkApi.listPageWriter = { tag, html ->
            runCatching {
                File(context.filesDir, "${tag}_last.html").writeText(html)
            }
        }
        val store = HomeworkStore(context)
        return HomeworkRepository(api, store).also { repo ->
            repo.attachSession { session }
        }
    }
}
