# DHUers

> [!IMPORTANT]
> ## 使用声明（请先阅读）
>
> 本项目**仅供个人学习、研究与个人非商业使用**。
>
> **禁止任何形式的商业或盈利行为**，包括但不限于：
> - 出售、出租、收费分发本软件或其衍生作品；
> - 将本软件或修改版集成进任何商业产品、付费服务；
> - 利用本软件提供付费代做、代挂、代抢、代登录等服务；
> - 以本软件为载体投放广告、导流、售卖数据或账号。
>
> 二次分发须完整保留本声明、原作者信息与许可证文件。
> 如需商业授权，请先取得作者书面许可；违反者后果自负。
> 详细条款见 [`USE-POLICY.md`](./USE-POLICY.md)。

基于 [SchedR](https://github.com/Alansmaolt/SchedR)（作者 RachelDing）个人非商业修改与东华大学（DHU）适配的校园助手：支持东华大学本科教务课表（13 节作息）、全学期成绩与官方 5.0 线性绩点、考场查询，同时保留原版学习通、日程、好友课表、快递等功能。

**下载**：[GitHub Releases](https://github.com/ztztndnb/DHUers/releases) | Android 8.0+ | 独立包名 `com.dhuers.app`（可与原版 SchedR 并存安装）

## 截图

| 日程 · 正在上课 | 座位预约 | 宿舍电费 |
| --- | --- | --- |
| ![日程](docs/screenshots/01-agenda.jpg) | ![座位预约](docs/screenshots/02-seat.jpg) | ![电费](docs/screenshots/03-power.jpg) |

| U净 · 饮水 | U净 · 洗浴 | U净 · 吹风 |
| --- | --- | --- |
| ![饮水](docs/screenshots/04-water.jpg) | ![洗浴](docs/screenshots/05-shower.jpg) | ![吹风](docs/screenshots/06-dryer.jpg) |

| 洗衣房下单 | 洗衣订单 · 支付 | 全校洗衣房 |
| --- | --- | --- |
| ![洗衣房](docs/screenshots/07-washer-store.jpg) | ![洗衣订单](docs/screenshots/08-washer-order.jpg) | ![洗衣列表](docs/screenshots/09-washer-list.jpg) |

| 座位预约时段 | 节假日调休 | 学习通作业列表 |
| --- | --- | --- |
| ![座位预约时段](docs/screenshots/10-seat-booking.jpg) | ![节假日调休](docs/screenshots/11-holiday.jpg) | ![作业列表](docs/screenshots/12-homework-list.jpg) |

| 作业逾期 | 作业详情 | 作业作答 |
| --- | --- | --- |
| ![作业逾期](docs/screenshots/13-homework-overdue.jpg) | ![作业详情](docs/screenshots/14-homework-detail.jpg) | ![作业作答](docs/screenshots/15-homework-answer.jpg) |

| 空闲教室 · 按楼栋懒加载 |
| --- |
| ![空闲教室](docs/screenshots/16-free-classroom.jpg) |

更多配图文案见 [PROMO.md](PROMO.md)。

## 功能

### 课表
- 教务同步支持 **东华大学（本科教务 CAS 统一身份认证，默认 13 节作息）**，并保留天津工业大学（URP）与梧州职业学院（金智）
- 东华大学模式下自动隐藏不适用的「电费」「座位预约」「调课通知」快捷入口
- 多周视图、单双周、非本周淡化；学期起始与周数、每节课起止时间全可改
- 网格 / 日程时间轴 / 桌面小组件三种看法；小组件可显示今日剩余课程、明日课程、天气
- 课程增删改、调课、备注、课程笔记
- 每次同步自动比对新旧课表，留档「新增 / 取消 / 调整」异动
- 法定节假日与调休：表头用「休 / 班」标记，可逐条关掉
- 上课提醒走前台服务，息屏也准时

### 成绩与学习
- 东华大学成绩查询：支持全学期与分学期筛选、学分与通过数统计，以及官方 5.0 线性绩点换算（60 分起 `0.1 × 成绩 - 5`），同时支持东华本科考场查询
- URP 成绩查询：**绩点只统计必修课**，按必修学分加权均分换算（`4 − 3×(均分−100)²/1600`），总学分与通过数仍按全量
- 另有加权均分、分数分布、专业课占比
- 后台轮询新成绩，出分推送通知
- 课表洞察：今日学费消耗、作息健康指数、连堂与空档统计、考试周倒计时
- 考试安排、四六级倒计时、便签到期提醒
- 考研院校库 / 专业目录 / 招生计划 / 择校推荐（离线内置数据）
- 学习通：账号加密登录、通知中心、作业原生页作答提交；签到类通知单独归类提醒
- 梧州金智：教务会话探活 + 成绩变化通知（不会自动重登，避免触发锁号）

### 校园生活（U净）
- 洗衣：按楼栋枚举全校洗衣房、设备状态、套餐与加购、筒自洁、按 10 分钟烘干、支付宝 / 小票余额支付、进度与控制、「洗完提醒」与「盯店空位」
- 饮水：按实际用水量结算，同一台设备 10 分钟内复用会话直连下单
- 洗浴：门店与机器状态、按时长预约、账单
- 吹风：扫码选档 + 蓝牙直连启动（**暂不可用**）
- 小票余额、充值、账单

### 快递（多平台身份码 · 包裹聚合）

移植自 [码上取 MaShangQu-APP](https://github.com/njpemo/MaShangQu-APP)，已按本项目需要精简，并接入 CDS 视觉：

- **身份码一屏出示**：拼多多 / 淘宝菜鸟 / 京东 / 顺丰四家聚合，大条码 + 码值 + 服务端对齐倒计时；双击全屏、可查看全部平台码
- **包裹动态**：按平台与驿站聚合，跨平台按运单号去重、互补查码；待取件 / 运输中 / 已签收三段分层
- **取件码直达**：单件取件码大字展示，柜台一步到位
- **登录态巡检**：进入即逐平台验活，失效标红、一键重登；淘宝走短信协议直连，其余走各平台登录页
- **短信取件码**：读近 3 天收件箱，按规则挑出取件码 / 快递公司 / 站点，与平台列表按码去重合并；只在本机保存，可逐条标记已取
- **本地优先**：凭据 Keystore 加密存本机，包裹列表本地缓存，离线可查
- **直达入口 7 个**：淘宝身份码 / 淘宝待取 / 拼多多身份码 / 拼多多待取 / 菜鸟 / 京东 / 小红书，按已登录平台筛选展示
- 如意邻里（圆通）按需关闭：适配器保留，不注册、不进界面

### 其他
- 好友课表：好友码或教务账号导入，自动计算双方共同空闲时间
- 常用应用面板：取件码入口 + 自定义快捷工具，可排序
- 备份与恢复：课表 / 设置 / 收藏整包导出（zip），支持从文件导入、每天自动备份
- 外观：明暗主题、图标风格、底栏排序自定义
- 更新检测：默认走 [DHUers GitHub Releases](https://github.com/ztztndnb/DHUers/releases)，支持在高级设置中自定义清单地址

## 构建

构建在 GitHub Actions 上进行（`.github/workflows/build.yml`）：
- push 到 `main` 会先跑单元测试，再编译并上传 APK artifact（保留 2 天），**不会**自动发 Release
- 要发 Release 需手动触发 `workflow_dispatch` 并勾选 `make_release=true`
- 签名需要 `KEYSTORE_B64` 与 `KEYSTORE_PROPS` 两个 secret，未配置时产物为 debug 包
- 环境以 `build.gradle.kts` 为准：JDK 21（CI）、Java 17（compileOptions）、Chaquopy Python 3.12

本机构建与 Android SDK 版本见 [BUILD.md](BUILD.md)。

## 与原项目的差异

| 方面 | 有梧 | SchedR | DHUers（本分支） |
| --- | --- | --- | --- |
| 目标学校 | 梧州学院（金智） | 天津工业大学（URP）为主，保留金智支持 | 东华大学（DHU CAS 本科教务）为主，保留 URP / 金智 |
| 课表与作息 | 基础课表 | 10 节作息、多周视图、异动比对 | 东华 13 节默认作息、CAS 网页登录与会话加密复用 |
| 成绩与考场 | 基础 | URP 必修绩点、成绩轮询、考研 / 四六级 | 东华全学期成绩、5.0 线性绩点、东华考场查询 |
| 常用应用 | 无 | 首页宫格 + 上滑工具栏 | 东华模式下自动隐藏电费 / 座位预约 / 调课通知 |
| 包名 | `com.fengkao.timetable` | `com.schedule.rachelding` | `com.dhuers.app`（可与原版并存） |

## 免责声明

- 教务、学习通、U净、电费均使用各平台自身的接口，本项目**不在任何服务器中转或保存你的账号**。
- 账号密码用 Android Keystore 加密后仅存本机；卸载即失效。
- 本项目不提供任何绕过风控、代刷、代考、批量注册能力，也不对使用后果负责。
- 平台接口随时可能变更，功能失效属正常情况，欢迎提 issue 但**不保证适配其他学校**。
- 请遵守所在学校与各平台的使用条款。
- 验证码自动识别使用作者自建的 OCR 服务：只接收验证码图片、只做识别，不接收也不保存你的账号密码。
- 任何人使用或修改本项目产生的一切后果（包括但不限于账号风控、功能限制、封禁、财产损失），
  均由使用者自行承担，**与作者无关**。

## 第三方

「快递」模块移植自 [**njpemo/MaShangQu-APP**（码上取）](https://github.com/njpemo/MaShangQu-APP)，MIT License。

感谢原作者把五个平台的取件链路跑通并公开：身份码渲染、跨平台运单聚合、顺丰本地签名、
京东 LOP 网关、淘宝 MTOP 签名这些实现都是照着他的代码搬过来的，省了大量摸索时间。
本项目只做了裁剪（去掉如意邻里）与界面接入，功能逻辑归原作者。


依赖与许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
`assets/kaoyan/` 为考研院校 / 专业 / 招生计划的内置离线数据，仅用于择校参考，年份与口径以官方发布为准。

## 许可

本项目采用 MIT License（见 [LICENSE](LICENSE)）：上游版权归 Youwu contributors，本仓库修改部分归
RachelDing contributors。

**作者额外声明**：欢迎个人学习、下载、修改与自用；**禁止商用**（包括但不限于出售、打包收费分发、
引流变现、付费代做 / 代挂 / 代抢）。二次分发须保留本声明、原作者信息与 LICENSE 文件。

> 说明：上游部分继续遵循 MIT（MIT 本身允许商用）；上述「禁止商用」是作者对本仓库修改部分提出的
> 额外使用要求。完整条款见 [USE-POLICY.md](USE-POLICY.md)。

> **来源与许可**：本项目基于 **SchedR**（RachelDing，MIT License，Copyright (c) 2026 RachelDing contributors）与上游 [f3ngka0/youwu](https://github.com/f3ngka0/youwu)（有梧，MIT License，Copyright (c) 2026 Youwu contributors）修改而来，完整保留 [`LICENSE`](./LICENSE) 与 [`USE-POLICY.md`](./USE-POLICY.md)。本衍生分支为个人维护版本，**不代表原作者或上游项目为其背书**。
>
> **第三方模块**：「快递」功能移植自 [njpemo/MaShangQu-APP](https://github.com/njpemo/MaShangQu-APP)（MIT License），详见上方「第三方」。
>
> **非官方项目**：与东华大学、天津工业大学、超星学习通、U净均无隶属关系。
