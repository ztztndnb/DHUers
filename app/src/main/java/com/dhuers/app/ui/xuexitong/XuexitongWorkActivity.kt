package com.dhuers.app.ui.xuexitong

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.dhuers.app.ui.theme.TimetableTheme

/**
 * 作业详情的**原生**承载页。
 *
 * 与 [XuexitongWebActivity] 的分工：
 *  - 本页：能用原生排版展示的作业/考试详情（绝大多数情况）。用户完全看不到网页。
 *  - WebView 页：原生解析失败、或需要真正交互（上传附件、提交作答）时兜底。
 */
class XuexitongWorkActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
        // Cookie 优先用调用方传入的；没传时自己从本地存储读一次。
        // 双层兜底的原因：Activity 可能被系统重建（进程回收后恢复），
        // 这时 Intent 里的 extra 仍在但调用方已不在，自己读更稳。
        val cookies = intent?.getStringExtra(EXTRA_COOKIES).orEmpty().ifBlank {
            runCatching { com.dhuers.app.data.xuexitong.XuexitongStore(this).cookies() }
                .getOrDefault("")
        }

        setContent {
            TimetableTheme {
                XuexitongWorkScreen(
                    url = url,
                    cookieJson = cookies,
                    onBack = { finish() },
                    // 原生不足以说明时退到内置 WebView（仍在 App 内，不外跳）
                    onOpenWeb = { XuexitongWebActivity.start(this, it) },
                )
            }
        }
    }

    companion object {
        const val EXTRA_URL = "com.dhuers.app.EXTRA_WORK_URL"
        const val EXTRA_COOKIES = "com.dhuers.app.EXTRA_WORK_COOKIES"

        fun start(context: Context, url: String, cookieJson: String) {
            val i = Intent(context, XuexitongWorkActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_COOKIES, cookieJson)
                if (context !is ComponentActivity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            runCatching { context.startActivity(i) }
        }
    }
}
