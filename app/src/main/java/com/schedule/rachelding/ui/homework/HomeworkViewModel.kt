package com.schedule.rachelding.ui.homework

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.schedule.rachelding.TimetableApp
import com.schedule.rachelding.data.xuexitong.homework.CaptchaChallenge
import com.schedule.rachelding.data.xuexitong.homework.HomeworkDetail
import com.schedule.rachelding.data.xuexitong.homework.HomeworkError
import com.schedule.rachelding.data.xuexitong.homework.HomeworkException
import com.schedule.rachelding.data.xuexitong.homework.HomeworkGuard
import com.schedule.rachelding.data.xuexitong.homework.HomeworkItem
import com.schedule.rachelding.data.xuexitong.homework.HomeworkRepositoryFactory
import com.schedule.rachelding.data.xuexitong.homework.HomeworkSnapshot
import com.schedule.rachelding.data.xuexitong.homework.HomeworkStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 作业页状态。
 *
 * [phase] 就是 UI 的 7 种状态映射依据，别在 Composable 里靠一堆布尔组合推断。
 */
data class HomeworkUiState(
    val phase: Phase = Phase.LOADING,
    val snapshot: HomeworkSnapshot = HomeworkSnapshot(),
    val refreshing: Boolean = false,
    val detail: HomeworkDetail? = null,
    val detailLoading: Boolean = false,
    val submitting: Boolean = false,
    val message: String? = null,
    val messageIsError: Boolean = false,
    /** 从通知/顶部卡带进来的定位目标。列表到位后由 UI 消费一次。 */
    val focusKey: String? = null,
    /** 上传完成事件：UI 消费后把 [html] 拼进对应题的答案。 */
    val attachmentEvent: AttachmentEvent? = null,
    /** 命中 9010 时的验证码挑战；非空则列表页显示验证码区块。 */
    val captcha: CaptchaChallenge? = null,
    /** 已下载的验证码图片。 */
    val captchaImage: ByteArray? = null,
    val captchaBusy: Boolean = false,
    /** 用户点了「忽略」：本次会话不再显示验证码区块。 */
    val captchaDismissed: Boolean = false,
    /** 用户关掉了顶部那条黄色提示。 */
    val bannerDismissed: Boolean = false,
    /** 顶部账号行：学习通手机号 + 学校名（与口袋的头部一致）。 */
    val accountPhone: String = "",
    val accountSchool: String = "",
    /** 列表里的剩余时间文案（「剩余329小时20分钟」），详情页顶部胶囊要用。 */
    val detailLeftText: String = "",
    /** 一次性浮层提示（照小程序 wx.showToast），2 秒后自动消失。 */
    val toast: String? = null,
    /** 打开详情失败的原因；非空时弹窗提示，避免静默退回列表 */
    val detailError: String? = null,
    /** 这次失败是不是「作业已截止、超星不再开放作答页」——弹窗按它换标题、图标和按钮 */
    val detailErrorClosed: Boolean = false,
) {
    /** 上传成功的一小段 HTML，直接追加到该题答案后面。 */
    data class AttachmentEvent(val questionId: String, val html: String)
    enum class Phase { LOADING, READY, EMPTY, ERROR, OFFLINE }

    val items: List<HomeworkItem> get() = snapshot.items
}

class HomeworkViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as TimetableApp).container
    private val store = HomeworkStore(app)
    private val repo = HomeworkRepositoryFactory.create(app, container.xuexitong.sessionJar())

    private val _state = MutableStateFlow(HomeworkUiState())
    val state = _state.asStateFlow()

    /** 标记「定位到之后直接进作答页」，用于通知卡长按直达。 */
    private var autoOpenKey: String? = null
    /** 最后一次点开的作业：详情打开失败时弹窗里的「重试」用 */
    private var lastOpenItem: HomeworkItem? = null

    /** 刚刚通过过一次验证码；若刷新后又被挡，说明网络仍被标记。 */
    private var justVerified = false

    /**
     * 首次进入：先给缓存立刻有内容，再后台刷新。
     *
     * @param focusKey  要定位的 key（workId / taskrefId）
     * @param autoOpen  定位到之后是否直接打开作答页（通知卡长按用）
     */
    fun enter(focusKey: String? = null, autoOpen: Boolean = false) {
        autoOpenKey = if (autoOpen) focusKey else null
        // 覆盖层与 Activity 共用同一个 ViewModel：每次进入都必须把上一次的作答页状态清掉。
        // 否则从通知中心长按过某条作业后，再从常用应用进来会直接停在那条作业的作答页，
        // 而且之后不管长按哪条通知，打开的都是上一次那一条。
        _state.update {
            it.copy(
                detail = null,
                detailLoading = false,
                detailError = null,
                detailErrorClosed = false,
                message = null,
                focusKey = focusKey,
            )
        }
        // 账号行：手机号来自学习通仓库，学校名由教务 baseUrl 推断
        val phone = runCatching { container.xuexitong.phone() }.getOrDefault("")
        val base = runCatching {
            com.schedule.rachelding.data.local.ScheduleCache(getApplication()).load()?.baseUrl
                .orEmpty()
        }.getOrDefault("")
        val school = when {
            base.contains("dhu.edu.cn", ignoreCase = true) -> "东华大学"
            base.contains("tiangong", ignoreCase = true) -> "天津工业大学"
            base.contains("gxuwz", ignoreCase = true) -> "梧州职业学院"
            phone.isNotBlank() -> "学习通"
            else -> ""
        }
        _state.update { it.copy(accountPhone = phone, accountSchool = school) }
        _state.update { it.copy(focusKey = focusKey) }
        val cached = repo.cached()
        if (cached != null && cached.hasItems) {
            _state.update {
                it.copy(phase = HomeworkUiState.Phase.READY, snapshot = cached)
            }
        }
        refresh(force = false)
    }

    fun refresh(force: Boolean = true) {
        if (_state.value.refreshing) return
        _state.update {
            it.copy(
                refreshing = true,
                phase = if (it.items.isEmpty()) HomeworkUiState.Phase.LOADING else it.phase,
            )
        }
        viewModelScope.launch {
            try {
                val snapshot = repo.refresh(force)
                _state.update { s ->
                    val phase = when {
                        snapshot.hasItems -> HomeworkUiState.Phase.READY
                        snapshot.error == HomeworkError.OFFLINE -> HomeworkUiState.Phase.OFFLINE
                        snapshot.error != HomeworkError.NONE -> HomeworkUiState.Phase.ERROR
                        else -> HomeworkUiState.Phase.EMPTY
                    }
                    s.copy(
                        refreshing = false,
                        snapshot = snapshot,
                        captcha = snapshot.captcha,
                        toast = when {
                            // 缓存没过期、这次根本没联网：不是被挡，不必弹吐司打扰。
                            // 真正被挡回退缓存时 error 一定非 NONE，两者靠这个区分。
                            snapshot.fromCache && snapshot.error == HomeworkError.NONE -> null
                            snapshot.fromCache -> "拉取被挡，显示的是缓存"
                            snapshot.error == HomeworkError.NONE -> "已刷新"
                            else -> null
                        },
                        // 新的刷新结果重新出现时，把「忽略」状态重置的主动权交给用户
                        bannerDismissed = false,
                        phase = phase,
                        // 刚过完验证码却又被挡：说明是网络被标记，不是验证码错，
                        // 这种时候再弹一次输入框只会让人重复输。
                        message = if (snapshot.captcha != null && justVerified) {
                            "验证码通过了，但超星仍然拦着这个网络。建议切到手机流量再试，" +
                                "或者过十几分钟再刷新。"
                        } else {
                            snapshot.message.takeIf { it.isNotBlank() }
                        },
                        messageIsError = snapshot.error != HomeworkError.NONE,
                    )
                }
                justVerified = false
                // 通知卡长按进来：列表一到就直接开那一份的作答页
                val want = autoOpenKey
                if (want != null && _state.value.detail == null) {
                    autoOpenKey = null
                    val target = snapshot.items.firstOrNull {
                        it.key == want || it.workId == want
                    }
                    if (target != null) openDetail(target)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val he = e as? HomeworkException
                val kind = he?.kind ?: HomeworkError.STRUCTURE
                _state.update { s ->
                    s.copy(
                        refreshing = false,
                        captcha = he?.captcha ?: s.captcha,
                        phase = if (s.items.isEmpty()) HomeworkUiState.Phase.ERROR
                        else HomeworkUiState.Phase.READY,
                        message = e.message ?: "刷新失败",
                        messageIsError = true,
                    )
                }
                if (kind == HomeworkError.NEED_LOGIN) HomeworkGuard.reset()
            }
        }
    }

    /** 打开作答页。 */
    fun openDetail(item: HomeworkItem) {
        if (_state.value.detailLoading) return
        lastOpenItem = item
        _state.update {
            it.copy(
                detailLoading = true,
                message = null,
                detailLeftText = item.leftText,
                detailError = null,
                detailErrorClosed = false,
            )
        }
        viewModelScope.launch {
            try {
                val detail = repo.detail(item)
                // 详情页里没有课程名，用列表项里的补上（状态卡要显示它）
                val merged = detail.copy(
                    courseName = detail.courseName.ifBlank { item.courseName },
                )
                _state.update { it.copy(detailLoading = false, detail = merged) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val he = e as? HomeworkException
                // 已截止的作业超星常常直接 403，不再开放作答页：说人话，别让人以为是 App 坏了
                val closedByForbid = item.isClosed && he?.kind == HomeworkError.FORBIDDEN
                _state.update { s ->
                    s.copy(
                        detailLoading = false,
                        // 作答页被 9010 挡住时，把挑战交回列表页 —— 那里有验证码区块
                        captcha = he?.captcha ?: s.captcha,
                        message = if (closedByForbid) {
                            "这份作业已截止，超星不再开放作答页。"
                        } else {
                            e.message ?: "打开作业失败"
                        },
                        messageIsError = true,
                        // ★ 之前这里没重置 bannerDismissed：用户关过一次横幅后，
                        //   后面每次打开失败都静默退回列表，看起来就是「闪一下退出来」。
                        bannerDismissed = false,
                        toast = "打开失败：" + (
                            if (closedByForbid) "这份作业已截止"
                            else (e.message ?: "未知错误")
                            ).take(24),
                        detailError = if (closedByForbid) {
                            "超星不再开放作答页，所以打不开。"
                        } else {
                            e.message ?: "打开作业失败"
                        },
                        detailErrorClosed = closedByForbid,
                    )
                }
            }
        }
    }

    fun closeDetail() = _state.update { it.copy(detail = null, detailError = null) }

    /** 详情打开失败的弹窗：知道了 */
    fun dismissDetailError() = _state.update { it.copy(detailError = null) }

    /** 详情打开失败的弹窗：重试 */
    fun retryDetail() {
        val item = lastOpenItem ?: return
        openDetail(item)
    }

    /** 暂存。这一段永远是默认路径：先证明能写，再交卷。 */
    fun saveDraft(answers: Map<String, String>) = doSubmit(answers, submit = false)

    fun submitNow(answers: Map<String, String>) = doSubmit(answers, submit = true)

    private fun doSubmit(answers: Map<String, String>, submit: Boolean) {
        val detail = _state.value.detail ?: return
        if (_state.value.submitting) return
        _state.update { it.copy(submitting = true, message = null) }
        viewModelScope.launch {
            try {
                val result = repo.submit(detail, answers, submit)
                _state.update {
                    it.copy(
                        submitting = false,
                        message = if (result.ok) {
                            val base = if (submit) "已提交" else "已暂存"
                            val rb = result.readback
                            if (rb != null && rb.checked > 0) {
                                val head = "$base（写入 ${result.savedQuestionCount} 题 · " +
                                    "回读核对 ${rb.matched}/${rb.checked}）"
                                if (rb.allMatched) head
                                else head + "　有 ${rb.missing.size} 题对不上：" +
                                    rb.samples.firstOrNull().orEmpty()
                            } else {
                                "$base（写入 ${result.savedQuestionCount} 题）"
                            }
                        } else {
                            result.message.ifBlank { "提交失败" }
                        },
                        messageIsError = !result.ok,
                    )
                }
                if (result.ok) refresh(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        submitting = false,
                        message = e.message ?: "提交失败",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    /**
     * 上传一张图并把它拼进指定题目的答案。
     *
     * 拼法照抄网页编辑器：`<p><img src="..."></p>`。
     * 上传失败只提示，不动答案。
     */
    fun uploadImage(questionId: String, bytes: ByteArray, fileName: String = "answer.jpg") {
        val detail = _state.value.detail ?: return
        if (!detail.upload.ready) {
            _state.update {
                it.copy(message = "页面没提供上传凭证，请重新打开这道作业", messageIsError = true)
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(submitting = false, message = "上传中…", messageIsError = false) }
            try {
                val result = repo.uploadImage(detail.upload, bytes, fileName)
                if (result.ok) {
                    val html = "<p><img src=\"" + result.url + "\"></p>"
                    _state.update {
                        it.copy(
                            message = "图片已插入",
                            messageIsError = false,
                            attachmentEvent = HomeworkUiState.AttachmentEvent(questionId, html),
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            message = result.message.ifBlank { "上传失败" },
                            messageIsError = true,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = e.message ?: "上传失败", messageIsError = true) }
            }
        }
    }

    /** 上传附件（文件），拼成 <p class="attach"><a href=...>名字</a></p>。 */
    fun uploadFile(questionId: String, bytes: ByteArray, fileName: String) {
        val detail = _state.value.detail ?: return
        if (!detail.upload.ready) {
            _state.update {
                it.copy(message = "页面没提供上传凭证，请重新打开这道作业", messageIsError = true)
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(message = "上传中…", messageIsError = false) }
            try {
                val r = repo.uploadFile(detail.upload, bytes, fileName)
                if (r.ok) {
                    val safe = fileName.replace("<", "&lt;").replace("\"", "&quot;")
                    val html = "<p class=\"attach\"><a href=\"" + r.url + "\" type=\"" +
                        (fileName.substringAfterLast('.', "file")) + "\">" + safe + "</a></p>"
                    _state.update {
                        it.copy(
                            message = "附件已插入",
                            messageIsError = false,
                            attachmentEvent = HomeworkUiState.AttachmentEvent(questionId, html),
                        )
                    }
                } else {
                    _state.update {
                        it.copy(message = r.message.ifBlank { "上传失败" }, messageIsError = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = e.message ?: "上传失败", messageIsError = true) }
            }
        }
    }

    fun consumeAttachment() = _state.update { it.copy(attachmentEvent = null) }

    fun consumeToast() = _state.update { it.copy(toast = null) }

    /** 取作业图片（答案图），供只读页展示。 */
    suspend fun loadImage(url: String): ByteArray = repo.image(url)

    /** 忽略验证码区块（不想要就一直别弹）。 */
    fun dismissCaptcha() = _state.update { it.copy(captchaDismissed = true) }

    /** 关掉顶部黄色提示。 */
    fun dismissBanner() = _state.update { it.copy(bannerDismissed = true) }

    /**
     * 清掉风控冷却并立刻重试。
     *
     * 只在用户手动操作时用（长按刷新）。正常路径应当等冷却自然过期 ——
     * 提前重试会被超星记账，越试越久。
     */
    fun clearCoolingAndRefresh() {
        HomeworkGuard.reset()
        _state.update { it.copy(message = "已清除本地冷却，正在重试…", messageIsError = false) }
        refresh(force = true)
    }

    /** 下载验证码图片。 */
    fun loadCaptcha() {
        val challenge = _state.value.captcha ?: return
        if (_state.value.captchaBusy) return
        _state.update { it.copy(captchaBusy = true) }
        viewModelScope.launch {
            try {
                val bytes = repo.captchaImage(challenge)
                _state.update { it.copy(captchaBusy = false, captchaImage = bytes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        captchaBusy = false,
                        message = e.message ?: "验证码图片下载失败",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    /** 提交用户输入的验证码，过了就清冷却并重试。 */
    fun submitCaptcha(code: String) {
        val challenge = _state.value.captcha ?: return
        if (code.isBlank() || _state.value.captchaBusy) return
        _state.update { it.copy(captchaBusy = true, message = null) }
        viewModelScope.launch {
            try {
                val ok = repo.submitCaptcha(challenge, code.trim())
                if (ok) {
                    justVerified = true
                    HomeworkGuard.reset()
                    _state.update {
                        it.copy(
                            captchaBusy = false,
                            captcha = null,
                            captchaImage = null,
                            message = "验证通过，正在刷新…",
                            messageIsError = false,
                        )
                    }
                    // 稍微等一下再刷新：超星下发的新 cookie 需要一点时间生效
                    kotlinx.coroutines.delay(1200)
                    refresh(force = true)
                } else {
                    _state.update {
                        it.copy(
                            captchaBusy = false,
                            message = "验证码不对，换一张再试",
                            messageIsError = true,
                        )
                    }
                    loadCaptcha()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        captchaBusy = false,
                        message = e.message ?: "验证码提交失败",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    /**
     * 重做：把这份作业的重做端点打一次，成功后关掉详情回列表。
     *
     * 重做会让 answerId 变掉，所以不复用旧的作答页，让用户重新点一次更稳。
     */
    fun redo() {
        val d = _state.value.detail ?: return
        if (_state.value.refreshing) return
        viewModelScope.launch {
            try {
                repo.redo(
                    HomeworkItem(
                        courseId = d.courseId,
                        classId = d.classId,
                        workId = d.workId,
                        answerId = d.answerId,
                    ),
                )
                _state.update { it.copy(detail = null, message = "已重置，可以重新作答", messageIsError = false) }
                refresh(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = e.message ?: "重做失败", messageIsError = true) }
            }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun consumeFocus() = _state.update { it.copy(focusKey = null) }
}
