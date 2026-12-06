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
                AggScaffold()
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
fun AggScaffold(navController: NavHostController = rememberNavController()) {
    val backStack by navController.currentBackStackEntryAsState()
    val current = backStack?.destination?.route ?: "express"
    val selectedId = when (current) {
        "idcode" -> 0
        "mine" -> 2
        else -> 1
    }
    val backdrop = rememberLayerBackdrop()

    Box(Modifier.fillMaxSize().background(CdsSurface.s0)) {
        NavHost(
            navController = navController,
            startDestination = "express",
            // 内容层交给 backdrop，底栏玻璃才有东西可折射
            modifier = Modifier.fillMaxSize().layerBackdrop(backdrop),
            // 覆盖层入场由 EmilRoute 负责；这里只管 tab 之间切换，避免两层淡入叠在一起
            enterTransition = { fadeIn(tween(140)) },
            exitTransition = { fadeOut(tween(100)) },
            popEnterTransition = { fadeIn(tween(140)) },
            popExitTransition = { fadeOut(tween(100)) },
        ) {
            composable("idcode") {
                IdCodeScreen(viewModel(factory = AppGraph.mainFactory()))
            }
            composable("express") { ExpressScreen() }
            composable("mine") { MineScreen() }
        }

        // 底栏：和 SchedR 主界面同一套液态玻璃（折射 + 药丸滑动 + 边缘高光）
        GlassTabBar(
            tabs = AggTabs,
            selectedId = selectedId,
            onTabSelected = { id ->
                val route = routeOf(id)
                if (route != current) {
                    navController.navigate(route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            },
            backdrop = backdrop,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = CdsSpace.sm),
        )
    }
}
