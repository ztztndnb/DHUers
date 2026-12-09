# SchedR 开发文档

> 版本：v2.1.71　|　包名：`com.schedule.rachelding`　|　文档随代码演进，落地细节以源码为准。

---

## 目录
1. 项目概览
2. 技术栈
3. 目录结构
4. 总体架构与数据流
5. 构建与本地运行
6. 发布流程（GitHub / Gitee）
7. 核心业务模块
8. Python 桥接层
9. 数据存储
10. 设计系统 CDS 与动效
11. 开发约定与最佳实践
12. 新增功能指南
13. 外部端点清单
14. 常见问题与踩坑
15. 附录：关键类索引

---

## 1. 项目概览

SchedR 是一个面向大学生的 Android 全能工具箱，围绕「课表」展开，聚合成绩、考试、学习通作业、图书馆座位预约、空闲教室、快递取件、宿舍电费、洗衣饮水（U净）、好友课表、考研/六级等。

- **主要用户**：天津工业大学（URP 教务 / `jwxs.tiangong.edu.cn`）学生；同时支持梧州职业学院（金智 / KINGOSOFT）。
- **技术定位**：Compose 原生 UI + 内嵌 CPython 处理各校私有协议；单 APK、单 Activity 承载多覆盖层页面。
- **设计基调**：Apple HIG 风格的「克制、分组清晰、原生感」；自建 CDS 设计系统统一白卡/圆角/字号/动效。

---

## 2. 技术栈

| 分类 | 选型 |
|---|---|
| 语言 | Kotlin 2.4.10（`kotlin.code.style=official`） |
| UI | Jetpack Compose（BOM `2025.12.01`）、Material3、material-icons-extended |
| 架构 | 单 Activity + Compose 覆盖层；Repository + ViewModel/状态机 |
| 异步 | Kotlin Coroutines / Flow；WorkManager 2.11.2（成绩轮询、保活） |
| 内嵌脚本 | Chaquopy 17.0.0，CPython 3.12（用于 URP/金智/学习通私有协议、验证码 OCR） |
| 网络 | OkHttp 4.12（部分）、Python `requests`（vendor 版）+ 标准库 urllib |
| 序列化 | kotlinx.serialization 1.11、org.json |
| 存储 | DataStore Preferences（设置）+ 文件（JSON/lwp/缓存） |
| 扫码 | ZXing embedded 4.3、CameraX + ML Kit |
| 支付宝 | alipaysdk-android 15.8.36（电费缴费跳转） |
| 列表交互 | `sh.calvin.reorderable` 3.1（长按拖动排序） |
| 玻璃材质 | `io.github.kyant0:backdrop` / `shapes`（液态玻璃折射） |
| 构建 | AGP 8.13.2、Gradle 8.14.3、JDK 21、compileSdk/targetSdk 36、minSdk 26 |

---

## 3. 目录结构

```
app/src/main/java/
├─ com/schedule/rachelding/          # 主 App
│  ├─ MainActivity.kt / TimetableApp.kt   # 入口、AppContainer(依赖容器)
│  ├─ data/                          # 数据层（Repository / 仓库）
│  │  ├─ UrpRepository.kt            # 教务(URP) 会话/登录/成绩/考试/空闲教室
│  │  ├─ ScheduleRepository.kt       # 课表抓取与同步
│  │  ├─ WzzyRepository.kt           # 梧州金智教务
│  │  ├─ ScoreCache.kt / ScorePollWorker.kt / ScorePollLog.kt  # 成绩缓存/轮询/日志
│  │  ├─ OcrAuth.kt                  # OCR 网关设备授权
│  │  ├─ backup/ kaoyan/ model/ pickup/ ujing/ update/
│  │  ├─ local/                      # 本地存储与常量（见 §9）
│  │  └─ xuexitong/                  # 学习通：SeatRepository(座位) + homework/(作业)
│  ├─ ui/                            # 界面
│  │  ├─ MainScaffold.kt             # 主框架：底部栏/tab/覆盖层/上滑工具面板
│  │  ├─ agenda/ schedule/ study/ seat/ freeclassroom/ homework/
│  │  ├─ power/ ujing/ friends/ discover/ stats/ profile/ login/ welcome/
│  │  ├─ xuexitong/ scan/ update/ navigation/
│  │  ├─ common/                     # EmilMotion 动效、通用组件(SystemBars 等)
│  │  ├─ glass/                      # 液态玻璃组件
│  │  └─ theme/ + theme/cds/         # 设计系统 CDS（颜色/字号/间距/图标）
│  ├─ notify/                        # 通知、闹钟、提醒
│  └─ widget/                        # 桌面小组件
├─ com/aggapp/                       # 快递「码上取」子模块（独立命名空间）
│  ├─ app/{di,notify,sms,ui,update}
│  ├─ core/{model,network,storage,webview}
│  └─ platform/{api,jd,pdd,ryll,sf,taobao}   # 京东/拼多多/如云/顺丰/淘宝 平台适配
app/src/main/python/                 # Chaquopy 内嵌 Python
├─ urp_bridge.py    # URP 教务核心适配（登录/会话/成绩/考试/空闲教室）
├─ wzzy_bridge.py   # 梧州金智教务
├─ schedule_bridge.py
├─ captcha_ocr.py / ocr_probe.py   # 验证码 OCR（走 de2 网关）
├─ urp_json.py / kingo_des.py
└─ requests.py      # vendor 的精简 requests（注意其 .post 缺陷，见 §8）
docs/index.html                     # 官网（版本/下载/更新日志自动同步）
.github/workflows/build.yml         # CI：构建 APK / 可选发 Release
gradle.properties                   # 版本号、Gradle 调参
```

> 约 **281 个 Kotlin 文件**、8 个 Python 模块。

---

## 4. 总体架构与数据流

```
Compose UI (Screen)
   │  事件 / 状态
   ▼
ViewModel / 状态机 (如 UrpLoader, MainViewModel)
   │  调用
   ▼
Repository (UrpRepository / SeatRepository / HomeworkRepository ...)
   │  ①直接网络(OkHttp)  ②调用 Chaquopy：
   ▼
Python bridge (urp_bridge / wzzy_bridge ...)  ── cookie 落盘 files/urp/*.lwp
   │
   ▼
各校私有协议 / OCR 网关(de2)
```

要点：
- **单 Activity + 覆盖层**：`MainScaffold` 用 `AnimatedContent` 切 tab；功能页（电费、座位、作业、快递、好友、空闲教室）以 **覆盖层**（`if (showXxx) EmilRoute{ XxxScreen }` + `BackHandler`）叠在主页上，不走独立 Activity，返回=关闭覆盖层回上页。
- **状态复用**：验证码/登录、会话探活等抽成 `UrpLoader` 状态机（`ui/study/StudySections.kt`），成绩、考试、空闲教室共用。

---

## 5. 构建与本地运行

### 5.1 环境
- JDK **21**（AGP 需要；太新的 JDK25 可能报 SDK 兼容问题）
- Android SDK（compileSdk 36 / build-tools 36.0.0）
- `local.properties` 写 `sdk.dir=<SDK 路径>`
- Chaquopy：需 host 侧 **Python 3.12** 作为 `buildPython`（CI 用 `ubuntu-latest` 自带环境；本机可用 `CHAQUOPY_PYTHON` 指定）

### 5.2 版本号
版本号写在 **`gradle.properties`**（不是 build.gradle）：
```
appVersionCode=226
appVersionName=2.1.70
```
原因：CI 的 Gradle 缓存 key 会 hash `*.gradle*`，版本一改缓存就失效；放 properties 里并单独 hash 只影响必要缓存。

### 5.3 ABI 策略
- release 只打 `arm64-v8a`（省一份 Python 运行时 + OpenSSL，约 20MB）
- debug 含 `x86_64` 便于模拟器
- 通过 task 名判断 Release 动态设 `abiFilters`（不能与 `splits.abi` 同时配置）

### 5.4 签名
- 正式密钥库：项目根 `timetable-release.jks`，凭据 `keystore.properties`（都被 `.gitignore` 排除）
- 未提供密钥 → 生成**未签名** release（绝不用 debug 签名冒充）

### 5.5 本地构建（示例）
```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-arm64
export ANDROID_HOME=/usr/lib/android-sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:assembleRelease      # 或 :app:compileReleaseKotlin 只做编译校验
```
> 注意：本机 Chaquopy 需要 3.12；缺解释器时 assemble 会失败，可先只跑 `compileReleaseKotlin` 校验 Kotlin。

---

## 6. 发布流程（GitHub / Gitee）

### 6.1 CI：`.github/workflows/build.yml`
- 触发：`push` 到 `main`/`master`，或手动 `workflow_dispatch`。
- push 默认**只构建 APK 并上传 artifact（14 天）**，不发 Release。
- 手动 `workflow_dispatch` 且 `make_release=true` → 构建后：
  - 用 `softprops/action-gh-release` 建 **GitHub Release**（tag `v<versionName>`）
  - 用 `GITEE_TOKEN` 调 Gitee API 建 **Gitee Release** 并传附件
- 依赖 Secrets：`KEYSTORE_B64`、`KEYSTORE_PROPS`（签名）、`GITEE_TOKEN`。未配签名则退化为 debug 包。

### 6.2 本机网络限制下的推送/发版
- 该环境**直连 `github.com` 被墙**，但 `api.github.com` / `uploads.github.com` / `gitee.com` 可达。
- 推代码用 API 差异推送脚本（blob/tree/commit/ref），不走 `git push`：
  ```bash
  python3 /tmp/ghpush80.py     # 基于 working tree 与远端 blob 差异，走 api.github.com 提交到 main
  ```
- 轮询构建并下载 artifact：`python3 /tmp/ghwatch3.py <commit_sha>`。
- 直接发版：`python3 /tmp/dorelease.py`（建 GitHub+Gitee Release 并上传 APK）；替换旧 APK 用 `/tmp/updrel.py`（先删同名 asset 再传）。

### 6.3 官网自动同步
`docs/index.html` 会：
- 拉 `releases/latest`（优先 Gitee，其次 GitHub）同步**版本号、APK 大小、下载直链**；
- 读取最新 Release 的 **body**，渲染成「最新版本 vX 更新日志」列表（位于 Star 按钮下方）。
所以发版时把更新日志写进 Release body 即可自动上墙。

---

## 7. 核心业务模块

### 7.1 课表（URP / 金智）
- 走 `ScheduleRepository`，URP 课表接口回调返回 `{xkxx,dateList,allUnits,...}`，Python 侧 `schedule_bridge/urp_bridge` 解析。
- 多学校：`AppSettings.baseUrl`（课表来源）与 `studyBaseUrl`（学习/成绩来源）分离，`SchoolPreset` 决定后端（URP / 金智）。
- 手动课（`settings.customCourses`）与教务课合并用 `mergedCourses`（好友共同空闲必须用它，否则漏算）。

### 7.2 成绩 / 考试
- `UrpRepository.fetchScores()/fetchExams()`，会话失效返回 `Result.needsLogin`。
- UI 用 `UrpLoader` 状态机：`start()` 探会话→不可用弹 `CaptchaDialog`→登录成功 `doFetch` 重抓。
- **登录态**：`urp_bridge.login()` 成功即 `_save_cookies` 落盘 `files/urp/urp_<md5>.lwp`；成绩/考试/空闲教室/后台保活共享同一会话。
- **后台保活**：`ScorePollWorker` 每约 1 小时探活+抓成绩，登录成功同样落盘，等于给会话续命（Spring Security 按「最后访问+超时」续期）。
- 验证码：`CaptchaDialog`（白卡、24dp 圆角、自动聚焦、点图换张）；`UrpLoader.doFetch` 失败会**静默重试一次**。

### 7.3 作业（学习通）
- `data/xuexitong/homework/`：`HomeworkRepository`（列表/详情/作答/提交/上传）、`HomeworkSession`、`HomeworkGuard`。
- UI `ui/homework/HomeworkHost` 作为覆盖层，`BackHandler` 先关作答页再关覆盖层。

### 7.4 座位预约（学习通）
- `SeatRepository`：`DayPlan`（slots/capacity/disabledSeats）、`SeatSlot`、`usedSeatNums`、`submit`、`seatAction`。
- 时间段：座位页按 30 分钟格 `plan.slots` 选择；「这段空 N 个」按**所选整段内各段 freeSeats 的最小值**（最紧段）计算。
- 扫码签到/回座：**静默 WebView**（1×1 透明、加载完 1.5s finish）。
- 长按拖动排序：`rememberReorderableLazyListState` + `ReorderableItem` + `longPressDraggableHandle`（整卡长按拖动，无手柄）。

### 7.5 空闲教室（原生，本版重点）
**接口（URP 教务，实测 200）**
- `GET /student/teachingResources/freeClassroom/queryCodeCampusList` → 校区列表
- `GET .../queryCodeTeaBuildingList?xqh=<校区号>` → 该校区教学楼（**吃 xqh**）
- `POST .../freeClassroom/today`（form：`position=<校区号>_n`、`xqm=<校区名>`）→ 设置「当前查询校区」进会话
- `GET .../freeClassroom/today/<节次>?dayplus=<0|1|2>` → JSON `{spareroomObjList:[{acmcBuilding,acmcBuildingName,claroom:[{classroom,classNumberOfSeats,szlc}]}], curxqm}`
  - **关键**：GET **不认 xqh**，校区必须靠前置 POST 写进会话；不 POST 只回默认东区。
  - 节次：逗号拼接，支持连续多节（`1,2,3,4`）；上限 10 节。
  - dayplus：0 今天 / 1 明天 / 2 后天。

**实现要点**
- 数据层：`UrpRepository.fetchFreeClassroom(campusNo,campusName,sections,dayplus,needSwitch)` → Python `free_classroom_fetch`。
- **会话**：Python 侧直接用**登录后的内存会话**（`_SESSIONS`）的 cookie 发请求，不依赖磁盘、不先用课表接口探活（否则登录成功后仍会被判未登录→死循环）；同校区切换节次/日期时 `needSwitch=false` 省一次 POST。
- **UI**：`ui/freeclassroom/FreeClassroomScreen.kt`
  - 顶栏（右上角刷新）+ 一行筛选胶囊（校区/日期/节次，点哪个弹对应 sheet）；
  - 节次：两节一组（1-2/3-4/5-6/7-8/9-10），**抄座位预约的「点开始组→点结束组」选连续区间**；
  - 楼栋默认折叠（`AnimatedVisibility` 统一展开/收起动画），长按整块拖动排序（按校区各存顺序 `free_classroom_order_<校区>.txt`）；
  - 切筛选显示**骨架屏**；会话内按 `校区|节次|日期` 缓存，重复切换秒出；
  - 会话失效 → 先关 sheet 再弹 `CaptchaDialog`；读取失败自动重试一次，仍失败列表顶部红字+重试。
- **学校隔离**：仅天大（base 含 `tiangong`）；梧州/其他学校进页面只显示拦截说明卡，不发请求。

### 7.6 快递（码上取，`com.aggapp`）
- 独立命名空间子模块：`core/*` + `platform/{pdd,taobao,jd,sf,ryll}`；一个入口内含多平台身份码与包裹聚合。
- 以 `AggTheme` + `AggScaffold` 覆盖层接入主 App。

### 7.7 电费（宿舍）
- `PowerApi` 登录/绑定/读数；四级下钻（校区→楼栋→楼层→房间，取列表 id 不能手填）；支持照明+空调余额；缴费经支付宝 SDK 跳转。

### 7.8 U净（饮水/吹风/洗衣）
- `data/ujing/UJingApi` + `UJingViewModel`；四类共享设备业务，状态与教务完全隔离。

### 7.9 好友课表 / 共同空闲
- `ui/friends/FriendsScreen`：拉好友课表，用 `mergedCourses` 计算共同空档；好友快捷入口 `friend:<id>`。

### 7.10 考研 / 六级
- `data/kaoyan/*`：考研计划、分数、档案；六级备考页面。

### 7.11 更新机制
- `UpdateChecker` 多源：Gitee Release → GitHub Release → gitee update.json → 自定义；多源取最高版本；`MainScaffold` 的 `ON_RESUME` 触发（12h 节流在 VM）。
- 官网/应用内下载都指向 Release 资产。

### 7.12 通知 / 闹钟
- `notify/`：上课提醒、作业截止、成绩更新、快递取件、调课提醒；`ClassAlarm`、`NoteReminders`、`WidgetUpdater`（桌面小组件）。

---

## 8. Python 桥接层

### 8.1 `urp_bridge.py`（URP 核心）
职责：登录、会话保活、成绩/考试/空闲教室抓取。关键函数：
- `configure(cookie_dir)`：注入 cookie 落盘目录（必须早于一切调用；启动时 `TimetableApp` 在后台线程调用 `UrpRepository.configureStorage()`）。
- `_session()/restore_session()/heartbeat()`：建/恢复/续命会话（会话盘 `files/urp/urp_<md5>.lwp`）。
- `fetch_captcha()/login()/login_auto()`：验证码与登录（URP 密码哈希：`md5(md5(pw+SALT)) * md5(md5(pw))`，SALT=`{Urp602019}`）。
- `fetch_exams()/fetch_scores()`：抓取（先探菜单路径，再解析表格/JSON）。
- `free_classroom_fetch(base,campus_no,campus_name,sections,dayplus,need_switch)`：见 §7.5。

**重要结论/踩坑**
- 教务 cookie 里 `student.urpSoft.cn` 等对 `jwxs.tiangong.edu.cn` 生效；**WebView 的 CookieManager 存不进带点域名**，所以走 Python 会话。
- Spring Security 会话按「最后访问+超时」判过期，`heartbeat()` 定期访问即可续命。
- **`_login_ok()` 用课表接口探活，对刚登录会话可能返回失败**——不要用它作为「能否请求」的唯一判据。空闲教室因此改为「直接用登录内存会话 + 真实 GET 判定」。
- **vendor 的 `requests.py` 的 `sess.post(data=dict)` 不生效**（表单没送出）→ POST 切校区类请求改用标准库 `urllib`。

### 8.2 其它模块
- `wzzy_bridge.py`：梧州金智（KINGOSOFT）登录/成绩/课表，无验证码，密码用 `kingo_des.py`。
- `captcha_ocr.py` / `ocr_probe.py`：验证码 OCR，走 **de2 网关**（见 §13）；设备授权、token、403 自愈。
- `requests.py`：精简版 requests（注意 §8.1 的 POST 缺陷）；`urp_json.py`、`schedule_bridge.py`：解析辅助。

---

## 9. 数据存储

**DataStore（`AppSettings`，`data/local/SettingsStore.kt`）** 关键字段：
`baseUrl`（课表来源）、`studyBaseUrl`（学习来源）、`account`、`passwordEnc`（Keystore 加密）、`termWeeks`、`customCourses`、`hiddenCourses`、`urpHeartbeatServiceEnabled`、`wzzyKeepAliveEnabled`、`predictiveBack` 等。

**文件（`filesDir`）**
| 文件 | 用途 |
|---|---|
| `urp/urp_<md5>.lwp` | URP 会话 cookie（成绩/考试/空闲教室/保活共享） |
| `urp/ocr_token.json` | OCR 设备 token |
| `quick_apps.json` | 常用应用（首页宫格）配置 |
| `sheet_tools.json` | 上滑工具面板配置（与常用应用不同步） |
| `free_classroom_order_<校区>.txt` | 空闲教室楼栋拖动顺序 |
| `score_*` | 成绩缓存/轮询日志/状态基线 |
| `backups/` `kaoyan_*` `power*.json` `seat_*` | 备份、考研、电费、座位等 |

**敏感信息**：密码用 Android Keystore 加密（`Crypto`）；token/密码不落明文、不写日志。

---

## 10. 设计系统 CDS 与动效

- `ui/theme/cds/`：
  - `CdsPalette/CdsBrand/CdsBorder`：调色板与品牌色（唯一强调色 BrandGreen / CdsBrand.fill）。
  - `CdsType`：字号阶梯（body 13 / bodySm 12 / caption 11 / title 15 / titleLg 17 / display 22 / numXl 62）。
  - `CdsSpace`：4 的倍数间距（xs4/sm8/md12/lg16/xl24/xxl32）。
  - `CdsRadius`：圆角阶梯（xl/lg/pill/courseCell…），随「风格偏好」四档切换。
  - `CdsIcons`：统一图标集（`EventSeat/Apartment/ChevronRight/Refresh/…`）。
  - `cdsTopHighlight()`：白卡顶部高光。
- 动效 `ui/common/EmilMotion.kt`：
  - `EmilRoute(key){ content }`：整页覆盖层入场（0.98→1 缩放+淡入+上浮），**功能页统一用它**。
  - `emilTap{ onTap }`：按压缩放 0.985 + 轻震。
  - `rememberEmilEnter / Modifier.emilEnter`：列表错峰入场（相邻 30ms）。
  - 全部走 `CdsReduceMotion`：系统/应用关动画时归零。
- 液态玻璃：`ui/glass/*` + `backdrop` 做底栏折射、卡片高光。

---

## 11. 开发约定与最佳实践

1. **覆盖层不跳 Activity**：功能页统一 `if (showXxx) { BackHandler{ showXxx=false }; EmilRoute(key){ XxxScreen(onBack=…) } }`，侧滑/返回回上页。
2. **验证码统一复用**：新页面要读教务数据时，用 `UrpLoader`（或直接 `fetchFreeClassroom` 后 `needsLogin→beginLogin`），弹 `CaptchaDialog`；登录落盘，全局共享。
3. **拖动排序**：`LazyColumn` 里**只放可拖动的 item**；不要把摘要/错误等 item 混进同一列表（否则 onMove 索引错位→乱跳/越界闪退）。拖动前先收起可展开项，保持等高。
4. **缓存与请求控制**：交互式查询按业务键做内存缓存、同会话避免重复 POST、加防抖；不做后台轮询式狂刷。
5. **取消 ≠ 失败**：`runCatching` 会把 `CancellationException` 也吞掉；切筛选取消旧请求时不要弹「读取失败」，用 try/catch 显式 `throw CancellationException`。
6. **错误要给可见反馈**：列表顶部 ErrorCard + 重试；失败静默重试一次再报。
7. **中文注释**：本仓库注释用中文，解释「为什么」而非「做了什么」，改 bug 时保留踩坑说明。
8. **图标/配色**：优先 `CdsIcons` 与 `CdsPalette`，不自造重色/硬边框，保持 Apple HIG 克制风格。

---

## 12. 新增功能指南

### 12.1 新增一个「常用应用」入口（QuickApp）
1. `data/local/QuickApps.kt`：在 `QuickAppId` 加常量 + 加进 `ALL` + `label()`。
2. `ui/agenda/QuickApps.kt`：`iconOf()` 给它配图标（`CdsIcons.*`）。
3. `ui/MainScaffold.kt`：
   - `quickAction` 的 `when(id)` 加分支（打开覆盖层 `showXxx=true` 或切 tab）；
   - `sheetItemOf` 的 `hint` 加副标题；
   - 若为覆盖层：加 `var showXxx`、在底部加 `if(showXxx){ BackHandler{…}; EmilRoute(key){ XxxScreen(onBack={…}) } }`。
4. 新页面实现 `XxxScreen(onBack)`，内部自管状态；需要教务数据就用 `UrpLoader`。

### 12.2 新增一所学校（后端）
1. `data/local/SettingsStore.kt` 的 `SCHOOL_PRESETS` 加 `SchoolPreset(name, baseUrl, note, short, english)`。
2. 新建 `XxxRepository` + `xxx_bridge.py` 实现登录/成绩/考试/课表抓取（参照 `wzzy_bridge.py`）。
3. `TimetableApp.AppContainer` 注入该仓库；`StudyScreen` 按 `SchoolPreset.short` 分发到对应 Section。
4. 依赖学校专属的功能（如空闲教室）要用 `baseUrl` 判定是否支持，不支持就在 UI 层拦截。

---

## 13. 外部端点清单

| 系统 | 端点 |
|---|---|
| URP 教务 | `https://jwxs.tiangong.edu.cn`（登录 `/j_spring_security_check`、成绩/考试/空闲教室见 §7） |
| 梧州金智 | `http://222.217.195.24:805/wzzyjw` |
| 学习通（座位/作业） | `student.xuexitong` 系（见 `SeatRepository`/`homework`） |
| OCR 网关 de2 | `http://de2.nodaroo.fun:26020`（`/health /stats /metrics /token/issue /token/status /admin/devices /admin/approve /admin/resettoken`；strict 审批） |
| 更新清单 | Gitee `A3238267611/SchedR` / GitHub `Alansmaolt/SchedR` Releases |

---

## 14. 常见问题与踩坑

- **「不管切哪个校区都显示同一栋楼（机械学院楼）」**：POST 切校区没生效——vendor `requests.py` 的 `.post(data=dict)` 无效，改标准库 urllib 发 POST。
- **「输完验证码仍反复弹验证码」**：登录成功但没落盘 / 用了课表接口探活误判 / 从磁盘读过期 cookie。正解：用登录后的**内存会话**取数、忽略探活、成功后落盘。
- **「切筛选/输完验证码弹『读取失败』要点重试」**：把取消异常当失败 / 首次取数偶发失败。正解：忽略 CancellationException + 失败自动重试一次 + 成功清错误。
- **「楼栋拖动乱跳/闪退」**：LazyColumn 里混入了非拖动 item 导致索引错位。正解：列表只放可拖动项，摘要/错误移出。
- **WebView 存不进带点域名 cookie**：改用 Python 会话请求，不依赖 WebView CookieManager。
- **本地 assemble 失败**：多为 Chaquopy 缺 Python 3.12；先 `compileReleaseKotlin` 校验 Kotlin。
- **CI 卡在 pending**：runner 排队；`concurrency` 为排队（非取消），连续 push 会顺次构建。

---

## 15. 附录：关键类索引

| 类别 | 文件 |
|---|---|
| 入口/容器 | `MainActivity.kt`、`TimetableApp.kt`（AppContainer） |
| 主框架 | `ui/MainScaffold.kt`（tab/覆盖层/工具面板/更新提示） |
| 教务仓库 | `data/UrpRepository.kt`（会话/登录/成绩/考试/空闲教室） |
| 验证码状态机 | `ui/study/StudySections.kt`（`UrpLoader`）、`ui/study/CaptchaDialog.kt` |
| 课表 | `data/ScheduleRepository.kt` |
| 梧州 | `data/WzzyRepository.kt` |
| 座位 | `data/xuexitong/SeatRepository.kt`、`ui/seat/SeatScreen.kt` |
| 作业 | `data/xuexitong/homework/*`、`ui/homework/HomeworkHost.kt` |
| 空闲教室 | `ui/freeclassroom/FreeClassroomScreen.kt`、`app/src/main/python/urp_bridge.py::free_classroom_fetch` |
| 快递 | `com/aggapp/**` |
| 电费/U净/好友/考研 | `ui/power`、`ui/ujing`、`ui/friends`、`data/kaoyan` |
| 设计系统 | `ui/theme/cds/*`、`ui/common/EmilMotion.kt` |
| 轮询/通知 | `data/ScorePollWorker.kt`、`notify/*` |
| 更新 | `data/update/UpdateChecker.kt`、`ui/update/*` |
| 构建/发布 | `.github/workflows/build.yml`、`gradle.properties`、`docs/index.html` |

---

_本文档由开发过程沉淀整理，若与代码不一致以源码为准；新增/改动较大功能请同步更新本文件与 README。_
