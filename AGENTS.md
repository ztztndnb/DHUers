# DHUers 开发与贡献指南（AGENTS.md）

> 版本：`v1.0.0`（`appVersionCode=10000`）| `applicationId`：`com.dhuers.app` | `namespace`：`com.schedule.rachelding`
> 本文档整合原 `BUILD.md`、`CONTRIBUTING.md` 与 `DEVELOPMENT.md`，面向开发者与 AI 编码代理；若与实现有出入，以源码为准。

---

## 1. 项目概览与贡献边界

DHUers 基于 [SchedR](https://github.com/Alansmaolt/SchedR)（RachelDing）与 [f3ngka0/youwu](https://github.com/f3ngka0/youwu) 个人非商业修改而来，是面向东华大学学生的 Android 校园工具箱，围绕「课表」聚合成绩、考场、学习通作业、快递取件、U净、好友课表、考研与四六级等功能。

- **主线学校**：东华大学（本科教务 `https://jwgl.dhu.edu.cn/dhu`，CAS 统一身份认证，13 节默认作息，5.0 线性绩点）；同时保留天津工业大学（URP）与梧州职业学院（金智）适配代码。
- **技术定位**：Jetpack Compose 原生 UI + 单 Activity 多覆盖层架构；东华教务走纯 Kotlin `OkHttp` + 内嵌 WebView CAS 认证，历史 URP / 金智协议通过内嵌 Chaquopy CPython 3.12 桥接。
- **设计基调**：Apple HIG 风格的克制与分组清晰，统一使用自建 CDS 设计系统（`ui/theme/cds/`）与 `EmilMotion` 动效体系。

### 合规与贡献红线

- 必须严格遵守根目录 [`LICENSE`](./LICENSE) 与 [`USE-POLICY.md`](./USE-POLICY.md)：仅限个人学习、研究与非商业用途，严禁删除或篡改原作者与上游署名，不得暗示原作者或上游项目为本分支背书。
- **不接受**代刷、代预约、绕过风控、批量注册类改动。
- 不引入广告 SDK、统计 SDK 或信息流。

---

## 2. 技术栈

| 分类 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.4.10（`kotlin.code.style=official`） |
| UI | Jetpack Compose（BOM `2025.12.01`）、Material3、`material-icons-extended` |
| 架构 | 单 Activity + `EmilRoute` Compose 覆盖层；手动 DI（`TimetableApp.AppContainer`）+ Repository + ViewModel |
| 异步 | Kotlin Coroutines / Flow；WorkManager 2.11.2（成绩轮询与后台任务） |
| 网络 | OkHttp 4.12（东华教务、更新检测等）；Chaquopy CPython 3.12 + `urllib`/vendor `requests`（URP / 金智） |
| 序列化 | `kotlinx.serialization` 1.11、`org.json` |
| 存储 | DataStore Preferences（`AppSettings`）+ `filesDir` 本地文件（JSON / 加密会话 / `.lwp`） |
| 扫码 | ZXing embedded 4.3、CameraX + ML Kit |
| 列表交互 | `sh.calvin.reorderable` 3.1（长按拖动排序） |
| 玻璃材质 | `io.github.kyant0:backdrop` / `shapes`（液态玻璃底栏折射） |
| 构建 | AGP 8.13.2、Gradle 8.14.3、JDK 21（CI）/ Java 17（compileOptions）、`compileSdk`/`targetSdk` 36、`minSdk` 26 |

---

## 3. 目录结构

```text
app/src/main/java/
├─ com/schedule/rachelding/          # 主应用（namespace 固定为 com.schedule.rachelding）
│  ├─ MainActivity.kt / TimetableApp.kt  # 单 Activity 入口（AppRoot）、AppContainer 手动依赖容器
│  ├─ data/
│  │  ├─ dhu/                        # 东华大学纯 Kotlin 教务模块（课表/成绩/考场解析、OkHttp 仓库、AES-GCM 会话存储）
│  │  ├─ ScheduleRepository.kt       # 课表同步总分发（按 baseUrl 分发至 DHU / URP / 金智）
│  │  ├─ UrpRepository.kt            # URP 教务会话、成绩、考试、空闲教室
│  │  ├─ WzzyRepository.kt           # 梧州金智教务与调课通知
│  │  ├─ ScoreCache.kt / ScorePollWorker.kt / ScorePollLog.kt
│  │  ├─ backup/ kaoyan/ model/ pickup/ ujing/ update/
│  │  ├─ local/                      # SettingsStore、QuickApps、SheetTools、BottomBarConfig、IconStyleManager 等
│  │  └─ xuexitong/                  # 学习通作业（homework/）与座位预约（SeatRepository）
│  ├─ ui/
│  │  ├─ MainScaffold.kt             # 主框架：液态玻璃底栏、tab 切换、覆盖层、上滑工具面板
│  │  ├─ MainViewModel.kt            # 核心状态机（登录、同步、DHU CAS 触发、设置、更新检查）
│  │  ├─ login/                      # LoginScreen、DhuCasLoginSheet（东华 CAS WebView 覆盖层）
│  │  ├─ study/                      # StudyScreen、DhuStudySections、StudySections、ScoreStats
│  │  ├─ agenda/ schedule/ welcome/ profile/ friends/ discover/ stats/
│  │  ├─ homework/ xuexitong/ ujing/ scan/ update/ navigation/ seat/ freeclassroom/ power/
│  │  ├─ common/                     # EmilMotion 动效、SystemBars、AppDialog
│  │  ├─ glass/                      # 液态玻璃组件
│  │  └─ theme/ + theme/cds/         # CDS 设计系统（颜色、字号、间距、圆角、图标）
│  ├─ notify/                        # 通知、上课闹钟、笔记提醒
│  └─ widget/                        # 桌面小组件（2x2 / 4x2、WidgetClicks、WidgetUpdater）
├─ com/aggapp/                       # 快递「码上取」独立命名空间子模块
│  ├─ app/{di,notify,sms,ui,update}
│  ├─ core/{model,network,storage,webview}
│  └─ platform/{api,jd,pdd,ryll,sf,taobao}
app/src/main/python/                 # Chaquopy 内嵌 Python（URP / 金智桥接、OCR）
app/src/test/java/com/schedule/rachelding/  # JVM 单元测试（DHU 解析/仓库/Cookie、QuickApps 可见性等）
.github/workflows/build.yml          # GitHub Actions CI：单测、APK 构建、可选发 Release
gradle.properties                    # 版本号（appVersionCode / appVersionName）与 Gradle 调参
```

---

## 4. 总体架构与数据流

```text
Compose UI (Screen / Overlay)
   │  事件 / 状态流
   ▼
ViewModel / 状态机（MainViewModel / DhuStudySections / UrpLoader）
   │  调用
   ▼
Repository（DhuRepository / ScheduleRepository / UrpRepository / HomeworkRepository）
   ├─ 东华大学路径：AppRoot 托管 DhuCasLoginSheet（WebView CAS 登录提取 /dhu Cookie）
   │               -> FileDhuSessionStore（Keystore AES-GCM 加密落盘 files/dhu/session.enc）
   │               -> DhuRepository（纯 Kotlin OkHttp，followRedirects=false）直连 jwgl.dhu.edu.cn/dhu
   └─ 历史 URP / 金智路径：Chaquopy 调用 urp_bridge.py / wzzy_bridge.py（cookie 落盘 files/urp/*.lwp）
```

核心架构要点：

- **单 Activity + 覆盖层**：主界面通过 `MainScaffold` 承载 tab；二级功能页及全局东华 CAS 登录覆盖层（托管在 `MainActivity.AppRoot`）统一采用 `EmilRoute` + `BackHandler`，不新建业务 Activity。
- **独立 `applicationId` 与保留 `namespace`**：`applicationId = "com.dhuers.app"` 用于与原版 SchedR 共存安装，`namespace` 保留 `"com.schedule.rachelding"`。凡涉及 `ComponentName(pkg, cls)` 的地方（如 `WidgetClicks`、`IconStyleManager`），第一个参数用 `context.packageName`，组件类名前缀必须使用 `namespace`（`com.schedule.rachelding`）。

---

## 5. 构建、测试与本地环境

### 5.1 环境要求

- JDK 21（CI 与 Gradle 运行时）/ Java 17（`compileOptions`）
- Android SDK Platform 36、Build-Tools 36.0.0、Platform-Tools
- Python 3.12（Chaquopy 构建期使用；若本机缺少 3.12，仍可通过 `compileDebugKotlin` / `compileReleaseKotlin` / `testDebugUnitTest` 做 Kotlin 校验）
- Gradle 8.14.3（优先使用仓库内置 wrapper）
- 本机创建 `local.properties`（已 `.gitignore`），填写 `sdk.dir=<你的 Android SDK 路径>`

### 5.2 常用构建与验证命令

```powershell
# 运行全部 JVM 单元测试（已排除上游遗留失效的 com.fengkao.timetable 旧包）
.\gradlew.bat :app:testDebugUnitTest

# 编译校验（不打包 APK）
.\gradlew.bat :app:compileDebugKotlin :app:compileReleaseKotlin

# 构建 Debug / Release APK
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease
```

- **产物位置**：
  - Debug：`app/build/outputs/apk/debug/DHUers-<version>-debug.apk`（含 `arm64-v8a`、`x86_64`）
  - Release：`app/build/outputs/apk/release/DHUers-<version>-release.apk`（仅 `arm64-v8a`，省约 20 MB Python 运行时与 OpenSSL；ABI 按 task 名动态决定，勿与 `splits.abi` 同时开启）
- **内嵌依赖**：`vendor/` 包含所需的 school-sdk MIT wheel，无需额外下载私有包。

### 5.3 版本号管理

版本号统一维护在 `gradle.properties`（不写死在 `app/build.gradle.kts`，以免每次改版本导致 CI 的 Gradle 缓存失效）：

```properties
appVersionCode=10000
appVersionName=1.0.0
```

### 5.4 本地配置与签名

- **签名**：将 `keystore.properties.example` 复制为 `keystore.properties` 并填写自己的密钥库路径与凭据；未配置时仅生成未签名 Release 包。密钥库（`*.jks`）与 `keystore.properties` 严禁提交。
- **饮水配置**：如需调试饮水模块，可将 `water.properties.example` 复制为 `water.properties`，同样不入库。

### 5.5 桌面 Widget 适配与验证边界

- 2×2、4×2 规格受桌面网格与屏幕比例影响；Android 12+ 对异常偏高格子限制卡片高度，Android 8 到 11 使用宿主原始尺寸。
- 单元测试通过本地 `MockWebServer` 与纯解析样本验证协议与状态处理；真机链路（CAS 校园网登录、通知、支付、蓝牙、短信）须在真机环境下实测确认。

---

## 6. CI 与发布流程（`.github/workflows/build.yml`）

- **触发方式**：推送至 `main`/`master` 自动触发，或手动 `workflow_dispatch`。
- **默认行为**：推送后自动执行 `:app:testDebugUnitTest`，随后编译并上传 APK Artifact（保留 2 天，不自动发 Release）。
- **签名与发版**：
  - 配置 Secrets `KEYSTORE_B64` 与 `KEYSTORE_PROPS` 时产出已签名 Release 包；未配置时自动退化为可直接安装的 Debug 包。
  - 手动触发 `workflow_dispatch` 且勾选 `make_release=true`（需已配置签名）时，通过 `softprops/action-gh-release` 自动创建 `v<appVersionName>` GitHub Release 并附带 Release APK。

---

## 7. 核心业务模块说明

### 7.1 东华大学本科教务（`data/dhu/`）

- **登录与会话**：`DhuCasLoginSheet` 打开 `https://jwgl.dhu.edu.cn/dhu/studenthome.jsp`，跳转至东华 CAS（`auth.dhu.edu.cn`，支持账号密码与企业微信扫码）；回调回 `/dhu/` 后合并读取 `/dhu/studenthome.jsp`、`/dhu/`、`/dhu` 与根路径 Cookie（Tomcat `JSESSIONID` 限定在 `Path=/dhu`），通过 `DhuRepository` 验活并经 `FileDhuSessionStore` 以 Keystore AES-GCM 原子落盘至 `files/dhu/session.enc`。
- **课表**：`POST /dhu/common/semesterSS` 获取学期列表，`POST /dhu/StudentCourseTable/getData` 获取 13×7 课表 HTML 与未排课列表，由 `DhuScheduleParser` 解析 `rowspan`、`<br>` 同格多课与周次信息；默认 13 节作息（08:15 到 21:20）定义于 `dhuDefaultPeriodTimes()`。
- **成绩与 5.0 线性绩点**：`POST /dhu/student/xstj/getXqAfterRxn` 获取入学后学期，`POST /dhu/grade/gradeAnalysis/showPsersonalGrades`（注意上游拼写 `Psersonal`）拉取成绩，由 `DhuScoreParser` 与 `dhuScoreStatsOf()` 计算官方 5.0 线性绩点（60 分起 `0.1 * 成绩 - 5`，60 分以下 0；兼容五级制与 `SFJRJD`/`SFJXF` 标记）。
- **考场查询**：`POST /dhu/StudentExamQuery/getStudentExam`（DataTables 参数）拉取考场，由 `DhuExamParser` 解析并排序。
- **学校快捷入口裁剪**：`QuickAppId.DHU_HIDDEN`（`power`、`seat`、`notices`）在选中东华大学时自动从首页「常用应用」与「上滑工具栏」隐藏（含编辑态候选项），切换其他学校自动恢复。

### 7.2 其他保留与复用模块

- **课表合并**：手动课程（`settings.customCourses`）与教务课程统一通过 `EffectiveCourses` / `mergedCourses` 合并，好友共同空闲等模块必须读取合并结果。
- **学习通作业**（`data/xuexitong/homework/`、`ui/homework/`）：独立于教务登录，覆盖层承载列表与作答。
- **快递聚合**（`com.aggapp/**`）：多平台身份码与包裹动态，经 `AggTheme` + `AggScaffold` 覆盖层接入。
- **U净 / 好友课表 / 考研与四六级 / 通知闹钟**：分别位于 `data/ujing`、`ui/friends`、`data/kaoyan`、`notify/`。
- **应用内更新**（`data/update/UpdateChecker.kt`）：默认检测 `https://api.github.com/repos/ztztndnb/DHUers/releases/latest`，支持在高级设置中自定义清单地址；由 `MainScaffold` 在 `ON_RESUME` 时按 12 小时节流触发。
- **历史 URP / 金智模块**：`UrpRepository` + `urp_bridge.py`、`WzzyRepository` + `wzzy_bridge.py` 仍保留在代码中，便于切换学校使用。

---

## 8. Python 桥接层与数据存储

### 8.1 Python 桥接层（URP / 金智）

- `urp_bridge.py`：URP 登录、会话保活（`files/urp/urp_<md5>.lwp`）、成绩/考试/空闲教室抓取。
- `wzzy_bridge.py` / `kingo_des.py`：梧州金智登录与调课通知。
- `requests.py`：精简版 vendor requests，注意其 `sess.post(data=dict)` 存在表单未送出的历史缺陷，POST 表单场景改用标准库 `urllib`。

### 8.2 本地存储约定（`filesDir` 与 DataStore）

- **DataStore（`AppSettings`，`data/local/SettingsStore.kt`）**：`baseUrl`、`studyBaseUrl`、`account`、`passwordEnc`、`termWeeks`、`periodTimesJson`、`customCourses`、`hiddenCourses`、`updateManifestUrl` 等。
- **关键本地文件（均在 `filesDir` 下）**：
  - `dhu/session.enc`：东华大学 Keystore AES-GCM 加密会话（原子临时文件写入）
  - `urp/urp_<md5>.lwp`：URP 会话 Cookie
  - `quick_apps.json` / `sheet_tools.json`：首页常用应用与上滑工具栏（两套配置相互独立）
  - `score_*` / `backups/` / `kaoyan_*`：成绩缓存、整包备份、考研数据
- **安全要求**：密码、Cookie、Token 严禁明文落盘或输出到日志；脱敏样本放在已 `.gitignore` 的 `reference/` 下，绝不入库。

---

## 9. 设计系统、代码约定与开发指南

### 9.1 CDS 设计系统与动效

- 颜色、字号、间距、圆角、图标统一使用 `ui/theme/cds/`（`CdsPalette`、`CdsBrand`、`CdsType`、`CdsSpace`、`CdsRadius`、`CdsIcons`、`cdsTopHighlight()`）。
- 动效统一使用 `ui/common/EmilMotion.kt`（`EmilRoute`、`emilTap`、`rememberEmilEnter`、`Modifier.emilEnter`），并遵循 `CdsReduceMotion`。

### 9.2 代码与工程约定

1. **分层清晰**：网络请求与协议解析一律放在 `data/` 下，`ui/` 只负责状态展示与交互。
2. **覆盖层优先**：新功能页统一采用 `EmilRoute` + `BackHandler` 覆盖层，不随意新增 Activity。
3. **禁止吞掉取消异常**：`runCatching` 会吞掉 `CancellationException`，挂起函数内请使用 `try/catch` 并显式 `catch (e: CancellationException) { throw e }`。
4. **中文注释写“为什么”**：注释解释原因、约束或踩坑背景，不复述代码字面行为。
5. **拖动排序边界**：`LazyColumn`/`LazyVerticalGrid` 可拖动列表只放可拖动 item，不要混入标题、错误卡等异构 item，防止索引错位。
6. **避免盲目加依赖**：保持轻量，引入新三方库前先明确必要性与体积影响。
7. **敏感与错误反馈**：保存或请求失败时给出清晰的脱敏用户提示，不暴露内部凭据或原始堆栈。

### 9.3 新增常用应用或学校适配

- **新增 QuickApp**：在 `data/local/QuickApps.kt` 添加 ID / `ALL` / `label()`（如某学校不适用则加入对应过滤集合）-> 在 `ui/agenda/QuickApps.kt` 的 `iconOf()` 配图标 -> 在 `ui/MainScaffold.kt` 的 `quickAction` 与 `sheetItemOf` 补分支。
- **新增学校后端**：优先参考 `data/dhu/`（纯 Kotlin `OkHttp` + WebView CAS）或 `WzzyRepository` -> 在 `SCHOOL_PRESETS`、`schoolSourceLabel()`、`TimetableApp.AppContainer`、`ScheduleRepository` 与 `StudyScreen` 中接入分发，并为解析器与仓库补充 JVM 单元测试。

---

## 10. 外部端点与常见踩坑

### 10.1 主要外部端点

| 系统 | 端点 |
| --- | --- |
| 东华大学本科教务 | `https://jwgl.dhu.edu.cn/dhu`（CAS 认证经 `auth.dhu.edu.cn` 跳转） |
| 天津工业大学 URP | `https://jwxs.tiangong.edu.cn` |
| 梧州职业学院金智 | `http://222.217.195.24:805/wzzyjw` |
| 学习通 | `student.xuexitong` 系（见 `data/xuexitong/`） |
| 应用更新清单 | `https://api.github.com/repos/ztztndnb/DHUers/releases/latest` |

### 10.2 常见踩坑备忘

- **东华 CAS 登录后无法自动返回**：Tomcat 下发的 `JSESSIONID` 作用域为 `Path=/dhu`，只查根域名 `CookieManager.getCookie("https://jwgl.dhu.edu.cn")` 会读空；必须通过 `DhuCasLoginSheet.mergeCookieHeaders()` 合并读取 `/dhu/studenthome.jsp`、`/dhu/`、`/dhu` 与根路径。
- **独立 `applicationId` 下小组件无法打开应用**：Manifest 中 `.LauncherDefault` / `.MainActivity` 的完整类名按 `namespace`（`com.schedule.rachelding`）展开，不能用 `context.packageName` 拼类名。
- **WebView 内存泄漏**：销毁 `WebView` 前先从父 `ViewGroup` 移除再调用 `stopLoading()` 与 `destroy()`。
- **本地全量测试遇上游失效旧包**：`app/build.gradle.kts` 已在 `UnitTest` 的 `KotlinCompile` 任务中排除历史 `com/fengkao/timetable/**` 包，新增测试请放在 `com.schedule.rachelding.*` 下。
- **本机缺 Python 3.12**：`assembleDebug`/`assembleRelease` 阶段 Chaquopy 可能报 `.pyc` 警告或失败，可用 `:app:testDebugUnitTest` 与 `:app:compileReleaseKotlin` 做快速校验。

---

## 11. 提交流程与 Issue 规范

1. **提交前校验**：至少通过 `:app:testDebugUnitTest` 与 `:app:compileDebugKotlin`（涉及 Release 或配置改动时一并跑 `:app:compileReleaseKotlin`）。
2. **原子提交**：一次提交 / PR 只做一件事，不把无关格式化、重构与功能改动混在一起；界面改动附截图，数据层改动说明字段依据。
3. **提 Issue**：请附机型、Android 版本、App 版本（可在「我的 -> 关于」查看）、复现步骤及截图或 logcat；接口异常请先确认学校官方教务或对应官方 App 本身是否可用。

---

## 12. 关键类索引

| 类别 | 文件路径 |
| --- | --- |
| 入口与依赖容器 | `MainActivity.kt`、`TimetableApp.kt` |
| 主框架与全局状态 | `ui/MainScaffold.kt`、`ui/MainViewModel.kt` |
| 东华教务数据层 | `data/dhu/{DhuRepository,DhuSessionStore,DhuScheduleParser,DhuScoreParser,DhuExamParser}.kt` |
| 东华登录与学习页 | `ui/login/DhuCasLoginSheet.kt`、`ui/study/DhuStudySections.kt`、`ui/study/ScoreStats.kt` |
| 课表与常用应用 | `data/ScheduleRepository.kt`、`data/local/QuickApps.kt`、`ui/agenda/QuickApps.kt` |
| 设置与学校预设 | `data/local/SettingsStore.kt`、`ui/profile/ProfileScreen.kt`、`ui/welcome/WelcomeScreen.kt` |
| 快递子模块 | `com/aggapp/**` |
| 设计系统与动效 | `ui/theme/cds/*`、`ui/common/EmilMotion.kt` |
| 桌面小组件与通知 | `widget/WidgetClicks.kt`、`widget/WidgetUpdater.kt`、`notify/*` |
| 更新检测与 CI | `data/update/UpdateChecker.kt`、`.github/workflows/build.yml`、`gradle.properties` |
