package com.dhuers.app.ui.power

import androidx.activity.compose.BackHandler
import com.dhuers.app.ui.theme.cds.cdsTopHighlight
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import com.dhuers.app.ui.theme.cds.CdsLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.dhuers.app.ui.theme.cds.CdsRole
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.PowerApi
import com.dhuers.app.data.local.Crypto
import com.dhuers.app.data.local.PowerHistoryStore
import com.dhuers.app.data.local.PowerPoint
import com.dhuers.app.data.local.PowerStore
import com.dhuers.app.ui.glass.liquidPress
import com.dhuers.app.ui.theme.BrandGreen
import com.dhuers.app.ui.theme.CardWhite
import com.dhuers.app.ui.theme.Hairline
import com.dhuers.app.ui.theme.InkDark
import com.dhuers.app.ui.theme.InkGray
import com.dhuers.app.ui.theme.InkMid
import com.dhuers.app.ui.theme.appBackground
import com.dhuers.app.ui.theme.cds.CdsMotion
import com.dhuers.app.ui.theme.cds.CdsReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Step {
    Login, Building, Floor, Room, Detail,
    /** 空调绑定的三级：校区 → 楼栋 → 房间 */
    AirCampus, AirBuilding, AirRoom,
}

/**
 * 电费：余额 + 跳缴费。
 *
 * 绑定是四级下钻（校区 → 楼栋 → 楼层 → 房间），房间取列表里的 id，
 * 不能手填房间号——填 "501" 会命中另一台 MQTT 设备，读数永远是 0。
 */
@Composable
fun PowerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var config by remember { mutableStateOf(PowerStore.load(context)) }
    var step by remember { mutableStateOf(if (config.bound) Step.Detail else Step.Login) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var meter by remember { mutableStateOf<PowerApi.Meter?>(null) }
    var askRebind by remember { mutableStateOf(false) }
    var airCampus by remember { mutableStateOf("") }
    var airBuilding by remember { mutableStateOf("") }
    var airItems by remember { mutableStateOf<List<PowerApi.Node>>(emptyList()) }

    var account by remember { mutableStateOf(config.account) }
    var password by remember { mutableStateOf("") }
    var campuses by remember { mutableStateOf<List<PowerApi.Node>>(emptyList()) }
    var buildings by remember { mutableStateOf<List<PowerApi.Node>>(emptyList()) }
    var floors by remember { mutableStateOf<List<PowerApi.Node>>(emptyList()) }
    var rooms by remember { mutableStateOf<List<PowerApi.Node>>(emptyList()) }

    /** 拿 token：本地有就用，没有就现登。 */
    suspend fun token(): String {
        val cfg = PowerStore.load(context)
        if (cfg.token.isNotBlank()) return cfg.token
        val pwd = Crypto.decrypt(cfg.passwordEnc)
        val session = PowerApi.login(cfg.account, pwd)
        val next = cfg.copy(token = session.token, tokenAt = System.currentTimeMillis())
        PowerStore.save(context, next)
        config = next
        return session.token
    }

    /** 掉登录态时清 token，回登录页。 */
    fun relaunchOnAuthFailure(message: String?) {
        if (message != null && message.contains("登录")) {
            val cfg = PowerStore.load(context).copy(token = "")
            PowerStore.save(context, cfg)
            config = cfg
            step = Step.Login
        }
    }

    fun loadMeter() {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = PowerStore.load(context)
                    fun query(tk: String) = PowerApi.meter(
                        tk, cfg.campusId, cfg.buildingId, cfg.floorId, cfg.roomId,
                    )

                    suspend fun attempt(allowRelogin: Boolean): PowerApi.Meter {
                        try {
                            return query(cfg.token.ifBlank { token() })
                        } catch (e: PowerApi.AuthExpired) {
                            // 被网页登录顶掉了（单点），用存的密码静默重登一次
                            if (!allowRelogin) throw e
                            val pwd = Crypto.decrypt(cfg.passwordEnc)
                            if (pwd.isBlank()) throw e
                            val fresh = PowerApi.login(cfg.account, pwd)
                            PowerStore.save(
                                context,
                                cfg.copy(token = fresh.token, tokenAt = System.currentTimeMillis()),
                            )
                            return query(fresh.token)
                        } catch (e: Exception) {
                            // 新开普那侧会间歇性吐「参数错误」——同一组 id 换个时刻就能过。
                            // 隔 700ms 再试一次，多数情况第二次就回来了。
                            if (e is PowerApi.AuthExpired) throw e
                            kotlinx.coroutines.delay(700)
                            return query(cfg.token.ifBlank { token() })
                        }
                    }

                    val m = attempt(true)
                    val base = PowerStore.load(context)
                    // 空调是另一套系统，查不到不该把照明这次刷新也带崩
                    val air = if (base.airBound) {
                        runCatching { PowerApi.airBalance(base.airUser, base.airId) }.getOrNull()
                    } else null
                    val next = base.copy(
                        battery = m.battery,
                        deviceName = m.deviceName,
                        deviceCode = m.deviceCode,
                        airMoney = air ?: base.airMoney,
                        meterAt = System.currentTimeMillis(),
                    )
                    PowerStore.save(context, next)
                    next to m
                }
            }
            outcome.onSuccess { (cfg, m) ->
                config = cfg
                meter = m
                error = null
                step = Step.Detail
            }.onFailure { e ->
                error = e.message ?: e.javaClass.simpleName
            }
            loading = false
        }
    }

    // ── 空调绑定：校区 → 楼栋 → 房间，最后一步服务端返回 dormitory_id ──
    fun pickAirCampus(campus: String) {
        airCampus = campus
        loading = true
        error = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PowerApi.airBuildings(campus) } }
            r.onSuccess { list ->
                airItems = list.map { PowerApi.Node(it, it) }
                step = Step.AirBuilding
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
            loading = false
        }
    }

    fun pickAirBuilding(building: String) {
        airBuilding = building
        loading = true
        error = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { PowerApi.airRooms(airCampus, building) }
            }
            r.onSuccess { list ->
                airItems = list.map { PowerApi.Node(it, it) }
                step = Step.AirRoom
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
            loading = false
        }
    }

    fun pickAirRoom(number: String) {
        loading = true
        error = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { PowerApi.airBind(airCampus, airBuilding, number) }
            }
            r.onSuccess { (user, id) ->
                val cfg = PowerStore.load(context).copy(airUser = user, airId = id)
                PowerStore.save(context, cfg)
                config = cfg
                step = Step.Detail
                loadMeter()
            }.onFailure { error = it.message ?: it.javaClass.simpleName }
            loading = false
        }
    }

    fun pickCampus(node: PowerApi.Node) {
        loading = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val t = token()
                    t to PowerApi.buildings(t, node.value)
                }
            }
            outcome.onSuccess { (_, list) ->
                buildings = list
                val cfg = PowerStore.load(context).copy(
                    campusId = node.value, campusName = node.name,
                )
                PowerStore.save(context, cfg)
                config = cfg
                step = Step.Building
            }.onFailure { e ->
                error = e.message ?: e.javaClass.simpleName
            }
            loading = false
        }
    }

    fun pickBuilding(node: PowerApi.Node) {
        loading = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = PowerStore.load(context)
                    PowerApi.floors(token(), cfg.campusId, node.value)
                }
            }
            outcome.onSuccess { list ->
                floors = list
                val cfg = PowerStore.load(context).copy(
                    buildingId = node.value, buildingName = node.name,
                    floorId = "", floorName = "", roomId = "", roomName = "",
                )
                PowerStore.save(context, cfg)
                config = cfg
                step = Step.Floor
            }.onFailure { e ->
                error = e.message ?: e.javaClass.simpleName
            }
            loading = false
        }
    }

    fun pickFloor(node: PowerApi.Node) {
        loading = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = PowerStore.load(context)
                    PowerApi.rooms(token(), cfg.campusId, cfg.buildingId, node.value)
                }
            }
            outcome.onSuccess { list ->
                rooms = list
                val cfg = PowerStore.load(context).copy(
                    floorId = node.value, floorName = node.name,
                    roomId = "", roomName = "",
                )
                PowerStore.save(context, cfg)
                config = cfg
                step = Step.Room
            }.onFailure { e ->
                error = e.message ?: e.javaClass.simpleName
            }
            loading = false
        }
    }

    fun pickRoom(node: PowerApi.Node) {
        val cfg = PowerStore.load(context).copy(
            roomId = node.value, roomName = node.name,
        )
        PowerStore.save(context, cfg)
        config = cfg
        loadMeter()
    }

    fun doLogin() {
        if (account.isBlank() || password.isBlank()) {
            error = "学号和密码都要填"
            return
        }
        loading = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val session = PowerApi.login(account, password)
                    val list = PowerApi.campuses(session.token)
                    session to list
                }
            }
            outcome.onSuccess { (session, list) ->
                campuses = list
                val cfg = PowerStore.load(context).copy(
                    account = account,
                    passwordEnc = Crypto.encrypt(password),
                    token = session.token,
                    tokenAt = System.currentTimeMillis(),
                )
                PowerStore.save(context, cfg)
                config = cfg
                if (list.size == 1) {
                    pickCampus(list.first())
                } else {
                    step = Step.Building
                }
            }.onFailure { e ->
                error = e.message ?: e.javaClass.simpleName
            }
            loading = false
        }
    }

    /** 详情态第一次进来直接查一次读数。 */
    LaunchedEffect(Unit) {
        if (step == Step.Detail && meter == null && config.bound) {
            meter = config.battery.takeIf { it.isNotBlank() }?.let {
                PowerApi.Meter(it, config.deviceName, config.deviceCode, config.roomId)
            }
            loadMeter()
        }
    }

    BackHandler {
        when (step) {
            Step.AirRoom -> step = Step.AirBuilding
            Step.AirBuilding -> step = Step.AirCampus
            Step.AirCampus -> step = Step.Detail
            Step.Detail, Step.Login -> onBack()
            Step.Room -> step = Step.Floor
            Step.Floor -> step = Step.Building
            Step.Building -> step = Step.Login
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(appBackground())
            // 这一页是盖在课表上的浮层。空白处不消费事件的话，
            // 手指会落到下面的课程格子上——点空白就等于点课。
            // 挂一个无涟漪的 clickable 把整页的空白兜住，子元素的点击不受影响。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {}
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = CdsSpace.sm, end = CdsSpace.md, top = CdsSpace.xs, bottom = CdsSpace.hairline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(CdsRadius.xl))
                    .liquidPress(pressedScale = 0.985f) {
                        when (step) {
                            Step.Detail, Step.Login -> onBack()
                            Step.Room -> step = Step.Floor
                            Step.Floor -> step = Step.Building
                            Step.Building -> step = Step.Login
                            Step.AirRoom -> step = Step.AirBuilding
                            Step.AirBuilding -> step = Step.AirCampus
                            Step.AirCampus -> step = Step.Detail
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(CdsIcons.ArrowBack, "返回", tint = InkDark, modifier = Modifier.size(21.dp)) }

            Text(
                "电费",
                modifier = Modifier
                    .weight(1f)
                    .padding(start = CdsSpace.sm),
                fontSize = CdsType.titleLg,
                fontWeight = FontWeight.SemiBold,
                color = InkDark,
            )

            if (step == Step.Detail) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(CdsRadius.xl))
                        .liquidPress(pressedScale = 0.985f) { if (!loading) loadMeter() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp, color = InkMid)
                    } else {
                        Icon(CdsIcons.Refresh, "刷新", tint = InkMid, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val w = if (CdsReduceMotion.enabled) 0 else 28
                (slideInHorizontally(CdsMotion.base()) { if (forward) it / 3 else -it / 3 } + fadeIn(CdsMotion.base())) togetherWith
                    (slideOutHorizontally(CdsMotion.snap()) { if (forward) -it / 6 else it / 6 } + fadeOut(CdsMotion.snap()))
            },
            label = "powerStep",
        ) { current ->
            when (current) {
                Step.Login -> LoginPane(
                    account = account,
                    password = password,
                    loading = loading,
                    error = error,
                    onAccount = { account = it.trim() },
                    onPassword = { password = it },
                    onSubmit = { doLogin() },
                )
                Step.Building -> PickerPane(
                    title = "选楼栋",
                    breadcrumb = config.campusName,
                    items = buildings,
                    loading = loading,
                    error = error,
                    onPick = { pickBuilding(it) },
                    onRetry = { campuses.firstOrNull()?.let { pickCampus(it) } },
                )
                Step.Floor -> PickerPane(
                    title = "选楼层",
                    breadcrumb = listOf(config.campusName, config.buildingName)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    items = floors,
                    loading = loading,
                    error = error,
                    onPick = { pickFloor(it) },
                    onRetry = { error = null },
                )
                Step.Room -> PickerPane(
                    title = "选房间",
                    breadcrumb = listOf(config.buildingName, config.floorName)
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    items = rooms,
                    loading = loading,
                    error = error,
                    onPick = { pickRoom(it) },
                    onRetry = { error = null },
                )
                Step.AirCampus -> PickerPane(
                    title = "选校区",
                    breadcrumb = "空调电费 · 绑定",
                    items = PowerApi.AIR_CAMPUSES.map { PowerApi.Node(it, it) },
                    loading = loading,
                    error = error,
                    onPick = { pickAirCampus(it.value) },
                    onRetry = { error = null },
                )
                Step.AirBuilding -> PickerPane(
                    title = "选宿舍楼",
                    breadcrumb = airCampus,
                    items = airItems,
                    loading = loading,
                    error = error,
                    onPick = { pickAirBuilding(it.value) },
                    onRetry = { pickAirCampus(airCampus) },
                )
                Step.AirRoom -> PickerPane(
                    title = "选房间",
                    breadcrumb = "$airCampus $airBuilding",
                    items = airItems,
                    loading = loading,
                    error = error,
                    onPick = { pickAirRoom(it.value) },
                    onRetry = { pickAirBuilding(airBuilding) },
                )
                Step.Detail -> DetailPane(
                    config = config,
                    meter = meter,
                    loading = loading,
                    error = error,
                    onRebind = { askRebind = true },
                    onRefresh = { if (!loading) loadMeter() },
                    onAirBind = { error = null; step = Step.AirCampus },
                    onAirRecharge = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(
                                        PowerApi.airRechargeUrl(config.airUser, config.airId)
                                    ),
                                )
                            )
                        }
                    },
                )
            }
        }
    }

    // 重新配置：先问清是照明还是空调，两个是完全不同的系统
    if (askRebind) {
        com.dhuers.app.ui.common.AppAlertDialog(
            onDismissRequest = { askRebind = false },
            title = { Text("重新配置") },
            text = { Text("要重新配置哪一项？", fontSize = CdsType.body, color = InkMid) },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        askRebind = false
                        step = Step.Login
                    }
                ) { Text("照明电费") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        askRebind = false
                        error = null
                        step = Step.AirCampus
                    }
                ) { Text("空调电费") }
            },
        )
    }
}

@Composable
private fun LoginPane(
    account: String,
    password: String,
    loading: Boolean,
    error: String?,
    onAccount: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Column(Modifier.padding(horizontal = CdsLayout.gutter)) {
        Spacer(Modifier.height(CdsSpace.sm))
        Text(
            "用校园卡平台的学号密码登录，\n一次绑定，之后自动续期。",
            fontSize = CdsType.body,
            color = InkGray,
            lineHeight = 21.sp,
        )
        Spacer(Modifier.height(CdsSpace.xl))
        OutlinedTextField(
            value = account,
            onValueChange = onAccount,
            label = { Text("学号") },
            singleLine = true,
            shape = RoundedCornerShape(CdsRadius.xl),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(CdsSpace.md))
        OutlinedTextField(
            value = password,
            onValueChange = onPassword,
            label = { Text("密码") },
            singleLine = true,
            shape = RoundedCornerShape(CdsRadius.xl),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(CdsSpace.xl))
        PrimaryButton("继续", loading) { onSubmit() }
        error?.let {
            Spacer(Modifier.height(CdsSpace.md))
            Text(it, fontSize = CdsType.bodySm, color = com.dhuers.app.ui.theme.cds.CdsRole.danger, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun PickerPane(
    title: String,
    breadcrumb: String,
    items: List<PowerApi.Node>,
    loading: Boolean,
    error: String?,
    onPick: (PowerApi.Node) -> Unit,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CdsSpace.xl, vertical = CdsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = CdsType.body, fontWeight = FontWeight.Medium, color = InkDark)
            if (breadcrumb.isNotBlank()) {
                Spacer(Modifier.size(8.dp))
                Text(breadcrumb, fontSize = CdsType.bodySm, color = InkGray, maxLines = 1)
            }
        }

        when {
            loading && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = InkMid)
            }
            error != null && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, fontSize = CdsType.body, color = com.dhuers.app.ui.theme.cds.CdsRole.danger)
                    Spacer(Modifier.height(CdsSpace.sm))
                    Text(
                        "重试",
                        fontSize = CdsType.body,
                        color = BrandGreen,
                        modifier = Modifier
                            .clip(RoundedCornerShape(CdsRadius.panel))
                            .liquidPress { onRetry() }
                            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                    )
                }
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("没有数据", fontSize = CdsType.body, color = InkGray)
            }
            else -> LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = CdsSpace.lg),
                verticalArrangement = Arrangement.spacedBy(CdsSpace.hairline),
            ) {
                itemsIndexed(items, key = { _, n -> n.value }) { index, node ->
                    NodeRow(node = node, index = index, onClick = { onPick(node) })
                }
                item { Spacer(Modifier.height(28.dp)) }
            }
        }
    }
}

@Composable
private fun NodeRow(node: PowerApi.Node, index: Int, onClick: () -> Unit) {
    // 错峰入场：每行晚 30ms，最多压到 300ms，长列表不会拖尾
    val appear = remember(node.value) { Animatable(if (CdsReduceMotion.enabled) 1f else 0f) }
    LaunchedEffect(node.value) {
        if (CdsReduceMotion.enabled) {
            appear.snapTo(1f)
        } else {
            delay((index.coerceAtMost(10) * 30).toLong())
            appear.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 14f
            }
            .clip(RoundedCornerShape(CdsRadius.xl))
            .liquidPress(pressedScale = 0.985f) { onClick() }
            .padding(horizontal = CdsSpace.md, vertical = CdsSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(node.name, fontSize = CdsType.title, color = InkDark, modifier = Modifier.weight(1f))
        Icon(
            CdsIcons.ChevronRight,
            null,
            tint = InkGray,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun DetailPane(
    config: PowerStore.Config,
    meter: PowerApi.Meter?,
    loading: Boolean,
    error: String?,
    onRebind: () -> Unit,
    onRefresh: () -> Unit,
    onAirBind: () -> Unit,
    onAirRecharge: () -> Unit,
) {
    // 卡片入场：0.96 → 1 + 淡入，200ms ease-out
    val appear = remember { Animatable(if (CdsReduceMotion.enabled) 1f else 0.96f) }
    val fade = remember { Animatable(if (CdsReduceMotion.enabled) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!CdsReduceMotion.enabled) {
            appear.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
            fade.animateTo(1f, tween(CdsMotion.durBase, easing = CdsMotion.EaseOut))
        }
    }

    val batteryText = meter?.battery ?: config.battery.ifBlank { "—" }
    val batteryValue = batteryText.toDoubleOrNull()
    val low = batteryValue != null && batteryValue < 10.0

    // ② 采样：两套系统各写各的文件（照明=度，空调=元），一天只留最后一条。
    val historyCtx = androidx.compose.ui.platform.LocalContext.current
    var lightHistory by remember { mutableStateOf<List<PowerPoint>>(emptyList()) }
    var lightLeft by remember { mutableStateOf<Double?>(null) }
    var airHistory by remember { mutableStateOf<List<PowerPoint>>(emptyList()) }
    var airLeft by remember { mutableStateOf<Double?>(null) }

    LaunchedEffect(meter?.battery) {
        val v = meter?.battery?.toDoubleOrNull()
        val loaded = withContext(Dispatchers.IO) {
            val store = PowerHistoryStore(historyCtx, PowerHistoryStore.LIGHT)
            if (v != null) runCatching { store.record(v) }
            store.load() to store.daysLeft()
        }
        lightHistory = loaded.first
        lightLeft = loaded.second
    }

    // 空调走的是另一套接口，余额单位是元；同样一天一条
    LaunchedEffect(config.airMoney, config.airBound) {
        val money = config.airMoney.replace(",", "").trim().toDoubleOrNull()
        val loaded = withContext(Dispatchers.IO) {
            val store = PowerHistoryStore(historyCtx, PowerHistoryStore.AIR)
            if (money != null && config.airBound) runCatching { store.record(money) }
            store.load() to store.daysLeft()
        }
        airHistory = loaded.first
        airLeft = loaded.second
    }

    // 加了曲线后一屏放不下，整页滚动；原来的「三分线居中」不再成立
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = CdsLayout.cardPaddingLg),
    ) {
        Spacer(Modifier.height(CdsSpace.sm))

        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = appear.value
                    scaleY = appear.value
                    alpha = fade.value
                }
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .padding(horizontal = CdsSpace.xl, vertical = CdsSpace.xl),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    config.place.ifBlank { "我的宿舍" },
                    fontSize = CdsType.body,
                    color = InkGray,
                    modifier = Modifier.weight(1f),
                )
                if (low) {
                    Text(
                        "余额偏低",
                        fontSize = CdsType.caption,
                        color = com.dhuers.app.ui.theme.cds.CdsRole.danger,
                        modifier = Modifier
                            .clip(RoundedCornerShape(CdsRadius.lg))
                            .background(com.dhuers.app.ui.theme.cds.CdsRole.danger.copy(alpha = 0.08f))
                            .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.hairline),
                    )
                }
            }

            Spacer(Modifier.height(CdsSpace.lg))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    batteryText,
                    // 等宽数字，刷新时不会左右抖
                    style = androidx.compose.ui.text.TextStyle(
                        fontFeatureSettings = "tnum",
                        fontSize = CdsType.numXl,
                        fontWeight = FontWeight.Bold,
                        color = InkDark,
                        letterSpacing = (-1.5).sp,
                    ),
                )
                Text(
                    "度",
                    fontSize = CdsType.body,
                    color = InkGray,
                    modifier = Modifier.padding(start = CdsSpace.sm, bottom = CdsSpace.md),
                )
            }

            Spacer(Modifier.height(CdsSpace.xl))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Hairline),
            )
            Spacer(Modifier.height(CdsSpace.lg))

            Text(
                meter?.deviceName?.takeIf { it.isNotBlank() }
                    ?: config.deviceName.ifBlank { "电表" },
                fontSize = CdsType.body,
                color = InkMid,
            )
            Spacer(Modifier.height(CdsSpace.xs))
            Text(
                meter?.deviceCode?.takeIf { it.isNotBlank() }
                    ?: config.deviceCode.ifBlank { "—" },
                fontSize = CdsType.caption,
                color = InkGray,
            )

            Spacer(Modifier.height(20.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        loading -> "正在读取…"
                        config.meterAt > 0 -> "更新于 " + SimpleDateFormat(
                            "HH:mm", Locale.CHINA,
                        ).format(Date(config.meterAt))
                        else -> "还没读到"
                    },
                    fontSize = CdsType.caption,
                    color = InkGray,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (loading) "读取中" else "刷新",
                    fontSize = CdsType.caption,
                    color = if (loading) InkGray else BrandGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(CdsRadius.lg))
                        .liquidPress(enabled = !loading, pressedScale = 0.985f) { onRefresh() }
                        .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
                )
            }
        }

        // ── 照明余额曲线：30 天。跌破 10 度的段转红，往上跳的点是充值 ──
        Spacer(Modifier.height(CdsSpace.md))
        PowerTrendCard(
            label = "近 30 天",
            unit = "度",
            points = lightHistory,
            decimals = 1,
            lowThreshold = 10.0,
            rechargeJump = 0.4,
            daysLeft = lightLeft,
            modifier = Modifier.graphicsLayer { alpha = fade.value },
        )

        // ── 空调电费：另一套系统（hfopte 智能用电），单位是元不是度，
        //    所以不做成第二张大卡，压成一行式，层级让给上面的照明。
        Spacer(Modifier.height(CdsSpace.md))
        Row(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = fade.value }
                .clip(RoundedCornerShape(CdsRadius.composer))
                .background(CardWhite).cdsTopHighlight()
                .padding(horizontal = CdsLayout.cardPaddingLg, vertical = CdsLayout.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 数字这块点一下 = 刷新余额，别跟「充值」抢同一个手势
            Column(
                Modifier
                    .weight(1f)
                    .liquidPress(pressedScale = 0.99f) { onRefresh() },
            ) {
                Text("空调", fontSize = CdsType.bodySm, color = InkGray)
                Spacer(Modifier.height(CdsSpace.sm))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (config.airBound) config.airMoney.ifBlank { "—" } else "未绑定",
                        style = androidx.compose.ui.text.TextStyle(
                            fontFeatureSettings = "tnum",
                            fontSize = if (config.airBound) 26.sp else 15.sp,
                            fontWeight = if (config.airBound) FontWeight.Bold else FontWeight.Medium,
                            color = if (config.airBound) InkDark else InkGray,
                        ),
                    )
                    if (config.airBound) {
                        Text(
                            "元",
                            fontSize = CdsType.bodySm,
                            color = InkGray,
                            modifier = Modifier.padding(start = CdsSpace.xs, bottom = CdsSpace.xs),
                        )
                    }
                }
            }
            Text(
                if (config.airBound) "充值" else "绑定",
                fontSize = CdsType.bodySm,
                color = BrandGreen,
                modifier = Modifier
                    .clip(RoundedCornerShape(CdsRadius.lg))
                    .liquidPress(pressedScale = 0.985f) {
                        if (config.airBound) onAirRecharge() else onAirBind()
                    }
                    .padding(horizontal = CdsSpace.sm, vertical = CdsSpace.xs),
            )
            Icon(
                CdsIcons.ChevronRight,
                null,
                tint = InkGray,
                modifier = Modifier
                    .padding(start = CdsSpace.hairline)
                    .size(16.dp),
            )
        }

        // 空调的曲线压在下面一层：矮一半、字号小一档，不跟照明抢视线
        if (config.airBound) {
            Spacer(Modifier.height(CdsSpace.md))
            PowerTrendCard(
                label = "空调 · 近 30 天",
                unit = "元",
                points = airHistory,
                decimals = 2,
                lowThreshold = 5.0,
                rechargeJump = 1.0,
                daysLeft = airLeft,
                compact = true,
                modifier = Modifier.graphicsLayer { alpha = fade.value },
            )
        }

        error?.let {
            Spacer(Modifier.height(CdsSpace.md))
            Text(
                it,
                fontSize = CdsType.bodySm,
                color = com.dhuers.app.ui.theme.cds.CdsRole.danger,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = CdsSpace.xs),
            )
        }

        Spacer(Modifier.height(CdsSpace.lg))

        Text(
            "重新配置",
            fontSize = CdsType.bodySm,
            color = InkGray,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(CdsRadius.panel))
                .liquidPress(pressedScale = 0.985f) { onRebind() }
                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun PrimaryButton(text: String, loading: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(CdsRadius.xxl))
            .background(BrandGreen)
            .liquidPress(enabled = !loading, pressedScale = 0.985f) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            Text(text, fontSize = CdsType.title, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
    }
}
