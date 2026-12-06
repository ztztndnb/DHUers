package com.aggapp.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aggapp.app.di.AppGraph
import com.aggapp.app.ui.theme.AggTheme
import com.aggapp.app.update.AppUpdateEffect
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.schedule.rachelding.ui.common.GlassTabBar
import com.schedule.rachelding.ui.common.SyncSystemBarIcons
import com.schedule.rachelding.ui.theme.cds.CdsSpace
import com.schedule.rachelding.ui.theme.cds.CdsSurface

/**
 * 快递模块的宿主。
 *
 * 现在两种进入方式都能用：
 *   · 独立 Activity（历史入口，保留）；
 *   · SchedR 主界面里的覆盖层（走 EmilRoute，动画与电费/座位一致）。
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
    val backdrop = rememberLayerBackdrop()
    val mainVm: MainViewModel = viewModel(factory = AppGraph.mainFactory())

    // 三个页面下按返回都退出整个界面，而不是回上一个 tab
    androidx.activity.compose.BackHandler(enabled = true) { onExit() }

    Box(Modifier.fillMaxSize().background(CdsSurface.s0)) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            when (tab) {
                0 -> IdCodeScreen(mainVm)
                2 -> MineScreen()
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
    }
}
