package com.aggapp.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aggapp.app.di.AppGraph
import com.aggapp.app.ui.theme.AggTheme
import com.aggapp.app.update.AppUpdateEffect
import com.aggapp.core.model.Platform
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.dhuers.app.ui.common.EmilRoute
import com.dhuers.app.ui.common.GlassTabBar
import com.dhuers.app.ui.common.SyncSystemBarIcons
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsSurface

/**
 * 快递模块的宿主。
 *
 * 现在两种进入方式都能用：
 *   · 独立 Activity（历史入口，保留）；
 *   - DHUers 主界面里的覆盖层（走 EmilRoute，动画与其他二级页一致）。
 * 两边都是 [AggScaffold]，状态栏沉浸与反色也在这里统一。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AggTheme {
                SyncSystemBarIcons()
                AppUpdateEffect()
                AggScaffold(onExit = { finish() })
            }
        }
    }
}

/** 三个 tab：身份码 / 快递 / 我的。id 用 0..2，和 GlassTabBar 的 selectedId 对应。 */
private val AggTabs = listOf(
    Triple(0, Icons.Filled.QrCode2, "身份码"),
    Triple(1, Icons.Filled.LocalShipping, "快递"),
    Triple(2, Icons.Filled.Person, "我的"),
)

private fun routeOf(id: Int): String = when (id) {
    0 -> "idcode"
    2 -> "mine"
    else -> "express"
}

@Composable
fun AggScaffold(
    /** 关闭整个快递界面（覆盖层里由主界面接管；独立 Activity 里就是 finish） */
    onExit: () -> Unit = {},
    /** 默认落在哪个 tab：0 身份码 / 1 快递 / 2 我的 —— 按需求默认快递 */
    initialTab: Int = 1,
) {
    var tab by remember { mutableStateOf(initialTab) }
    var platformLoginOpen by rememberSaveable { mutableStateOf(false) }
    var platformLoginInitial by rememberSaveable { mutableStateOf(Platform.TAOBAO.name) }
    val backdrop = rememberLayerBackdrop()
    val context = LocalContext.current
    val mainVm: MainViewModel = viewModel(factory = AppGraph.mainFactory())
    val mineVm: MineViewModel = viewModel(factory = AppGraph.mineFactory())
    val mineState by mineVm.state.collectAsState()

    // 统一在宿主消费 MineViewModel 的 Toast 提示，避免主页与平台登录子页重复弹出
    LaunchedEffect(mineState.message) {
        mineState.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            mineVm.consumeMessage()
        }
    }

    // 三个主页面下按返回退出整个快递界面；二级「平台登录」页由其内部 BackHandler 接管退回「我的」
    androidx.activity.compose.BackHandler(enabled = !platformLoginOpen) { onExit() }

    Box(Modifier.fillMaxSize().background(CdsSurface.s0)) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            when (tab) {
                0 -> IdCodeScreen(mainVm)
                2 -> MineScreen(
                    vm = mineVm,
                    onOpenPlatformLogin = { target ->
                        val fallback = Platform.entries
                            .firstOrNull { it.enabled && mineState.loginStates[it]?.loggedIn != true }
                            ?: Platform.entries.firstOrNull { it.enabled }
                            ?: Platform.TAOBAO
                        platformLoginInitial = (target ?: fallback).name
                        platformLoginOpen = true
                    },
                )
                else -> ExpressScreen(
                    onOpenPlatformCode = { platform ->
                        // 点包裹上的平台标识 → 切到身份码并选中该平台
                        mainVm.select(platform)
                        tab = 0
                    },
                )
            }
        }

        GlassTabBar(
            tabs = AggTabs,
            selectedId = tab,
            onTabSelected = { tab = it },
            backdrop = backdrop,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = CdsSpace.sm),
        )

        if (platformLoginOpen) {
            androidx.activity.compose.BackHandler(enabled = true) { platformLoginOpen = false }
            EmilRoute(key = "agg_platform_login") {
                PlatformLoginScreen(
                    vm = mineVm,
                    initialPlatform = Platform.entries.firstOrNull { it.name == platformLoginInitial }
                        ?: Platform.TAOBAO,
                    onBack = { platformLoginOpen = false },
                )
            }
        }
    }
}
