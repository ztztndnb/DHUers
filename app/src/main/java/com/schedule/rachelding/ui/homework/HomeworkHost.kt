package com.schedule.rachelding.ui.homework

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.schedule.rachelding.data.xuexitong.homework.HomeworkDetail
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.theme.TimetableTheme
import com.schedule.rachelding.ui.theme.cds.CdsMotion
import com.schedule.rachelding.ui.theme.cds.CdsRadius
import com.schedule.rachelding.ui.theme.cds.CdsShadow
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.orInstant

import com.schedule.rachelding.data.xuexitong.homework.HomeworkItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 打开作业页的请求（覆盖层版）。
 *
 * 作业页从独立 Activity 改成了主界面里的覆盖层（和电费/座位同一套 EmilRoute 入场），
 * 于是「通知中心长按直达某条作业」这类跨入口请求需要一个进程内通道：
 * 谁发请求都写这里，主界面消费完就清空。
 */
object HomeworkRequest {

    data class Pending(
        val focusKey: String? = null,
        val autoOpen: Boolean = false,
        /** 从通知中心长按进来的：退出时要让通知中心重新浮出来 */
        val fromNoticeCenter: Boolean = false,
    )

    private val _flow = MutableStateFlow<Pending?>(null)
    val flow: StateFlow<Pending?> = _flow.asStateFlow()

    /** 请求打开作业页；[autoOpen] 为真时直接进那条作业的作答页。 */
    fun open(
        focusKey: String? = null,
        autoOpen: Boolean = false,
        fromNoticeCenter: Boolean = false,
    ) {
        _flow.value = Pending(focusKey, autoOpen, fromNoticeCenter)
    }

    fun consume() {
        _flow.value = null
    }
}

/**
 * 作业页宿主（覆盖层内容）。
 *
 * 结构与原 Activity 完全一致：列表常驻在组合树里，作答页/骨架盖在上面，返回不跳位；
 * 打开失败走 CDS 弹窗（重试 / 知道了），已截止的作业不再提供重试。
 *
 * [autoOpen] 为真时栈里只有作答页 —— 返回直接退出覆盖层回到来源（通知中心），
 * 不会落回作业列表。
 */
@Composable
fun HomeworkHost(
    focusKey: String? = null,
    autoOpen: Boolean = false,
    onBack: () -> Unit,
) {
    // 附件要交给内置 WebView：Context 只能在组合里取，不能在点击回调里取
    val hostContext = androidx.compose.ui.platform.LocalContext.current

            TimetableTheme {
                val vm: HomeworkViewModel = viewModel()
                val state by vm.state.collectAsStateWithLifecycle()

                LaunchedEffect(Unit) { vm.enter(focusKey, autoOpen) }

                val homeworkListState = rememberLazyListState()
                val detail = state.detail
                // 缓存最后一份已加载的详情，退出动画期间不会闪回骨架屏
                var lastDetail by remember { mutableStateOf<HomeworkDetail?>(null) }
                if (detail != null) {
                    lastDetail = detail
                } else if (state.detailLoading) {
                    lastDetail = null
                }

                // 从通知中心「长按直达」进来时栈里只有作答页：
                // 返回（按键 / 侧滑）直接退出回通知中心，不再落回作业列表
                BackHandler(enabled = detail != null || state.detailLoading) {
                    if (autoOpen) onBack() else vm.closeDetail()
                }

                Box(Modifier.fillMaxSize().background(HwColor.bg)) {
                    // ① 列表常驻
                    HomeworkScreen(
                        state = state,
                        onBack = { onBack() },
                        onRefresh = { vm.refresh(force = true) },
                        onOpenItem = vm::openDetail,
                        onConsumeFocus = vm::consumeFocus,
                        listState = homeworkListState,
                        onClearCooling = vm::clearCoolingAndRefresh,
                        onLoadCaptcha = vm::loadCaptcha,
                        onSubmitCaptcha = vm::submitCaptcha,
                        onDismissCaptcha = vm::dismissCaptcha,
                        onDismissBanner = vm::dismissBanner,
                        onConsumeToast = vm::consumeToast,
                    )

                    // ② 作答页 / 骨架屏覆盖层（平滑滑动 + 缩放转场）
                    val overlayVisible = detail != null || state.detailLoading
                    AnimatedVisibility(
                        visible = overlayVisible,
                        enter = slideInHorizontally(
                            animationSpec = CdsMotion.formSlide<androidx.compose.ui.unit.IntOffset>().orInstant(),
                            initialOffsetX = { (it * 0.16f).toInt() },
                        ) + scaleIn(
                            animationSpec = CdsMotion.formSlide<Float>().orInstant(),
                            initialScale = 0.97f,
                        ) + fadeIn(CdsMotion.base<Float>().orInstant()),
                        exit = slideOutHorizontally(
                            animationSpec = CdsMotion.snap<androidx.compose.ui.unit.IntOffset>().orInstant(),
                            targetOffsetX = { (it * 0.14f).toInt() },
                        ) + scaleOut(
                            animationSpec = CdsMotion.snap<Float>().orInstant(),
                            targetScale = 0.98f,
                        ) + fadeOut(CdsMotion.snap<Float>().orInstant()),
                    ) {
                        val activeDetail = detail ?: if (!state.detailLoading) lastDetail else null
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(HwColor.bg)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { },
                        ) {
                            Crossfade(
                                targetState = activeDetail,
                                animationSpec = CdsMotion.base<Float>().orInstant(),
                                label = "hw-detail-crossfade",
                            ) { shown ->
                                if (shown == null) {
                                    HomeworkDetailSkeleton(onBack = {
                                        if (autoOpen) onBack() else vm.closeDetail()
                                    })
                                } else {
                                    HomeworkDetailScreen(
                                        detail = shown,
                                        leftText = state.detailLeftText,
                                        submitting = state.submitting,
                                        message = state.message,
                                        messageIsError = state.messageIsError,
                                        onBack = { if (autoOpen) onBack() else vm.closeDetail() },
                                        onSaveDraft = vm::saveDraft,
                                        onSubmit = vm::submitNow,
                                        onConsumeMessage = vm::consumeMessage,
                                        onUploadImage = vm::uploadImage,
                                        onOpenAttachment = { url ->
                                            com.schedule.rachelding.ui.xuexitong.XuexitongWebActivity
                                                .start(hostContext, url)
                                        },
                                        attachmentEvent = state.attachmentEvent,
                                        onConsumeAttachment = vm::consumeAttachment,
                                        onRedo = vm::redo,
                                        onUploadFile = vm::uploadFile,
                                        imageLoader = { url -> vm.loadImage(url) },
                                    )
                                }
                            }
                        }
                    }
                }

                // ②-b 详情打开失败：给一个看得见的出口，别静默退回列表
                val detailError = state.detailError
                if (detailError != null) {
                    val closed = state.detailErrorClosed
                    Dialog(onDismissRequest = { vm.dismissDetailError() }) {
                        SyncSystemBarIcons()
                        val errShape = CdsRadius.shapeXxl
                        Surface(
                            shape = errShape,
                            color = HwColor.card,
                            modifier = Modifier
                                .then(CdsShadow.popover(errShape))
                                .border(0.5.dp, HwColor.hairline, errShape),
                        ) {
                            androidx.compose.foundation.layout.Column(
                                modifier = Modifier.padding(CdsSpace.xl),
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement
                                    .spacedBy(CdsSpace.md),
                            ) {
                                // 状态图标：已截止用「日历禁用」，其他错误用警告
                                Surface(
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    color = if (closed) HwColor.fillSubtle else HwColor.warningSoft,
                                ) {
                                    androidx.compose.material3.Icon(
                                        imageVector = if (closed) {
                                            com.schedule.rachelding.ui.theme.cds.CdsIcons.EventBusy
                                        } else {
                                            com.schedule.rachelding.ui.theme.cds.CdsIcons.Warning
                                        },
                                        contentDescription = null,
                                        tint = if (closed) HwColor.muted else HwColor.warning,
                                        modifier = Modifier.padding(CdsSpace.sm),
                                    )
                                }
                                androidx.compose.material3.Text(
                                    if (closed) "这份作业已截止" else "打不开这份作业",
                                    color = HwColor.ink,
                                    fontSize = com.schedule.rachelding.ui.theme.cds.CdsType.titleLg,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                )
                                androidx.compose.material3.Text(
                                    detailError,
                                    color = HwColor.sub,
                                    fontSize = com.schedule.rachelding.ui.theme.cds.CdsType.bodySm,
                                )
                                androidx.compose.foundation.layout.Row(
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement
                                        .spacedBy(CdsSpace.sm),
                                ) {
                                    if (!closed) {
                                        // 重试只对「可能还能好」的错误有意义；已截止的再点一次还是 403
                                        androidx.compose.material3.FilledTonalButton(
                                            onClick = { vm.retryDetail() },
                                            shape = CdsRadius.shapePill,
                                            colors = androidx.compose.material3.ButtonDefaults
                                                .filledTonalButtonColors(
                                                    containerColor = HwColor.brandSoft,
                                                    contentColor = HwColor.brandOnSoft,
                                                ),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            androidx.compose.material3.Text("重试")
                                        }
                                    }
                                    androidx.compose.material3.Button(
                                        onClick = { vm.dismissDetailError() },
                                        shape = CdsRadius.shapePill,
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                            containerColor = HwColor.brandFill,
                                            contentColor = androidx.compose.ui.graphics.Color.White,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        androidx.compose.material3.Text("知道了")
                                    }
                                }
                            }
                        }
                    }
                }

                // ③ 验证码弹窗（自适应暗色模式与系统栏图标）
                if (state.captcha != null && !state.captchaDismissed) {
                    var captchaInput by remember { mutableStateOf("") }
                    Dialog(onDismissRequest = { vm.dismissCaptcha() }) {
                        SyncSystemBarIcons()
                        val dialogShape = CdsRadius.shapeXxl
                        Surface(
                            shape = dialogShape,
                            color = HwColor.card,
                            modifier = Modifier
                                .then(CdsShadow.popover(dialogShape))
                                .border(0.5.dp, HwColor.hairline, dialogShape),
                        ) {
                            Box(Modifier.padding(CdsSpace.lg)) {
                                CaptchaBlock(
                                    image = state.captchaImage,
                                    busy = state.captchaBusy,
                                    code = captchaInput,
                                    onCodeChange = { captchaInput = it },
                                    onReload = vm::loadCaptcha,
                                    onSubmit = { vm.submitCaptcha(captchaInput) },
                                    onDismiss = vm::dismissCaptcha,
                                    hint = state.message.orEmpty(),
                                    hintIsError = state.messageIsError,
                                )
                            }
                        }
                    }
                }
            }
}

/**
 * 通知中心恢复信号。
 *
 * 长按通知里的作业时，通知中心会先收起，让作业覆盖层可见；
 * 作业覆盖层关闭时把这里置 true，课表页看到后重新把通知中心浮出来 —— 这样
 * 「返回」回到的是通知中心，而不是主界面。
 */
object NoticeCenterResume {
    var pending by androidx.compose.runtime.mutableStateOf(false)
}
