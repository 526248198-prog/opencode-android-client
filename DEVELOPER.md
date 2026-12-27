# 开发者说明书（DEVELOPER.md）

> **【强制条款，所有 AI 必读】任何 AI 在阅读本说明书后、修改本项目代码之前，必须先读完全文；修改代码后，必须同步更新本说明书中受影响的章节（API 表、代码地图、构建步骤、版本历史至少更新其中相关项），不得只改代码不改文档。**
>
> **[MANDATORY FOR ALL AI AGENTS] Before modifying any code in this project, read this manual in full. After modifying code, you MUST synchronously update the affected sections of this manual (API table, code map, build steps, version history). Code changes without doc updates are forbidden.**

## 1. 这是做什么用的

给不懂代码的用户（机主本人在用）在 Android 手机上操作 OpenCode 的极简客户端。

- **解决的痛点**：Termux 里敲命令、看刷屏输出，在手机上极易误触。App 只做“大按钮 + 会话列表 + 聊天”，防误触优先。
- **不做的事**：不复刻 OpenCode Web UI；不自己实现 Agent / 模型调用 / 工具系统；不加项目管理、世界书、角色卡等多余功能。
- **运行环境**：OpenCode Server（2026-12 实测 `2.2.5`；此前 2026-11 实测 `2.1.4`，文档主体按 `2.0.12` 核实）跑在同一台手机的 Termux 里，App 通过 `http://127.0.0.1:4097` 直连。Server 有鉴权（`OPENCODE_SERVER_PASSWORD`，本机回环使用，App 用 HTTP Basic `opencode:<你的密码>`；V1 老服务仍在 `4096` 跑 `1.18.29` 进程，未动）。V1（`opencode1 1.18.32`）与 V2（`opencode 2.x`）双装共存，App 只连 V2。
- **密码不写进源码**（0.21.6 起，本仓库公开）：App 启动时读 `/sdcard/Download/opencode/server_password.txt` 的**第一行**当密码；文件不存在/为空/读不到就用占位符 `YOUR_SERVER_PASSWORD`（连不上会 401）。所以首次使用要自己建这个文件：

  ```bash
  mkdir -p /sdcard/Download/opencode
  echo '你的密码' > /sdcard/Download/opencode/server_password.txt
  ```

  改密码时两边一起改：文件 + `OPENCODE_SERVER_PASSWORD=… opencode serve …`（App 底部「复制指令」会带上当前读到的密码）。

### 1.1 复现所需环境（别人照着跑要什么）

| 项 | 值 | 说明 |
|---|---|---|
| Termux | **F-Droid 版**（版本号不重要） | Play 商店版已废弃、装不了新包；这里只用来跑 `opencode serve` |
| OpenCode | **本机 2.2.5（V2 API）**（2.1.4 / 2.0.12 已验证） | **最关键**。V1/V2 的接口、SSE、鉴权、消息结构完全不同，按 V1 抄必崩（本文档里 V1 记录均已标「存档/已退役」）。2.1.x 起 keep-alive 空闲约 6 秒即关，客户端必须 `Connection: close`，见 §3.1。2.2.5 新增集成/凭据管理接口，见 §4 |
| Android SDK | `build-tools 34.0.4` + `platforms android-35`（编译）/ `android-33`（链接） | `35.0.1` 的 `aapt2` 在本机报 `Exec format error`，只能用 `34.0.4` |
| JDK | 21（`javac --release 17`） | 见第 5 节 |
| 手机 | Android 8.0+（minSdk 26，targetSdk 35） | WebView 需为系统/Chrome 提供方 |

**Termux 后台保活（必读，0.22.10 真机教训）**：`opencode serve` 跑在 Termux 进程里，vivo/OriginOS 这类系统会在 Termux 切后台后降频甚至冻结它（再叠 proot 重任务时尤其明显）。表现：App 发请求 8~60 秒无响应，切到 Termux 前台马上恢复，所以看起来像「App 断线，必须重启」。服务端侧必须做：① 启动前 `termux-wake-lock`（0.22.10 起 App 的「复制指令」已带）；② 系统设置 → 电池 → 给 Termux 关电池优化/允许后台高耗电活动；③ 最近任务里给 Termux 加锁（若系统支持）。App 侧只能做「失败自动重试 + 重连 + 明确提示」，叫不醒被系统冻结的进程。
- **用户语言**：全部中文 UI。

## 2. 目录结构

```
/sdcard/opencode伪安卓版/           # 项目根（手机存储，文件管理器可见；2026-10-03 从 ~/opencode-android-client 搬来，无代码变更）
├── LICENSE                       # MIT License（2026-12-27 开源整理，版权人 526248198-prog）
├── README.md                     # 面向使用者的说明：功能 / 兼容条件 / 安装构建 / 许可（0.25.0 已同步）
├── DEVELOPER.md                  # 本说明书
├── TODO.md                       # 待修项
└── app/                          # Android 工程（纯 SDK 构建，无 Gradle）
    ├── AndroidManifest.xml       # 包名 com.opencode.client，INTERNET 权限，usesCleartextTraffic=true
    ├── build-apk.sh              # 一键构建脚本（见第 5 节）
    ├── debug.keystore            # 调试签名，勿删！删了则更新包无法覆盖安装
    ├── OpenCodeClient.apk        # 构建产物（重新构建会覆盖）
    ├── res/values/               # strings.xml / styles.xml（主题 AppTheme）
    ├── res/drawable/             # 0.24.0：20 个矢量图标 ic_*.xml；0.25.0 加 ic_provider.xml（共 21 个）
    ├── assets/                   # 0.25.0：随 APK 打包的 Termux 侧脚本
    │   └── opencode-provider-helper.py  # 自定义供应商配置助手（只改非密钥字段）
    └── src/java/com/opencode/client/
        ├── MainActivity.java     # 首页（会话列表 + 左侧抽屉，0.24.0 改版；0.25.0 抽屉加「模型供应商」）
        ├── ChatActivity.java     # 聊天页（0.24.0 改版；0.25.0 模型选择框按供应商分组折叠）
        ├── SettingsActivity.java # 0.24.0：设置页（主题三态 / 连接诊断 / 浏览器 / 更新 / 崩溃日志 / 版本）
        ├── ProvidersActivity.java # 0.25.0：模型供应商管理页（自定义 + 内置供应商 / 凭据管理）
        ├── ProvidersApi.java     # 0.25.0：集成 / 凭据 / 模型 / /models 拉取的 HTTP 封装
        ├── TermuxHelper.java     # 0.25.0：Termux RUN_COMMAND 调用与结果轮询（不传 API Key）
        ├── WatchService.java     # 0.22.6：前台 Service 兜底（跑完叫你，App 被杀后仍提醒）
        ├── CrashLogger.java      # 进程级崩溃日志（0.21.0：闪退写 Download/opencode/crash-*.txt）
        ├── AppLog.java           # 运行日志（0.22.10：断线/重连/请求失败写 Download/opencode/app.log）
        ├── Palette.java          # 设计系统调色板（0.24.0：OpenCode tokens + 三态模式，旧语义名兼容映射）
        ├── Ui.java               # 0.24.0：纯 UI 小工具（圆角/水波/hairline/图标按钮/药丸按钮/ghost）
        ├── Edge.java             # 系统栏/键盘内边距（0.22.3：edge-to-edge 适配）
        ├── BrowserActivity.java  # 浏览器页（0.17.0；0.18.0 起带读桥）
        └── BridgeServer.java     # 读桥（0.18.0：127.0.0.1:4098，随浏览器页生死）
```

## 3. 关键代码信息

### 3.1 MainActivity.java（会话列表页）

- `BASE_URL = http://127.0.0.1:4097`，`SERVE_CMD = termux-wake-lock; OPENCODE_SERVER_PASSWORD=<密码> opencode serve --hostname 127.0.0.1 --port 4097 --print-logs`（0.22.10 起前面带 `termux-wake-lock`，尽量阻止系统把 Termux 降频/冻结）。密码来自 `loadServerPassword()`：读 `/sdcard/Download/opencode/server_password.txt` 首行，读不到回落占位符 `YOUR_SERVER_PASSWORD`（0.21.6 起，公开仓库不带真实密码）。所有请求带 `MainActivity.auth()`（HTTP Basic `opencode:<密码>`，`android.util.Base64`，零第三方）。
- **短请求禁用 keep-alive（0.22.9）**：`auth()` 里统一给每条短请求加 `Connection: close`。根因（OpenCode 2.1.4 实测）：服务端空闲约 **6 秒**就静默关闭 keep-alive 连接（原始 socket 探针 FIN @6.03s），但 Android `HttpURLConnection` 连接池仍会把死连接交给下一个请求，一直卡到 8 秒读超时才失败，而 `SocketTimeoutException` 在请求已发出后不会被自动重试——于是「隔一会儿再操作就连不上，重启 App 清空连接池才恢复」。回环重建连接几乎无成本，直接让服务端回完就关。唯一例外是聊天页 SSE：`ChatActivity.startSse()` 在 `auth()` 之后显式改回 `Connection: keep-alive`，否则长连接会被关。排查脚本：Termux 里 `curl -v` 或 raw socket 发两次 `GET /api/info`，中间 `sleep 8`，第二次若读到 EOF 即为此问题。

- 启动即 `GET /api/session` 拉列表（`{data:[Session.Info]}` 解包，默认 50 条），行显示同前；`model` 字段 V2 为 `{providerID,modelID}`（无 `id` 时拼 `provider/model`）。
- `＋ 新建会话`：`POST /api/session` 空 body `{}`（回 `{data}`，只验状态码）。
- 条目**长按**：`PATCH /api/session/:id {"title"}` / `DELETE /api/session/:id`，V2 成功码为 `200/204`（V1 只有 200）。
- 底部常驻启动指令小字 + `复制指令`按钮（一键复制 `SERVE_CMD`，提示去 Termux 粘贴回车）+ `安装更新`按钮。
- 跑完叫你（0.15.0）：`SharedPreferences(opencode_done)` 记 `await_<sid>=标题`（在等结果）与 `done_<sid>`（刚完成待看）；聊天页 `send()`/`execution.started` 记、页内完成（`onServerIdle`/失败分支 `uiVisible` 时）清、离页完成直接系统通知（`NotificationManager`，渠道 `done`，点之回到该会话，`DEFAULT_ALL` 声音+震动）；进页按 `GET /api/session/active` 对账一次（在跑则保留、不在则清）；列表页 `onResume/onPause` 起停 15 秒轮询，在等但已不在 active 表即通知+绿勾，行前缀 `✅`（刚完成）/`⏳`（在等），点进会话清绿勾。Android 13+ 加 `POST_NOTIFICATIONS` 权限声明+运行时申请，无权限时通知被静默丢弃、绿勾不受影响。切走/锁屏管用；按返回键销毁聊天页后靠列表轮询兜底。
- `安装更新`：起因是 Termux 在后台时系统拦截 `termux-open` 弹窗。App 自己在前台调安装器则允许。实现用框架 `PackageInstaller` 会话安装（零第三方依赖）：读固定路径 `…/opencode伪安卓版/app/OpenCodeClient.apk` → 依次引导开通“所有文件访问权限”（`MANAGE_EXTERNAL_STORAGE`，读手机存储必需）与“安装未知应用”（`REQUEST_INSTALL_PACKAGES`）→ `commit` 后系统先回 `STATUS_PENDING_USER_ACTION`（必须用 `Intent.EXTRA_INTENT` 主动 `startActivity` 拉起确认框，0.11.5 之前缺这步，所以按钮一次都没成功过、永远“安装返回：null”且无弹窗；已排除签名问题：已装包与文件包 SHA-256 都是 `dc962e…`）→ 用户确认后系统再回 `SUCCESS`；安装结果经 `PendingIntent.getActivity` 回到 `MainActivity`（`singleTop` + `onNewIntent` + `handleInstallResult`，失败 toast 带状态码）。
- D8 坑：`build-tools/34.0.4` 的 D8（8.2.2-dev）遇到**匿名内部类**（`MainActivity$1`）和**非静态内部类**（如 `ChatActivity$ModelSelectListener`，带 `this$0` 合成字段）都会直接内部崩溃 `NullPointerException: Cannot invoke "String.length()"`。本项目一律用 lambda / **static 具名**写法：禁匿名内部类，内部类必须 `static`（`BrowserActivity$StayClient`、`BridgeServer$Listener` 即此例）。
- 崩溃日志（0.21.0，`CrashLogger.java`）：Termux 侧看不到本 App 的 logcat（无 root/adb），闪退无从定位。`CrashLogger.install(ctx)` 幂等装 `Thread.setDefaultUncaughtExceptionHandler`（三个 Activity 的 `onCreate` 都调，且在任何 UI 之前），崩溃时把 时间/线程/机型/Android 版本/应用版本 + 完整堆栈写到 `/sdcard/Download/opencode/crash-<ms>.txt`（Termux 可读，失败退回 App 私有目录），再交回系统原处理器。列表页底部第二行 `🐞 查看崩溃日志` 按钮**仅在检测到 crash 文件时出现**（`onResume` 刷新），点开弹窗看内容（可选中/`复制全文`）。
- 全部网络请求走后台线程 + `runOnUiThread` 回主线程；零第三方依赖，只用 `HttpURLConnection` + `org.json`。
- UI 改版（0.23.0，只动布局/视图，接口与逻辑零改动）：
  - 会话卡片：不再拼 `"\n"` 字符串走 `simple_list_item_1`；改 `SessionRow`（id/title/meta/searchText/state）+ `SessionAdapter`（static）+ `RowView`（static，`Palette.card()` 圆角底 + `cardBorder()` 1dp 描边，左侧 3dp 竖条：绿=刚完成、蓝=在等、灰=普通）。标题 16sp 主色单行省略，第二行 12sp 灰字（状态 · 时间 · tokens/费用），第三行 11sp 弱化模型名；状态 emoji 从标题前缀挪到第二行开头。
  - 搜索：列表上方 `EditText` + `SearchWatcher`（static）→ `onSearchChanged()` → `applyFilter()` 本地过滤（标题+次级行包含匹配，不区分大小写，不额外发请求）；`allRows` 全量、`shownRows` 过滤后（适配器持 `shownRows`）。状态行显示「共 N 个」或「筛选出 X / N 个」。
  - 顶部：标题右侧 `⟳`（刷新，44dp）+ 主题按钮；`＋ 新建会话` 改为整行 52dp 主色按钮（`Palette.accent()` + `onAccent`）。
  - 底部收拢：常驻一行 `🌐 浏览器` + `⚙ 连接/诊断` + 版本号小字。**0.23.1 改用标准 `AlertDialog`**（`showDiagDialog()`）：`SERVE_CMD` 可选中文本 + `复制启动指令` / `安装更新` / `停桥`（桥活着才显示）/ `🐞 查看崩溃日志`（有日志才显示）+ 固定 `关闭` 按钮，点外部/返回也能收（0.23.0 的内联折叠面板「怎么收回去」不明显，废弃）。`refreshDiagLabel(failed)` 更新按钮文案：有崩溃日志加 `🐞`、桥在跑加 `· 桥运行中`、连接失败转 `Palette.error()` 红字；加载失败时状态行提示「点「连接/诊断」复制指令去 Termux 跑」，不再自动展开。
  - ListView：透明分隔 + 8dp 间距，选中态透明；按下反馈改由 `RowView` 背景 `RippleDrawable(Palette.highlight(), 卡片底, null)` 提供（0.23.0 的 `drawSelectorOnTop` 灰色选中块会残留在一项上）。
  - 列表项点击：`r.state == STATE_DONE` 时置回 `NONE`（等结果态不动）。
  - 次级行顺序（0.23.1 修正）：第二行固定为「状态 · 时间 · tokens · 费用」（最多 2 行，`textSecondary` 色，**不再被长模型名挤掉**），模型名单独放第三行（11sp `textMuted`，空则隐藏）；左侧竖条高度 46dp。

- **UI 重设计 Phase 3a（0.24.0）：首页 + 左侧抽屉（只改外观/导航，网络与列表逻辑零改动）**：
  - 根布局 `FrameLayout`（内容层 + 抽屉覆盖层），`Edge.apply(root)` 照旧。顶栏 52dp：`ic_menu` 44dp 打开抽屉、标题「会话」18sp medium、右侧 `ic_search` 切换搜索条、`ic_plus` 新建会话；底部 1px hairline。原顶部刷新/主题/底部浏览器/诊断/启动指令按钮全部收进抽屉。
  - 搜索条 `searchWrap` 默认收起（点顶栏放大镜/抽屉「搜索会话」展开）：22dp 圆角 `canvasWeak` 描边胶囊，内含 `ic_search` + `searchBox` + `searchClearBtn`（有输入才显示）；`SearchWatcher` 同时驱动 `updateSearchClear()` 与 `onSearchChanged()`；收起时清空关键词恢复完整列表。
  - 状态行 `statusView` 12sp `textTertiary`（共 N 个/筛选 X/N/加载失败/重试中）；列表区 `listFrame` 内 `ListView`（无分隔、透明 selector 改 `Ui.rippleBorderless`）叠加 `emptyView`（`hasLoadedOnce` 控制：未加载完不闪空态；`allRows` 空 → 「还没有会话 / 点右上角 ＋ 新建一个会话」，`shownRows` 空 → 「没有匹配的会话 / 换个关键词试试」）。
  - `RowView` 重写为扁平会话行：`minHeight 64dp`、状态圆点 8dp（无态 INVISIBLE，`STATE_DONE` 绿 / 等待蓝）、标题 15sp medium `text()` 单行省略、第二行 meta 12sp `textWeak()` 单行、第三行模型 11sp `textTertiary()`（空则隐藏）、行尾 `ic_more` 44dp 按钮直接 `showSessionMenu(pos)`；底部 hairline 左缩进 34dp。`SessionAdapter` 调 `rv.bind(act, position, row)`；点击/长按逻辑不变（点进清绿勾）。**0.24.1 坑**：行尾 `moreBtn` 是 `ImageButton`，默认 `focusable=true`，`AbsListView.onTouchUp()` 的 `!child.hasExplicitFocusable()` 判定为 false → 整行 `onItemClick` 被吞（主界面点不进会话）；修法 `moreBtn.setFocusable(false)`。以后 ListView 行内加任何 Button/ImageButton 都要同样处理（`descendantFocusability=blocksDescendants` 对此判定无效）。
  - 左侧抽屉 `drawerOverlay`：全屏 `Palette.scrim()` 遮罩（点遮罩/返回键关闭）+ 宽 `min(320dp, 84% 屏宽)` 的右侧 18dp 圆角 `canvasWeak` 面板（elevation 12dp），`openDrawer/closeDrawer` 180/160ms 平移 + 遮罩淡入淡出，180ms 后隐藏 overlay；`onBackPressed` 优先关抽屉。面板内容：头部「OpenCode」+ `refreshBtn`（`ic_refresh` 44dp，刷新列表）+ `connStatus`（已连接绿 127.0.0.1:4097 / 未连接红提示看连接/诊断）；菜单行 `drawerRow`（22dp 着色图标 + 15sp 标签 + 圆角水波）：新建会话、搜索会话、—、设置（启动 `SettingsActivity`）、浏览器、连接/诊断（`diagToggle` 文案随状态追加「· 有崩溃日志 / · 桥运行中」，失败转红字）、—、主题（右侧 `themeValue` 当前档，点击 `Palette.cycle(this)` + recreate）；底部小字 `v版本 · 127.0.0.1:4097`。
  - 诊断/更新/崩溃日志/版本方法静态化供设置页复用：`showDiagDialog(Activity)`、`installUpdate(Activity)`、`showCrashLog(Activity)`、`copyToClipboard(Activity, String)`、`appVersionName(Context)`，`SERVE_CMD` 放宽为包级 static；实例 `showDiagDialog()` 仅转发。`MainActivity` 记 `themeGen`，`onResume` 发现 `Palette.gen()` 变了（在设置页切了主题）就 `recreate()`。
  - `setBusy` 仍通过 `refreshBtn`/`newBtn`（现均为 `ImageButton`）做 alpha 反馈。
  - **0.24.4 简化连接入口（替代「连接/诊断」弹窗）**：
    - 首页断线卡片：`loadSessions` 失败 → `showConnectPanel(err)`（`listFrame` 内 `connectPanel`：圆角 16dp `canvasWeak` 描边卡片，标题「连不上 OpenCode 服务器」+ `connectErr` 12sp `textWeak` 错误一行 + 46dp `Ui.pillButton("复制启动指令")` → `copyStartCommand(this)` + 12sp 提示「复制后去 Termux 粘贴回车。App 每 3 秒自动重试，连上后直接显示会话列表。」）；同时 `listView` 置 INVISIBLE、`emptyView` 隐藏、`statusView` 显示「未连接 · 每 3 秒自动重试，连上后自动进入」。加载成功 → `hideConnectPanel()` 收起卡片恢复列表。`connFailed` 记录未连接态，`updateEmptyState` 在断线时不出空态。
    - 自动重试不再限 4 次：首页可见期间失败就每 3 秒重发 `loadSessions()`，直到成功（onPause 清回调，onResume 重拉）。
    - 删除 `showDiagDialog()` / `refreshDiagLabel()` / `diagToggle`；新增静态 `copyStartCommand(Activity)`（复制 `SERVE_CMD`）。抽屉菜单改为：新建会话、搜索会话｜设置、浏览器、**安装更新**（点击直接 `installUpdate(this)`）｜主题｜条件区 `drawerCondBox`（`refreshDrawerStatus(failed)` 控制显隐）：桥在跑 →「停桥（读桥运行中）」、有崩溃日志 →「查看崩溃日志」；`connStatus` 未连接文案改「未连接 · 看首页「复制启动指令」」。`openDrawer` 先刷新条件行。
    - 设置页「连接/诊断」行改为「复制启动指令」（副文案「服务器没跑时复制到 Termux 粘贴回车」，调 `copyStartCommand`）。

### 3.2 ChatActivity.java（聊天页）

- 进入即 `GET /api/session/:id/message` 渲染历史（`{data:[Message],cursor}`，V2 消息形态；**V2 服务端返回倒序（新在前），`loadHistory()` 先反转再按 `time.created` 稳定升序（同毫秒保持服务端正序）后渲染**，0.13.2 修、0.13.12 补同毫秒并列错位；**服务端默认只回最新 50 条，`loadHistory()` 存 `cursor.next`（0.21.11 起仅在真取满一页时才认，见下「翻页按钮误显示」），顶部“⬆ 加载更早记录”按钮按游标向前翻、先收后插 prepend 到顶部（按钮之后）并按高度差回滚保持位置**，0.13.10 修“早先对话看不见”，0.13.12 修“翻页后顺序错乱+最新记录丢失”（根因有二：① `added++` 把 `idle(succeeded)`/`agent-switched` 等不渲染的消息也计数，多搬尾部视图把底部最新消息偷到顶部；② `remove(start)+insert(base+i)` 搬运循环在 `added>1` 时本就错位，尾部新气泡经一次搬运后已不在 `start`；现按 `childCount` 差值收齐实际新增视图、一次性插到顶部）；旧版形态：`user` 为扁平 `{text,files[]}`（`renderV2Message` 转成旧 `info/parts` 复用气泡；`files[]` 回显形态为 `Prompt.FileAttachment{data,mime,source{uri},name}`，转占位行，发送侧才用 `PromptInput{uri,name}` 无 mime）；`assistant` 为 `{agent,model,content[{type:text|reasoning|tool|file}],finish,cost,tokens}`（`text` 正文 / `reasoning` 灰字 💭 / `tool` 状态行，`content` 项缺 `id` 时补 `mid#i`）；`idle` 为完成标记（`outcome==succeeded` 跳过，否则红字 `❌ 运行未成功`）；`system/skill/shell/compaction` 不渲染；`synthetic` 文本附件转储不直接铺全文：`Called the Read tool` 噪音隐藏，`>300` 字折叠为一行占位（长按复制看全文，沿用 0.11.2 逻辑）。旧版 `info.error` 红字逻辑保留（V2 未见 `error` 字段，无害）。
- 标题行费用：`GET /api/session/:id` 取 `data.cost`/`data.tokens(input+output)`，余同前。V2 `Session.Info` 仍带 `cost/tokens`（实测确认）。
- 标题行待办：**已隐藏**。V2 无 todo 端点（`GET /api/session/:id/todo` 实测 404，openapi 117 接口里无 todo），`refreshTodos()` 现直接清空后缀；待办标题、SSE `todo.updated` 一并删除。
- 本轮改动查看（0.14.0）：Agent/模型行下方常驻“📝 改动”按钮；0.15.2 起主力改为从聊天记录认 newest user turn 之后的 `edit/write/apply_patch`（completed/error）工具（`session.diff` 在本机 2.0.12 上所有会话回空、无快照，靠它永远显示无改动；`diff` 只当 patch 明细增强，有 patch 才进详情）；进页与 `onServerIdle` 各查一次刷新按钮数字，点看文件列表（无 patch 时只列文件并明示），有 patch 才看前 8000 字、长按复制全文。
- 参数栏收敛 + 改动条弱化（0.23.0，只动视图，下拉/发送逻辑零改动）：
  - 模型行 + Agent/思考行包进 `paramBox`（默认 GONE）；上方一行 `paramHeader` 可点摘要条：`paramChip`（13sp，单行省略，文本「模型 · Agent · 思考:档位」，模型名去掉 🆓/💳 前缀）+ `paramArrow` `▾/▴`；`setParamExpanded()` 切换。三个 Spinner 仍是原有实例、原监听器，只是容器默认折叠（GONE 下 `setSelection` 照常生效，展开时布局后回调被 `lastVariantModelKey` 护栏挡住）。`updateParamChip()` 在 `applySessionMeta` 末尾、`rebuildVariants` 末尾调用；Agent 选中变化由新增 static `AgentSelectListener` 触发刷新。
  - 本轮改动 `diffBtn` 由 `Button` 改为轻量 `TextView`（12sp）：无改动 `📝 本轮无改动` + `Palette.textMuted()`，有改动 `📝 本轮改动：N 个文件 +A/-D · 点看` + `Palette.textSecondary()`；点击仍走 `fetchSessionDiff(true)`。
- 发送：`POST /api/session/:id/prompt {"text","files?[{uri,name}]"}`（V2 `text` 必填，纯附件发占位文案 `（附件说明见文件）`；附件形态为 `FileAttachment{uri,name}`，**无 mime 字段**，服务端自行识别 `text/plain` 并内联 base64——V1 的 `text/markdown` 拒收坑在 V2 不存在；`file://` 外部目录审批也不再触发，实测直发即读）。V2 prompt 无 per-message `model/agent` 字段：发送前按下拉真实选中值先调 `POST /api/session/:id/model {"model":{"providerID","id","variant?"}}`（0.20.0：`Model.Ref` 要 `id` 不是 `modelID`，错键 400；`id` 取 `/api/model` 的 `id` 字段，免费模型里与 `modelID` 同值；`variant`=思考档位，未选则不带该键，见下「思考深度」） / `POST .../agent {"agent": id}`（注意 agent 发 **id** 如 `build`，V1 发的是 name），再发 prompt；下拉为「未设置」（会话没存 model/agent）时跳过对应切换、用服务端默认。新建会话 App 自动切第一个 opencode 免费模型（0.20.0 起动态选，旧写死 `opencode/fledge-alpha-free`，因该模型已从 server 免费列表消失会静默失败；服务端默认是 openrouter 免费，不切则与“只用 opencode 免费”不一致）。回包 `200 {data:{inbox}}`（V1 为 204）。用户气泡先行展示，AI 回复全靠 SSE。
- `停止`：`POST /api/session/:id/interrupt`（回 `{interrupted:bool}`，闲时调返回 false，无害）。
- 标题行费用/待办写法（V1 存档，端点已变，见上）：旧 `GET /session/:id` 直取、`GET /session/:id/todo`、`updateTitle()` 单写者规则不变。
- 工具状态行格式：`[⏳|🔧|✅|❌] 工具名 [pending|running|completed|error] 标题`，error 截 200 字附原文。
- 工具输出可见（0.22.5）：工具行原来只有一行状态，AI 跑了什么、结果是什么根本看不到（`state.content` 实测单条最大 12KB，shell/read 尤其大）。现 `addPartView()` 的 **tool 分支**里，`state.status=="completed"` 且 `state.content` 非空时，在工具行下渲染 `addToolOutput()`：**只针对历史渲染路径**（工具输出常来自 `loadHistory()` 重拉，流式/事件路径零改动——running 期间 `state.content` 为 null 本来也不会渲染）。`state.content` 实测为 `{type:"text",text:"…"}` 数组，逐项取 `.text` 拼接（兼容非对象项与字符串形态），等宽 13sp + `Palette.codeBg()`，**默认折叠 3 行**（`maxLines=3` + END 省略），下方 11sp 灰字「▸ 工具输出（点展开）/ ▾ 工具输出（点收起）」切换；长按输出区复制全文（`makeCopyable` 拿的是 TextView 全文，`maxLines` 只影响显示）。空数组/空拼接不渲染，免空占位。验收：跑 `ls` 与一条长输出 `grep`，折叠 3 行、展开不炸滚动、长按复制全文。
- **UI 重设计 Phase 2（0.24.0，只动视图外观，SSE/发送/审批/提问/草稿/翻页逻辑零改动）**：
  - 顶栏 52dp：`ImageButton` 返回（44dp 触控/22dp 图标）+ 16sp medium 单行会话标题 + 底部 1px hairline；`statusView` 仅保留字段兼容旧写法、不挂进视图树（顶栏不再显示状态）。
  - 上下文栏：`paramChip`（13sp textWeak）+ `paramArrow` 组成 40dp 高摘要条，点开收起 `paramBox`（圆角描边 canvasWeak 面板，内含原有三个 Spinner 实例与原 static 监听器）；`diffBtn` 12sp textTertiary/Weak 轻量文字；模型搜索按钮改 44dp `ic_search` 图标。
  - 消息区：滚动条隐藏、`jumpBtn` 改 40dp 圆形悬浮图标按钮（`ic_arrow_down`），`earlierBtn` 改 ghost 文字「加载更早记录」。
  - 消息渲染：用户消息右对齐圆角 18dp `userBubble` 气泡（左缩进 52dp、左右 14/上下 10 padding、`tag="role:user"`）；助手消息全宽无气泡（`tag="role:assistant"`、段间 20dp）；去掉「我/AI」角色行；正文 15sp `bodyText` 行距 3dp；空回复占位/失败提示 13sp 无气泡；工具行/附件占位 12–13sp 圆角 8dp `codeBand`；工具输出标题移到输出上方、折叠 2 行、12sp mono。
  - 流式渲染：`ensureBubble`/`appendDelta`/`setPartText` 同步无气泡助手样式（15sp bodyText），保留 100ms 节流与 `partViews/partBuf` 映射。
  - Markdown：`renderTextSegments` 第二段起按 `role:user` 决定 WRAP/MATCH；代码块 `addCodeBlock(bubble, code, lang)` 圆角 10dp `codeBand` 描边容器，顶部语言标签 + 40dp `ic_copy` 复制按钮，下方 13sp mono、行距 2dp、横滑隐藏滚动条、长按复制；表格 13sp、单元格 padding 10/6、表头 `surfaceStrong`+medium、表体 canvas、hairline 描边；`addCopyAllButton`/`addCodeCopyIfAny` 改 36dp 高小号幽灵「复制」/「复制代码」文字动作（`ic_copy` 14dp compound drawable）；`applyRichText` 纯文本分支新增轻量行内 Markdown（`formatPlainMarkdown`：`**粗体**`、`` `code` ``、`# ` 标题 1.2x 粗体、`> ` 引用 weak 斜体，去标记符后交给 `setLinkifiedText`）。
  - 思考块：header 12sp medium `textTertiary` 文案「思考中… ▸/▾」「思考过程 ▸/▾」（去 💭 emoji），内容 13sp `textWeak` + 圆角 8dp `codeBand` + 10/8 padding；保留 6 行折叠与 `ReasonBlock` 登记。
  - 提问卡片：停靠输入区上方，圆角 16dp canvasWeak 描边；`qc` 子卡圆角 12dp canvas 描边；标题 12sp textTertiary medium、问题 14sp text；选项按钮 14sp medium 左对齐、最小高 44dp、圆角 12dp 水波（选中 accent+onAccent，未选描边）；自定义输入 14sp 圆角描边；`qToggle` 改 ghost 40dp。
  - 权限审批卡片：停靠输入区上方，圆角 16dp canvasWeak 描边，三个按钮 44dp 高 `Ui.pillButton`（主色/描边/危险）。
  - 状态行：`statusRow` 位于消息区与输入区之间，`statusText` 13sp textWeak 无底色、`retryBtn` 右侧「↻ 重试」ghost 44dp；文案去 emoji；权限/提问可见时状态横幅隐藏（由卡片自身承载）。
  - 输入区：悬浮圆角 26dp canvasWeak 描边容器（elevation 1dp），`plusBtn` 40dp `ic_plus`/选中变 `ic_close`，`EditText` 15sp 无底、1–6 行、行距 2dp，`sendBtn` 40dp 圆形 accent 底 `ic_send` 始终可用（V2 busy 支持 steer），`stopBtn` 40dp 圆形描边 `ic_stop` 独立显示在右侧（GONE 默认）。
- 发送（V1 存档，见上 V2 版）：旧 `POST /session/:id/prompt_async`。
- 停止反馈（0.13.3）：`abort()` 立即隐藏停止按钮、横幅/标题行显示「⏹️ 已发送停止，等待服务器确认中断…」，`execution.failed` 分支若系手动停止则只 Toast「已停止」；历史里的 `idle{outcome:interrupted}` 渲染为「⏹️ 已停止」（V2 实测 outcome 值为 `interrupted`）。
- 运行中进展显示（0.13.4，**0.21.9 已改事件驱动，见下条**）：最初 V2 无 part 级 tool SSE 事件，忙时每 3 秒轮询 `GET /api/session/:id/message`，把最新 assistant 消息里 `state.status` 为 `pending/running/streaming` 的 tool part 同步进 `runningTools`（复用 `friendlyToolText` 白名单），因此标题行/横幅实时显示当前工具；预建气泡占位文案为"… AI 正在处理，进行中的工具见上方状态栏 …"，首个 text delta 移除。→ 0.13.5 轮询改取数组头最新 assistant（V2 消息倒序），工具名 `shell` 已映射"⚙️ 正在执行命令"。
- 发送后忙时仍可继续发送（0.13.7）：`send()` 不再因 `busy` 直接 return，`setBusy` 不再禁用发送按钮；busy 时发送 Toast「已排队，当前回复结束后处理」，服务端按 `delivery:"steer"` 排队下一条。
- 思考阶段可视化（0.13.8）：`session.reasoning.started/delta/ended` → `thinkingShown`，状态栏「💭 正在思考…」；text delta →「✍️ 正在写回复…」；tool running 优先；`onServerIdle`/发送/历史重拉都重置。
- 富文本渲染（0.21.0）：正文以前一律纯 `TextView` 比例字体，AI 用字符画的框（`┌─┬─┐`）与 markdown 表格（`| a | b |`）列全对不齐。现 `applyRichText(tv,text)` 按行扫描，把 ``` 代码块（含流式中未闭合的）、含制表/框线字符（U+2500–U+257F）的连续行、markdown 表格行、ASCII 框（`+---+`）套上 `TypefaceSpan("monospace")` + `BackgroundColorSpan(#F2F2F2)`；单 `TextView` + `Spannable` 方案，流式每增量重建一次（`appendDelta`/历史 `addPartView` 都走它），长按仍复制纯文本。正文含代码块时气泡里加 `📋 复制代码`（`extractCodeBlocks` 拼全部代码块，历史渲染时加，流式中不加）。
- markdown 表格渲染（0.21.1）：0.21.0 的纯等宽对**含中文**的表格对不齐——中文双宽、拉丁单宽，字体比例非整数倍，空格补不齐（真机实测表头就歪）。现 `hasMarkdownTable()` 预判后走 `renderTextSegments()`：`splitSegments()` 把正文按「连续 `|` 行且含分隔行（`|---|`）」切成 普通段/表格段；表格段交 `addMarkdownTable()` 渲成真 `TableLayout`（首行=表头，`#EEEEEE` 底 + 加粗；单元格 `GradientDrawable` 描 1dp 边框；列宽由 TableLayout 跨行取最宽；外套 `HorizontalScrollView` 可横滑；单元格长按复制），普通段仍走 `applyRichText()`。同时把 `📋 复制代码` 按钮从**气泡顶部挪到正文之后**（0.21.0 bug：按钮先于正文 addView，显示在文字上方）。
- 渲染收尾（0.21.2）：① **表格改为压缩到一屏宽**——去掉 `HorizontalScrollView`，`TableLayout` 直接 MATCH_PARENT、单元格文字换行（真机反馈：横滑方案右列被藏在屏幕外，用户看不到）；② **代码块去掉 ` ``` ` 引号与语言行**——`Seg` 增 `CODE` 类型，`splitSegments()` 识别围栏并剥引号，`addCodeBlock()` 渲成等宽 + `#F2F2F2` 底、超宽包 `HorizontalScrollView` 横滑保留缩进、长按复制；正文段/表格段/代码段统一由 `renderTextSegments()` 分发（不再需要 `hasMarkdownTable()` 预判）；③ **历史思考折叠**——`reasoning` part 以前整段铺开（`"💭 "+rt`），现走 `addCollapsedReasoning()` 默认折叠 6 行、点标题展开（与 0.21.0 的流式思考块一致）。
- 表格收缩修正（0.21.3）：0.21.2 去掉 `HorizontalScrollView` 却没开列收缩——`TableLayout` **默认列不可收缩**（`mShrinkAllColumns=false`），宽度超屏时只会被父容器裁掉，既看不全又不能拖（比 0.21.1 更糟，真机复现）。修法：`table.setShrinkAllColumns(true)`（+ `setStretchAllColumns(false)`，单元格 padding 收到 `6/4`），列才会真正压到一屏宽、单元格文字换行。教训：`TableLayout` 想「压缩到一屏」必须显式开 shrink，光设 MATCH_PARENT 不够。
- 表格横滑（0.21.4）：0.21.3 的「压缩到一屏宽」对多列表格把每列压得又窄又高、文字疯狂换行；AI 又常输出超屏宽的表，用户既看不清也不能拖（真机反馈，用户明确要求「可滑动模式」）。现恢复横滑——`TableLayout` 不再收缩（`setShrinkAllColumns(false)` + `setStretchAllColumns(false)`），列保持内容自然宽度，外套 `HorizontalScrollView`（开滚动条）左右拖；仅当 `hsv.post` 布局后判定 `table.getMeasuredWidth() > hsv.getWidth()`（真溢出）才在表下显示「← 表格较宽，可左右滑动查看 →」提示，兼顾 0.21.1「右列藏在屏幕外看不见」的旧问题。未溢出则不显示提示。
- 一键复制全文（0.21.5）：分段渲染（表格/代码块拆成多视图）后，`makeCopyable` 的长按只能复制**单个视图**的文字，用户反馈「复制 AI 回复每次只有一部分」（0.21.0 前整条回复是单 TextView，长按可整段复制）。现 `renderMessage()` 在 AI 气泡末尾按消息加「📋 复制全文」按钮：`collectReplyText(parts)` 把该消息全部 `text` part 原样拼接（保留 markdown 表格原文、跳过 `synthetic` 附件转储），`addCopyAllButton` 挂 `copyText(full)`；用户消息不加（自己的话无需复制），空回复不加。与既有「📋 复制代码」（只拼代码块）并存；历史渲染时加、流式中不加（与复制代码一致，完成后 `loadHistory` 重渲染即有）。
- 推理过程实时显示（0.21.0）：以前 run 中 `reasoning.delta` 的正文被直接丢弃（只有历史重拉才显示 💭）。现 `appendReasoning()` 把增量写进本消息的思考块（`ReasonBlock`：header 可点开/收起 + 内容 `maxLines 6` 折叠），`reasoning.ended` 调 `finishReasoning()` 改 header 文案；`loadHistory()` 清空 `reasonBlocks`（完成后由历史 💭 行接管）。事件字段实测：`data{assistantMessageID,ordinal,delta}`（同 text.delta）。
- 审批兜底轮询（0.13.9）：忙时 3 秒轮询同步查权限/提问；两处列表按 `sessionID` 过滤（端点是 location 维度）；同 id 已展示则跳过（提问重建会清空已选选项，必须跳）。→ 35=0.13.9 修权限/提问条偶发不弹（根因有二：①审批条只靠 SSE 事件触发，SSE 易失，丢一个事件就永远不弹，忙时无任何轮询兜底；② `GET /api/permission/request` 与 `GET /api/form` 是 location 维度列表（openapi 实证参数只有 location），App 取第 0 条不按 sessionID 过滤；现忙时每 3 秒轮询兜底查权限/提问，按 sessionID 过滤，已展示的同 id 跳过不重建）。
- 工具细节显示（0.13.6）：`toolDetail()` 从 `state.input` 取 shell 命令 / edit·read 路径 / grep·glob pattern / webfetch url / websearch query，状态栏「⚙️ 正在执行命令 · df -h…」、历史工具行 `⏳ name [status] · 目标` 同样显示，均截 40 字；拿不到则退回泛文案。→ 32=0.13.6 状态栏与历史工具行显示具体目标（根因：V2 `state.title` 恒空，之前只显示泛文案；现新增 `toolDetail()` 从 `state.input` 提取 shell 命令/edit-read 文件路径/grep-glob pattern/webfetch url/websearch query，状态栏后缀 `· 目标` 截 40 字，历史工具行 `toolLine` 同步兜底显示）。→ 33=0.13.7 改 busy 时仍可发送（根因：App 之前忙时禁用发送按钮并在 `send()` 里 `return`；V2 实测 busy 时 `POST /api/session/:id/prompt` 返回 200 且 `delivery:"steer"`，服务端会排队/转向；现发送按钮常使能，busy 时发会弹"已排队，当前回复结束后处理"）。→ 34=0.13.8 增加思考阶段可视化（`session.reasoning.started/delta/ended` 以前被忽略；现 reasoning 期间状态栏显示「💭 正在思考…」，首个 text delta 切换「✍️ 正在写回复…」，工具运行仍优先显示具体目标；占位气泡文案改为「… 正在思考或准备中，详情见上方状态栏 …」）。
- 发附件（0.10.0 图片，0.11.0 加文件，V2 发送形态见上 `files[{uri,name}]`）：顶栏 `＋`（无附件时）/`清`（有待发附件时，点之移除）→ 弹窗选“发送图片”/“发送文件” → 系统选择器（`ACTION_GET_CONTENT`，免存储权限）；图片下采样到最长边 1280 + JPEG 80，非图片原样拷（5MB 上限）到 `/sdcard/Download/opencode/`；可纯附件发送；成功发出后自动清除。V2 下 `guessMime` 的 `text/plain` 强制已无用（`FileAttachment` 无 mime 字段，服务端自行识别，`.txt` 实测内联 `text/plain` 正常读出）但保留无害；`external_directory` 审批在 V2 文件直发链路未触发（旧 V1 经验：审批条点“总是允许”即可）。历史里用户消息的 `files[]` 按旧占位行渲染 `📷 图片：名` / `📎 文件：名`（`name` 来自服务端回显，40 字截断、总标签 80 字上限规则不变）。**注意（0.11.1，V1 教训，V2 仍保留防御）：占位行永不写 url/base64 内容，只显示类型+大小/文件名。**
- `停止`按钮位置与显隐规则不变（V1 存档：`POST /session/:id/abort`；V2 见上 `/interrupt`）。
- 再试一次（0.16.0，第 3 步前半）：`send()` 记 `lastSentText/lastHadAttach`（带附件那次只记文字）；顶栏 `↻ 重试`平时隐藏，仅上次失败（`execution.failed` 非手动、网络发送失败）且有可重发文字时出现，点之原样重发（`retryLast()` 复用 `send()`；忙时提示等跑完；带附件只回填文字不自动发）；新一发/跑成即隐藏。服务端无 retry 接口，客户端重发等价。
- SSE：`GET /api/event`（带 Basic 鉴权）单例长连接，V2 包络为 `{id,type,data:{sessionID,…}}`（V1 为 `{type,properties}`），断线 3 秒重连：
  - `session.execution.started` / `session.step.started` → 置忙（`step.started` 附 `assistantMessageID/agent/model`，预建 AI 空气泡；`ensureBubble()`）。
  - `session.text.delta{assistantMessageID,ordinal,delta}` → 以 `assistantMessageID` 为键追加（V2 流按会话+消息组织，无 part 路由，比 V1 简单）；`reasoning.*` 忽略（历史重拉时展示 💭）。
  - `session.execution.succeeded{sessionID}` → 唯一完成路径 `onServerIdle()`（V1 是 `session.status idle`/`session.idle`，V2 已无此二事件，旧分支已删）。
  - `session.execution.failed{sessionID,error{type,message}}` → 红字 Toast（截 80 字）+ `suppressDone` + 重拉历史（替代 V1 `session.error`）。
  - 权限/提问靠兜底：V2 询问事件名不在冻结 schema 里，凡 `type` 含 `permission` → `checkPendingPerm()`，含 `form/question` → `checkPendingQuestions(true)`；无 `sessionID` 的全局配置事件（`*.updated`）同样走此兜底。另有 `permission.asked/replied` 显式兼容分支（asked 即重查，replied 即藏条，均无害）。
  - V1 已删：`message.part.delta/updated`、`session.status/retry/idle`、`session.error`、`todo.updated`、`question.*` 精确 case。
  - 工具行现状（0.21.9 已定）：运行中改由 `session.tool.*` 事件实时驱动 `runningTools`（started 带 name、called 带 input、progress 带 metadata，success/failed/error 摘状态；`input.started` 不是完成标志），不再每 3 秒拉 `/message` 整包；完成后仍由 `loadHistory()` 全量重拉补齐历史工具行（`renderV2Message` + `toolLine`，按 V2 实测读 `name`）。
- 断线重连补漏（0.21.15）：老逻辑有两个硬伤。① `setReadTimeout(0)` 无限等——切网/休眠后 TCP 静默死掉时 `readLine()` 永远不返回，既不弹「事件断开」也不重连（实测服务端**每 15 秒**发一条 `: heartbeat` 注释行，故改为 `setReadTimeout(60000)`，60 秒一行都没有即抛 `SocketTimeoutException` 走原有 3 秒重连）；② 重连成功只 `pollSessionStatus()` 把 `busy` 补回来，**断线期间生成的正文没人补**，要等整轮跑完才对齐。现重连时 `pollSessionStatus(true)`：会话仍活动 → `loadHistory()` 按服务端重建（滚动位置照旧保留）；已空闲 → 原有 `onServerIdle()`。另 `lastSseLineAt` 记录任意一行（**心跳注释也算**），`onResume()` 时若超过 25 秒没吃到一个字节（后台被杀事件流但 socket 假活），同样补一次 `loadHistory()` + 对账（首次进页 `lastSseLineAt==0` 跳过，避免和 `onCreate` 的 `loadHistory()` 重复拉）。
- 自动恢复 + 断线可见（0.22.10，真机反馈「Termux 跑长任务时断了但不显示，再发消息模型/Agent 空白，必须重启 App」）：根因有两层。① 服务端在 Termux 里，vivo 等系统会把后台 Termux 降频/冻结（尤其再叠一个 proot 重任务时），`opencode serve` 几分钟不响应；App 进页那批 `loadModels`/`loadAgents`/`loadSessionMeta`/`loadHistory` **失败一次就放弃**（旧代码还把 `modelsLoaded/agentsLoaded/sessionMetaFetched` 置 true），于是模型/Agent 永久空白，只能重启。② 请求失败时界面照常显示「空闲」，用户不知道断了。现：
  - 四个进页请求失败**不再置 loaded**，走 `scheduleDataRetry()`：5 秒起指数退避（上限 30 秒）持续重试，直到成功或页面销毁；成功后才 `applySessionMeta()`。`applySessionMeta(force)` 支持恢复后重新应用，`removeMetaPlaceholders()` 先清掉旧占位防重复。
  - 任何请求失败 → `connTrouble=true`，`refreshStatus()` 优先显示「⚠️ 服务器暂时无响应，正在自动重试…」；任意请求成功 → `markServerOk()` 清掉。SSE 断开超过 10 秒同样置 `connTrouble`（不再「断了但界面空闲」）。
  - `onResume()` 发现 25 秒没心跳时主动 `sseConn.disconnect()` 打断阻塞读、立即重连（不用等 60 秒读超时），并补拉缺失的模型/Agent/会话状态/历史。
  - SSE 重连成功且数据仍缺 → 再触发 `scheduleDataRetry()`；`AppLog` 把「SSE 断开/重连成功/loadX 失败」写入 `/sdcard/Download/opencode/app.log`（1MB 滚动），Termux 可直接 `tail` 排障。
  - 列表页 `loadSessions()` 失败也自动重试（3 秒间隔，最多 4 次，`onPause` 取消）。
  - 服务端侧仍建议：Termux 执行 `termux-wake-lock`（0.22.10 起「复制指令」已自动带上）、系统设置里给 Termux 关电池优化/允许后台活动；否则 App 只能等 Termux 被唤醒后自动恢复，无法叫醒被冻结的进程。

- 假断线自愈（0.22.11，真机反馈「有时断线，重连已成功、AI 都在输出了，壳还显示断线」）：根因两层。① `connTrouble` 只有四个数据请求成功时 `markServerOk()` 才清，**SSE 心跳和正文增量完全不清它**；② `scheduleDataRetry()` 只重试 `!xxxLoaded`（首次加载失败），进过页之后再刷新失败（重连补漏那次 `loadHistory()`、`onServerIdle()` 那次）既不重试、也没人清 → 横幅永久点亮；而 `refreshStatus()` 里它优先级高于「正在写回复」，于是文字一行行在出、横幅还钉着「服务器暂时无响应」。现：① 新增 `lastSseBeatAt`（真正读到一行的时间，`: heartbeat` 也算，**连接建立那一刻不算**）+ `sseAliveNow()`（`sseOk && 25 秒内有过一行`）；② `refreshStatus()` 里 `connTrouble` 若 `sseAliveNow()` 成立就直接自愈清掉，只有真收不到心跳才显示「服务器暂时无响应」；③ SSE 读循环每读到一行就 `markServerOk()`，横幅立刻摘；④ 新增 `noteSseDown()` 统一收口断开——「读异常」和「服务端正常关流（`readLine()` 回 null）」都走它（后者以前既不标记 `sseOk=false` 也不报错，重连线程空转），10 秒未恢复才置 `connTrouble`，3 秒后重连；⑤ 新增 `forceDataRetry`：已加载过的请求刷新失败也置位，`scheduleDataRetry()` 据此强制重拉四项（5 秒起指数退避、上限 30 秒，成功即停），不再出现「失败了但没人重试」。
- 重拉历史后的增量去重（0.21.15）：`session.text.delta` 只带 `assistantMessageID`（无 partID），流式一律以 `messageID` 为键存 `partViews/partBuf`；而 `GET /api/session/:id/message` 的 `content[]` **实测没有 `id`**，历史渲染只能用 `mid#index` 兜底。两边键对不上 → 重拉历史后迟到的增量找不到视图，会在气泡末尾**另起一个 TextView 只写尾巴**（表现为同一段话重复一截）。现 `addPartView()` 额外把本条消息**最后一个 text 视图**登记一条 `mid` 别名（`partViews`/`partBuf` 同键，buffer 用已渲染全文播种），重拉后增量接着往下写；`addCollapsedReasoning()` 同样按 `mid` 登记 `ReasonBlock`（`buf` 播种历史思考、`done=true`），迟到的 `reasoning.delta` 接在后面而不是再开一个「思考中…」块。
- 防丢 idle：`lastEventAt` + `busy` 30s 无事件 → 轮询 `GET /api/session/active`（`{data:{sid:…}}`，sid **不在表里即 idle**，替代已消失的 V1 `GET /session/status` 全量表）；SSE 重连成功同样对账。`applyPolledStatus`（busy/retry 三态机）已删，`retryText` 字段保留待 V2 retry 语义明确后再接。
- 模型搜索（0.22.8，0.25.0 改为分组折叠）：放开 openrouter 后下拉上百项，Spinner 里翻找太痛苦。模型行右侧 `🔍` 按钮与**点击模型下拉框本身**（`OnTouchListener` 拦截，`modelSpinner` 仍是状态载体）都打开 `showModelSearchDialog()`：顶部搜索框 + 下方 `ScrollView` 自绘分组列表（高 400dp），按 `providerID` 分组折叠，组头 `▾/▸ <providerID>（数量）`，默认只展开当前选中模型所在组，**不显示 baseURL**；新自定义供应商按自己的 providerID 成组、模型全部显示。搜索跨组过滤（匹配模型标签或 providerID，不区分大小写）并默认展开匹配组；点模型行 `modelSpinner.setSelection(真实下标)` 后关框，发送/档位逻辑完全复用原下拉；当前项标「当前」。模型未加载时按钮只弹「模型还没加载好」。`ModelGroupState` / `ModelGroupWatcher` 均为 **static 具名类**（D8 坑见 3.1）；旧 `ModelSearchWatcher` / `ModelPickListener` / `fillModelSearch` 已删除。
- 模型/Agent/思考 下拉初始值 = 会话真实状态（0.20.0）：进页 `loadSessionMeta()` 读 `GET /api/session/:id` 的 `agent` 与 `model{providerID,id,variant}`，等 `loadModels`/`loadAgents` 都回来后由 `applySessionMeta()` 只应用一次并**选中真实那一项**（不再用「默认（跟随会话）」占位；会话没存则插「（未设置）」占位，空 id = 发送时不切、用服务端默认）。会话当前模型若不在可显示列表（如 opencode 收费模型），插到下拉最前显示真实身份，做到“是什么就显示什么”。
- 模型下拉（0.22.8 起）：`GET /api/model`（`{data:[{id,modelID,providerID,name,cost[],variants[]}]}`）。**opencode 仍只显示免费**（`cost` 全零，2026-10 实测 84 个里 10 个免费如 `deepseek-v4.1-flash-free`），**其他 provider（openrouter 等）全部显示**——免费额度不够时用户要能切过去。排序：opencode 在前，同 provider 内免费在前，再按 `modelID`。标签带 `🆓`/`💳` 前缀（`isFreeModel()` 判定），空 `cost` 按收费显示。**不迁 openrouter key**：只显示 Server 里已配好的模型，切过去靠 `POST /api/session/:id/model`。
- Agent 下拉：`GET /api/agent`（`{data:[{id,name,mode}]}`，`mode=="primary"` 且排除 `compaction/summary/title`；V2 `id`（如 `build`）与 `name`（如 `Build`）分离，发送用 **id**）。与「思考」同行各占一半（0.20.0 起，「Agent:」在左、「思考:」在右），省一整行。
- 思考深度（0.20.0）：V2 里思考档位就是 `Model.Ref.variant`。档位表 `modelVariants` 在 `loadModels()` 时从 `/api/model` 的 `variants[]` 按 `providerID+id` 建键（**含收费/openrouter**，保证非免费模型也能显示档位）；实测如 `deepseek-v4.1-flash-free` = `low/high/max`、`nemotron-3.5-super-vl-free` = `none/minimal/low/medium/high/xhigh`、`beam-free`/`space-bunny-free` = `low/medium/high/xhigh/max`，部分模型（`longcat`/`mimo`/`nemotron-3-ultra`/`nemotron-3.5-lightning`/`big-pickle`）无档位（下拉只显「默认（无档位）」并禁用）。下拉首项恒为「默认」（空 variant = 不发，用模型默认）；**换模型即重建档位并回落「默认」**（监听器 `ModelSelectListener` 必须 static，D8 坑见 3.1；带 `lastVariantModelKey` 护栏防 Spinner 异步回调把进页预选档位重置）；进页首次 `rebuildVariants(true)` 会尝试选中会话当前 variant。发送时把选中档位并进 `model` 切换请求，实测 `POST .../model {"model":{"providerID":"opencode","id":"deepseek-v4.1-flash-free","variant":"high"}}` → 204，会话详情回 `model.variant=high`。
- 权限审批条：进页 `GET /api/permission/request?sessionID=`（`{data:[{id^per,action,resources[],message?}]}`，展示 `action + resources` 换行）+ SSE 兜底；三个按钮 → `POST /api/session/:sid/permission/:rid/reply {"decision":"once"|"always"|"reject"}`（V1 是 `POST /permission/:rid/reply {"reply"}`，枚举值相同）。
- 提问条：进页 `GET /api/form?sessionID=`（`{data:[{id^frm_,title,fields[]}]}`）+ SSE 兜底；`adaptForm()` 把 V2 field（`{key,title,description,type,options[{value,label,description}],custom,required,hidden}`）转成旧横幅结构（`multiple ⟺ type==multiselect`；`boolean` 无选项时合成 是/否；`custom` 缺省=无选项或多选时 true；`hidden` 跳过）。提交 → `POST /api/session/:sid/form/:fid/reply {"answer":{key: value|[values]|bool}}`（单选/必填沿用旧校验，未填且 `required==false` 则省略该 key）；`跳过` → `DELETE /api/session/:sid/form/:fid`（V1 是 `POST /question/:rid/reject`）。旧 `answers:[[labels]]` 形态已删，`optionValue()` 做 label→value 回查。
- 防丢 idle（V1 存档，0.11.6 修永久等待：`GET /session/status` 三路对账；V2 见上 `/api/session/active`）。
- 模型下拉（V1 存档：`GET /config/providers` 分组形态；V2 见上 `/api/model`，0.13.0 起只留 opencode 免费）。
- Agent 下拉（V1 存档：`GET /agent` + `prompt_async.agent=name`；V2 见上 `/api/agent` + 发 id）。
- 权限审批条（V1 存档：`GET /permission` + `{"reply"}`；V2 见上；`always` 仅本权限+范围+本项目规则不变）。
- 提问条（V1 存档：`GET /question` + `{"answers":[[labels]]}` + `POST .../reject`；V2 见上 form 形态）。横幅 UI 行为不变：标题行（标题+收起/展开）+ 中间 `ScrollView` 240dp + 底部提交/跳过常驻；单选点已选项可取消；陈旧待答进页默认折叠、新到默认展开。状态行优先级：权限 > 提问 > 重试 > 工具 > 写回复。
- 长按复制：所有正文/工具行 TextView 长按 → 拷**该视图**文字 → Toast `已复制`（`ClipboardManager`，无须权限）。注意：分段渲染后长按只得单段（表格单元格/代码块各是一段），整条 AI 回复的复制请用气泡底部的「📋 复制全文」按钮（0.21.5）。
- 流式滚动不再锁死（0.21.7）：以前 `scrollDown()` 无条件 `fullScroll(FOCUS_DOWN)`，`text.delta`/`reasoning.delta`/`setPartText` 每个增量都把视图拽回底部，AI 输出时用户根本划不上去看历史（真机反馈）。现加「贴底才跟随」：`stickToBottom` 由 `ScrollView.setOnScrollChangeListener` → `updateStick()` 维护（`isAtBottom()` = 距底 ≤24dp），`scrollDown()` 在 `stickToBottom==false` 时直接 return；用户滑回底部自动恢复跟随。新增 `scrollDownForce()` 只管「自己发消息 / 首次进页 / 点回到底部」三种情形。消息区外套 `FrameLayout`，右下角悬浮「⬇ 回到底部」按钮仅在上滑时出现，点它=强制回底+恢复跟随。`loadHistory()` 跑完重拉时按 `firstRender` 区分：首次进页强制到底，用户在上滑则 `removeAllViews` 后 `scrollTo(0, y0)` 复原位置（否则会归零跳到最顶）。
- 工具状态事件驱动（0.21.9）：实测 `2.0.12` 的 `session.tool.input.started{sessionID,assistantMessageID,id,name}` / `session.tool.called{…,input}` / `session.tool.progress{…,metadata{shellID}}` / `session.tool.success{…,content[]}` 已完整（另有 `session.tool.input.ended{…,text}`，**不是完成标志**，不能用来摘状态）。现 `handleEvent` 直接维护 `runningTools`：started/called/progress → `runningTools[id]=friendlyToolText(name,"",detailFromInput(name,input))`，success/failed/error → 移除；`input.started` 是唯一带 `name` 的事件，故用 `liveToolNames`（id→name）记住供后续事件复用。**已删除 `pollToolStateOnce()`**（原每 3 秒拉一次 `/api/session/:id/message` 整包 50 条、含工具全量输出，长会话可达数 MB，只为读工具状态）；`startToolPoll` 改名 `startBusyPoll`，只保留权限/提问两个小接口的 3 秒兜底轮询（SSE 易失，丢了审批事件会永远不弹，这点不能省）。副作用：若 tool 事件丢失，状态栏可能短暂残留旧工具名，跑完 `loadHistory()` 会清（`runningTools` + `liveToolNames` 一并清）。
- 正文链接可点（0.21.14）：以前正文里 AI 给的 URL 只能手抄。现 `applyRichText()` 的两条出口都走 `setLinkifiedText()`：`Linkify.addLinks(WEB_URLS)` 后把默认 `URLSpan` 换成自定义 `UrlClickSpan`（默认 span 会甩去系统浏览器），点击 `startActivity(BrowserActivity, extra "url")` 走 App 内浏览器（登录态/桥都在那边，`BrowserActivity.onNewIntent` 补了常驻页的二次导航），失败退回系统 `ACTION_VIEW`。`LinkMovementMethod` + 蓝色下划线（`#1565C0`）。**长按复制不受影响**：`View.onTouchEvent` 先处理 long-click、MovementMethod 后处理 UP，两者会同时触发，故 `makeCopyable` 记 `lastLongPressAt`，`UrlClickSpan.onClick` 在 900ms 内直接忽略；`lastLongPressAt` 是 static，长按后 0.9 秒内点别的链接也会被吞（可接受）。代码块/表格单元格不链接化（历史走 `addCodeBlock`），流式整段文本里的代码块内 URL 会被链接化（无伤）。
- 流式节流（0.21.13）：以前每个 `text.delta`/`reasoning.delta` 都立刻 `applyRichText()` 全文重建 Span + `setText`，一条长回复是 **O(n²)**（几千个增量 × 上万字），也是发热掉帧的主因（0.21.0 起富文本渲染放大）。现增量先进 `partBuf` / `ReasonBlock.buf`，标记 `dirtyParts` / `dirtyReasons`，`scheduleFlush()` 用 `uiHandler.postDelayed(100ms)` 合并刷一次（`flushStreamingNow()`），滚动也随之从每增量一次降到每 100ms 一次。**兜底 flush** 位置：`session.text.ended`、`session.reasoning.ended`、`session.execution.succeeded/failed`、`abort()`、新建 part 的首个增量（`created` 分支立即刷，避免移除占位符后空白一瞬）；`loadHistory()` / `onDestroy()` 调 `dropPendingFlush()` 丢弃在途任务，防旧 buffer 写到已移除的视图上。注意：流式中长按复制拿的是 `TextView` 当前文本，可能比 buffer 落后 ≤100ms（历史渲染后不受影响）。
- 翻页探针（0.21.12）：
0.21.11 解决了「短会话也显示按钮」，但真机又暴露残留——最老那一页若正好取满 50 条，按钮仍会顶着，点一下回「已加载 0 条」才消失（服务端「取满就给 next」的通病）。实测消息端点支持 `?limit=`，故加 `probeHasEarlier(cursor)`：整页取回后用 `?limit=1&cursor=…` 轻量探一下，回空即收起按钮（网络异常按「有」处理，别把入口弄丢）；`earlierProbeSeq` 序号保证重拉历史后在途探针结果作废。代价：每次翻页/进页多一个 1 条的小请求（约几十字节级）。
- 翻页游标回归（0.22.1 真机反馈后查，0.22.2 修）：0.21.12 加探针时**把 `earlierCursor = nxt` 的赋值删掉了**，只留下「探针回空则清空」——游标恒为 `null`，于是全新加载的历史永远不显示「⬆ 加载更早记录」，长会话（>50 条）看起来丢了前半段。现 `loadHistory()` 先按 `fetched >= MSG_PAGE_SIZE && !nxt.isEmpty()` 设游标、再发探针；探针仍负责「其实没有更早」时收起。教训：这类「加了个收敛条件」的改动要同时确认旧的正向赋值还在，否则功能整体失效且不报错。
- 翻页按钮误显示（0.21.11）：真机截图发现**刚建的 5 条消息会话也顶着「⬆ 加载更早记录」**。实测服务端 `cursor.next` 第一页永远非空（跟进该 cursor 回 `{data:[], cursor:{previous:null,next:null}}`），所以「next 非空 ⇒ 有更早」的判断在本机 2.0.12 上恒真，旧实现等于每个会话都常驻一个空转按钮。现 `normCursor()`（把 `null`/`undefined`/空串归一为空）加两道收敛：① `loadHistory()` 只在 `arr.length() >= MSG_PAGE_SIZE(50)`（真取满一页）时才设 `earlierCursor`；② `loadEarlier()` 遇到空页 / `addedViews==0`（全是已渲染条目）一律置空并提示「已到最早」。代价：恰好整 50 条且真没更早时，会多显示一次按钮，点一次即消失。
- 思考标题措辞（0.21.11）：折叠态以前一律显示「💭 思考过程（点开看全部）」，可短思考（≤6 行）其实全露着，看着像按钮坏了。现 `setReasonHeader()` 在 `post` 后按 `Layout.getLineCount() > maxLines` 判断是否真被截断：没截断就只显示「💭 思考过程」。
- 工具行可见性（0.21.10）：事件驱动后暴露一个反直觉问题——`date` 这类工具从 started 到 success 只有 **约 160ms**（实测抓包），横幅刚 setText 就被下一次 `refreshStatus()` 摘掉，肉眼完全看不见（真机反馈「没看到齿轮」；旧 3 秒轮询反而因为采样+滞留看起来"更明显"）。现加 `lingerToolText` + `lingerHideTask`：工具完成时横幅改写 `✅ 已完成 · 目标`（失败 `❌ 工具失败`）并保持 **1.5 秒**再清；新工具开始 / 新一发 / 完成对账都会 `clearToolLinger()`。`refreshStatus()` 取值顺序变为 `currentToolText()` → `lingerToolText`。
- 版本号可见（0.21.10）：列表页底部第二行右侧常驻灰色小字 `v<versionName>`（`PackageManager.getPackageInfo`），用来一眼确认「安装更新」是否真装上——之前装没装、装的是哪版全凭感觉。
- 草稿保存（0.21.9）：`input` 内容在 `onPause` 写 `SharedPreferences(opencode_drafts)` 键 `d_<sessionID>`，进页 `restoreDraft()` 回填并置光标到末尾；`send()` 发出后立即清该草稿（避免下次进来回填已发内容）。以前打一半切出去查资料，回来字全没了。
- 键盘修复（Android 15 edge-to-edge 下 `adjustResize` 可能失效）：`getWindow().setSoftInputMode(ADJUST_RESIZE)` + API 30+ 用 `WindowInsets.Type.ime()` 高度给 root 加 bottom padding（resize 已生效时 inset 为 0，不会双重顶起）；输入框获焦延迟 300ms 滚到底。**0.22.3 起统一并入 `Edge.apply(root, onImeOpen)`，同一处还补了状态栏 top 与导航栏 bottom，见 §3.6。**
- 输入区尺寸约定：输入框 `minLines=3 maxLines=6`，按钮高 44dp、宽 ≥56dp、14sp（防误触下限，不再缩小；挤不出空间时砍按钮数量而不是缩小按钮——0.10.1 把停止移出底栏即此例）。
- 可信运行状态（标题行 + 输入框上方固定横幅，同源显示，解决“长时间 AI 正在回复 不知道在干什么”）：
  - 状态机字段（全在 UI 线程读写，0.11.4 起 `session.status/error` 分支也在 `runOnUiThread` 内改状态：之前分支跑在 SSE 后台线程直接写状态调 `showDone()`，与 `setBusy` post 到主线程的 `refreshStatus()` 穿插，出现过横幅 `✅ 已完成`、标题行还停在“正在写回复”的打架）：`runningTools`（LinkedHashMap partID→人话，并行工具取最后一个）、`writingShown`、`doneShowing`（✅ 2 秒窗口，`Handler.postDelayed`，主线程定时器非新线程）、`suppressDone`（abort/error/发送失败后 idle 不许显示 ✅）。
  - `refreshStatus()` 是唯一写标题行/横幅的入口：审批条可见 → 横幅隐藏、标题“等你确认权限”；有 running tool → 工具人话（标题行绝不许出现“AI 正在回复”）；无 tool 且收到过文字增量 → “✍️ 正在写回复…”；busy 无事件 → “⏳ 已发送，等待 AI 响应…”；否则隐藏横幅、标题“空闲”。
  - 工具映射白名单（V2 实测 `Assistant.Tool{name,state{status}}`，`toolLine` 读 `name` 兼容旧 `tool`，`streaming` 视同 running，`error` 兼容字符串/`{message}` 对象；`state.title` V2 已无，恒空）：`read/glob/grep/lsp`→🔧 正在读取项目文件；`edit/write/apply_patch`→✏️ 正在修改代码；`bash`→⚙️ 正在执行命令；`webfetch/websearch`→🌐 正在联网查找资料；`task/skill`→📦 正在处理子任务；其他→🔧 AI 正在处理…，`state.title` 非空后缀 ` · `+截断 30 字。`pending/running` 登记、`completed/error` 移除。
  - 只有非 suppress 的完成（V2：`execution.succeeded`）才 `showDone()`（✅ 2 秒后隐藏）；`loadHistory` 对账与 SSE 重连提示不得覆盖 ✅ 窗口；审批 `replied`/手动回复后 `refreshStatus()` 恢复。
  - 网络抖动显示（VPN 场景，V1 语义，V2 待复测）：App↔Server 走本机回环不受 VPN 影响；VPN 抖动影响的是 Server↔模型，表现为 `session.status=retry{attempt,message}` → 横幅/标题显示“🔁 网络波动，正在重试（第 N 次）：原因（截 40 字）”，优先级仅次于审批、高于工具行；`retry` 不清工具表（恢复后继续），`busy/idle/error/send` 清掉。事件流本身断开（`sseOk=false`）时横幅追加“⚠️ 事件连接中断，重连中，状态可能不是最新”，重连成功自动消除；空闲时保持旧提示。
  - 实测（V1，2026-10-03 临时会话，事后已删）：bash pending→running→completed + title `pwd` 映射正确；abort 后 tool 输出 `User aborted`、无 error、不显示 ✅；`external_directory /sdcard/Download/*` 真触发 `permission.asked`，API reject 成功。retry 分支按 schema 实现，未能安全复现，仅编译保证。V2 下 tool 流与 retry 语义待带工具的真 run 复测。
  - 旧逻辑已删除：`setBusy` 不再直接写“AI 正在回复”，`busy` 不等同于回复中。
  - 实测（V1，2026-10-03 临时会话，事后已删）：同上（0.11.6 三路对账验证用）。V2 对账见上 `/api/session/active`。

### 3.3 BrowserActivity.java（浏览器页，0.17.0 起）

- AI 代操作网页第1步：只装浏览器框，无 AI 桥。布局=顶栏（‹ 返回 + 地址栏 + 前往）+ WebView（weight 1）+ 底栏（◀ 后退 / 前进 ▶ / ⟳ 刷新，48dp 大按钮）。
- **0.24.2 UI 重设计 Phase 3b（只换外观，业务零改动）**：
  - 52dp 顶栏（`Palette.canvas()` + 底部 hairline）：44dp `ic_back` 返回首页（`FLAG_ACTIVITY_REORDER_TO_FRONT`，常驻页不动）+ 圆角 19dp 描边地址胶囊（`ic_globe` + `urlBox` + 34dp `ic_chevron_right`「前往」；去掉原「前往」大按钮，键盘 `IME_ACTION_GO` 回车同样跳转）+ 44dp `ic_refresh` 刷新 + 44dp `ic_more` 更多菜单。
  - 更多菜单 `showMoreMenu()`（`AlertDialog.Builder.setItems`）：后退/前进/刷新/复制桥地址/关闭本页（桥继续常驻）。
  - 桥状态行：30dp 可点行（`rippleBorderless`），6dp 圆点（`bridgeDot`，`updateBridgeDot()` 按 `liveOn()` 绿 `success()`/红 `error()`）+ 12sp `textWeak` `bridgeStatus` 单行省略，点开 `showBridgeInfo()` 显示完整状态/地址/token 路径/请求头。
  - WebView 区照旧（`weight=1`、`StayClient` 具名 static 空子类、`applyWebDark()`、`live`/`attach`/`detachWeb`、`themeGen` 重建、`onNewIntent`、`go()` 全部原样）。
  - 底栏：顶部 hairline + `canvasWeak` 底，4 个等高 44dp `Ui.ghostButton`（后退/前进/刷新/关页，weight 1，`textWeak`、13sp medium、`rippleBorderless`），无硬编码色、无旧 emoji。
  - 去掉硬编码 `Color.parseColor`/旧 `Button`/旧色名，统一走 `Palette` 新 tokens + `Ui` 工厂；`Button`/`ImageButton` 全用 lambda 监听（无匿名内部类）。
- **0.24.3 修「关页后回桌面、像整个 App 被关」**：`BrowserActivity` 是 `singleTask`，多数机型上活在自己的 task 里；原「关页」只 `finish()` 收掉浏览器 task，系统就回桌面（首页 task 其实还在，桥进程也活着、`/status` 正常只 `url` 空）。现新增 `closePage()` = `finish()`（`onDestroy` 照旧 `detachWeb`，桥继续常驻）+ `backToHome()`（`REORDER_TO_FRONT` 拉回 `MainActivity` task）；底栏「关页」与 ⋯ 菜单「关闭本页」共用。`onBackPressed`/顶栏返回仍走 `backToHome()`，行为不变。
- `WebView.getSettings()` 开 `JavaScriptEnabled + DomStorageEnabled`；链接留页内靠具名子类 `StayClient extends WebViewClient`（禁止匿名内部类，D8 坑见 MainActivity）。
- 入口：`MainActivity` 底部行第三钮“🌐 浏览器”；`Intent extra "url"` 可指定起始页，缺省 `https://github.com`；无协议头自动补 `https://`。
- 常驻页（0.19.1）：`singleTask` + 返回/系统返回键只退到列表（`CLEAR_TOP`，stop 不 destroy），重进不重载、桥一直绑着；真关页走底栏第四钮“✕ 关页”（`finish` → `detachWeb`，socket 照常驻）。根因：之前返回=`finish`=页销毁，用户体感“浏览器不常驻”。
- 系统返回键=网页后退（无历史才退页）；`onDestroy` 先 detach 再 `web.destroy()` 防泄漏。
- 已验证：本机 WebView 提供者为 `com.google.android.webview` + Chrome，可用。
- 下一步（0.18.0）：本机 HTTP 桥（读 DOM 文本）；0.19.0：`/open` + `/eval{js}` 写桥；0.20.0：截图回传 `/sdcard/Download/opencode/`。
- 读桥（0.18.0，`BridgeServer.java`）：手写 `ServerSocket`，零第三方；只绑 `127.0.0.1:4098`（4096/4097 已被 server 占）；`BrowserActivity.onCreate` 起、`onDestroy` 停，不常驻；开页 toast 提示。AI 侧 curl：
  - `GET /browser/status` → `{ok,bridge,auth,tokenFile,url,title}`（0.21.8 起必带 token）；
  - `GET /browser/text?max=N` → `{ok,url,title,total,text}`（`document.title+\n+body.innerText`，默认 2 万字、上限 6 万，超长注总字数）。
  - `evaluateJavascript` 必须 UI 线程发起、回调异步：`runOnUiThread + CountDownLatch` 同步等（12秒超时）；回的是 JSON 字符串字面量，`{"v":…}` 套一层解一次；`getUrl/getTitle` 同样走 UI 线程（5秒超时，拿不到给空串）。
  - 安全（0.21.8 起）：回环绑定 + token + Host/Origin 三道闸，见下条。
  - 桥鉴权（0.21.8）：此前 `127.0.0.1:4098` **零鉴权**——本机任意 App、乃至任意网页一个简单 POST 就能驱动 App 内浏览器（带用户登录态），是真洞。现三道闸：① `Host` 必须是 `127.0.0.1`/`localhost`（可带 `:4098`），否则 403，防 DNS rebinding；② **请求带 `Origin` 头一律 403**（浏览器页面发起的 fetch/XHR 必带，Termux curl 不带；同时堵住 App 自己 WebView 内网页的 CSRF）；③ `X-Bridge-Token` 必须等于本次起桥生成的随机 token（也接受 `?token=`），否则 401（回包带 `tokenFile` 路径）。token 每次 `start()` 用 `SecureRandom` 重生成（16 字节 hex），写 `/sdcard/Download/opencode/bridge_token.txt` 首行（写失败退 App 私有目录），`stop()`/「停桥」时删文件并清空。比较用逐字符 XOR 累计防时序试探。**不碰 WebView cookie**：网页登录态与桥 token 完全无关，用户仍只需登录一次。AI 侧用法见 `~/AGENTS.md`（`TOK=$(head -1 …)`，每个 curl 带 `-H "X-Bridge-Token: $TOK"`）。
  - 常驻（0.18.2）：桥改进程级（`BrowserActivity.live` 静态持有），关页只 `detachWeb` 不断 socket，重进页 `attach` 复用；关页后 `/text` 回空（无 WebView），`/status` 照常；停桥只走列表页“停桥”钮（桥活着才出现）或等进程死。根因：返回=关页=`onDestroy`，随页生死的桥没法边聊天边用。
  - 常驻页二次导航（0.21.14）：`singleTask` 下从聊天点链接只会复用实例、`onCreate` 不重跑，故补 `onNewIntent` → 读 `url` extra → `go(url)`（`urlBox`/`web` 为空则忽略）；链接点击走 `UrlClickSpan`，见 §3.2「正文链接可点」。
  - 写桥（0.19.0，截图暂缓）：`POST /browser/open {"url"}`（只收 http/https，`loadUrl` 走 UI 线程，关页时回 409）；`POST /browser/eval {"js"}`（任意 JS：点/填/读都走这一个口，2万字上限，结果截 2 万；关页回 409）。body 按字符读+8秒超时，中文请 `\u` 转义。AI 侧范例（0.21.8 起都要带 token；`TOK=$(head -1 /sdcard/Download/opencode/bridge_token.txt)`）：
    `curl -s -X POST -H "X-Bridge-Token: $TOK" 127.0.0.1:4098/browser/open -d '{"url":"https://github.com"}'`；
    `curl -s -X POST -H "X-Bridge-Token: $TOK" 127.0.0.1:4098/browser/eval -d '{"js":"document.title"}'`；
    点按钮：`'{"js":"document.querySelector(\"form button\").click()"}'`，填表：`'{"js":"document.querySelector(\"input\").value=\"x\""}'`。

### 3.4 Palette.java（深色模式，0.22.0）

- **背景**：以前颜色全写死在三个 Activity 里（`ChatActivity` 59 处、`MainActivity` 5 处、`BrowserActivity` 4 处，共 30 个色值），深色无从下手。
- **做法**：`Palette` 提供语义色，内部 `c(dark, 浅色值, 深色值)` 两套；取色一律 `Palette.xxx()`，**禁止再写 `Color.parseColor("#…")`**（`Palette` 内部除外）。语义色清单：`pageBg / surface / barBg / userBubble / textPrimary / textSecondary / textMuted / rowBg / codeBg / border / permBg / permText / questionBg / questionText / error / okBg / okText / interrupted / accent / onAccent / link / scrim / highlight`。
- **三态**：`MODE_SYSTEM / MODE_LIGHT / MODE_DARK` 存 `SharedPreferences(opencode_theme).mode`。`Palette.init(ctx)` 解析（跟随系统时读 `Configuration.uiMode` 的 `UI_MODE_NIGHT_MASK`）；`Palette.cycle(ctx)` 循环换档并落盘，同时 `gen++`。
- **主题应用**：`Palette.apply(activity)` 在 `super.onCreate` 之后、建任何视图之前调用——`setTheme(Theme_Material_NoActionBar / Theme_Material_Light_NoActionBar)`，这样 `AlertDialog` / `Spinner` 弹层 / `EditText` / `Button` 的默认配色一起变（只改背景会得到「黑底浅控件」的拼接感）；同时设 `windowBackground`、状态栏/导航栏颜色与图标明暗（API 30+ 用 `WindowInsetsController.setSystemBarsAppearance`，以下用 `SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|LIGHT_NAVIGATION_BAR`）。
- **切换入口**：列表页标题行右侧按钮，文案即当前档（`🌓 跟随系统` / `☀️ 浅色` / `🌙 深色`），点一下换档再 `recreate()`——已建视图里的 Span 颜色改不动，重建最省事。对话框/下拉层因此也一起换。
- **列表项**：`simple_list_item_1` 的正文色来自主题，深色底上必须显式给色，故 0.22.0 新增 `RowAdapter`（**static**，D8 坑见 3.1）在 `getView` 里设 `Palette.textPrimary()`；0.23.0 列表改卡片后由 `SessionAdapter`/`RowView` 取代（同样 static、显式取色）。
- **卡片层级（0.23.0）**：新增 `Palette.card()`（浅 `#FFFFFF` / 深 `#171C22`）与 `Palette.cardBorder()`（浅 `#E1E5EA` / 深 `#2A323C`），用于会话卡片与底部「连接/诊断」面板，和 `pageBg`（`#F5F5F5` / `#0F1216`）拉开三层明度差 + 1dp 低对比描边。
- **常驻页跟随**：`BrowserActivity` 记 `themeGen = Palette.gen()`，`onResume` 发现代号变了就 `recreate()`（singleTask 常驻页不重建会「黑底浅控件」；WebView 重建但 cookie 在磁盘，登录态不掉）。`ChatActivity` 不处理：切档入口在列表页，聊天页返回即销毁。
- **网页深色（尽力而为）**：API 33+ `setAlgorithmicDarkeningAllowed(isDark)`，29–32 `setForceDark(FORCE_DARK_ON/OFF)`，26–28 无 API；站点自带深色时以站点为准，算法暗化的效果不保证。
- **配色值（浅 → 深）**：`pageBg #F5F5F5→#0F1216`、`surface #FFFFFF→#1B2026`、`textPrimary #222222→#E6EAF0`、`textSecondary #666666→#B2BAC4`、`textMuted #999999→#8B939D`、`rowBg/codeBg #EEEEEE/#F0F0F0→#242A31`、`border #CCCCCC→#3B444E`、`userBubble #DCF8C6→#24402C`、`permBg #FFF3E0→#3A2E1D`、`questionBg #E3F2FD→#16293C`、`error #C62828→#FF7B72`、`okText #2E7D32→#7FD88F`、`interrupted #8D6E63→#C3A69B`、`accent #1976D2→#2F6FD0`、`link #1565C0→#6CB0FF`。
- **已知限制**：① 主题在 Activity 创建时定死，深浅切换必须重建页面；② 网页暗化依赖 WebView 版本，效果不可控；③ 系统通知/系统弹窗由系统主题决定，App 改不了。
- **设计系统重定色（0.24.0）**：按 OpenCode 桌面 tokens（`--v2-*`）重写浅/深色值：浅色 canvas `#FFFFFF` / canvasWeak `#FAFAFA` / codeBand `#FAFAFA` / userBubble `#F2F2F2` / surfaceStrong `#EEEEEE` / text `#161616` / bodyText `#242424` / textStrong `#0A0A0A` / textWeak `#5C5C5C` / textTertiary `#6E6E6E` / border `#E6E6E6` / borderStrong `#CCCCCC` / accent `#242424` / link `#3A5BF6`；深色 canvas `#161616` / canvasWeak `#101010` / codeBand `#1C1C1C` / userBubble `#2E2E2E` / surfaceStrong `#3A3A3A` / text `#EDEDED` / bodyText `#DDDDDD` / textStrong `#FAFAFA` / textWeak `#AEAEAE` / textTertiary `#8A8A8A` / border `#2D2D2D` / borderStrong `#454545` / accent `#DBDBDB` / link `#A2BCFF`。新增 `canvas/canvasWeak/codeBand/surfaceStrong/text/bodyText/textStrong/textWeak/textTertiary/borderStrong/success/dangerFill/onAccentRipple` 与 `setMode(ctx, mode)`（设置页三态单选直调，持久化同一份 prefs，`gen++`）；所有旧语义方法名保留并映射到新色，未改版页面自动跟随。`label()` 去掉 emoji。
- **Ui.java（0.24.0）**：纯 UI 小工具，无内部类：`dp/dpf/hairline()=1px/round/roundStroke/ripple/rippleStroke/rippleBorderless/tinted/iconButton/setIcon/pillButton(BTN_PRIMARY|NEUTRAL|DANGER)/ghostButton/medium()`。**GradientDrawable/RippleDrawable 每次调用都新建实例，禁止多个 View 共享同一可变实例**；`iconButton` 用 padding 实现 44–48dp 触控区与 20–24dp 图标；`tinted` 先 `mutate()` 再 `setTint` 防污染资源缓存。
- **易漏点（0.22.1 补）**：`Color.parseColor("#…")` 之外还有直接写 `0xFF…` 的 **int 字面量**——表格单元格底色 `0xFFEEEEEE / 0xFFFFFFFF`、行内代码 `BackgroundColorSpan(0xFFF2F2F2)`。0.22.0 只换了 `parseColor`，漏掉这两处，深色下变成「白底浅字」，表格整片像空的（真机截图）。查漏命令：`grep -n '0x[0-9A-Fa-f]\{8\}' *.java`（`Palette.onAccent()` 恒白除外）。

### 3.5 SettingsActivity.java（设置页，0.24.0）

- 纯 Java 分组列表，无 XML：顶栏 52dp（`ic_back` 44dp 返回 + 16sp medium「设置」+ hairline），`ScrollView` 内三组圆角卡片（`canvasWeak` 12dp 圆角 + 1px `border` 描边，行 `minHeight 52dp`、左列主文案 15sp + 副文案 12sp `textWeak`、行间 hairline 左右缩进 16dp、`Ui.ripple` 水波）。
- **外观**：主题三态单选（跟随系统 / 浅色 / 深色），选中行右侧 `ic_check` 着 `Palette.accent()`；点击 `Palette.setMode(this, mode)` 持久化到同一份 `opencode_theme` prefs 并 `recreate()`；`onResume` 发现 `themeGen != Palette.gen()`（如在别处改档）也 `recreate()`。返回首页时 `MainActivity` 同样按 `themeGen` 重建。
- **服务**：复制启动指令（0.24.4 取代原「连接/诊断」行，转发 `MainActivity.copyStartCommand(this)`，副文案「服务器没跑时复制到 Termux 粘贴回车」）、浏览器（启动 `BrowserActivity`，副文案显示桥是否在跑）、服务器地址 `127.0.0.1:4097`、浏览器读桥 `127.0.0.1:4098`（只读展示）。
- **关于**：安装更新（`MainActivity.installUpdate(this)`）、查看崩溃日志（仅 `CrashLogger.latest(this) != null` 时显示，转发 `MainActivity.showCrashLog(this)`）、版本 `v<versionName>`。
- 清单已注册 `SettingsActivity`（portrait、configChanges 同现有 Activity、`exported="false"`）。

### 3.6 Edge.java（系统栏内边距 / edge-to-edge，0.22.3）

- **背景**：targetSdk 35 在 Android 15 上**强制 edge-to-edge**，窗口内容会画到状态栏、导航栏底下。本项目是纯代码布局，从未处理 insets——真机表现：聊天页标题「GitHub官方地址获取」被状态栏的时间和信号图标压住（截图实证），列表页靠 `dp(24)` 顶部 padding 碰巧躲过，底部输入栏也可能贴到导航条上。
- **做法**：`Edge.apply(root[, onImeOpen])` 给根布局挂 `setOnApplyWindowInsetsListener`，把 `statusBars | displayCutout` 的 top 与 `navigationBars / ime` 取最大后的 bottom **加到原有 padding** 上（记住原值，避免每帧累加）。API < 30 直接 return：老系统默认 `fitsSystemWindows`，内容本来就在栏下方。
- **不会双重留白**：Android 10–14 未强制 edge-to-edge 时，这些 inset 已被 decor 消费（读到 0），加 0 无副作用；键盘态若 `adjustResize` 已缩窗口，`ime` 也是 0（沿用 0.21.x 的判断）。
- **接入点**：三个 Activity 的根布局各一行 `Edge.apply(root)`；`ChatActivity` 传 `onImeOpen = () -> scrollDown()`，键盘弹出时滚到底部（替代原来只处理 IME 的监听器）。`MainActivity` 顶部 padding 从 `dp(24)` 降到 `dp(8)`，其余交给 insets。
- **取舍**：现在 padding 加在**根布局**上，所以状态栏那条带子显示的是页面底色（`pageBg`），不是顶栏颜色；要「顶栏颜色延伸到状态栏后面」得把 inset 加到顶栏自身并让顶栏背景铺到 y=0，改动更大，暂不做。
- **验证**：Android 15 真机，聊天页标题不被时间/图标遮挡、输入框随手势条留白；键盘弹出时输入栏在键盘上方且不被二次顶起。

### 3.7 模型供应商管理（0.25.0）

- **入口**：主界面左侧抽屉「模型供应商」→ `ProvidersActivity`（`MainActivity` 的抽屉行在「设置」上方）。聊天页顶部模型摘要/下拉保留不变。
- **统一管理**：一页内分「自定义供应商」「内置供应商」「Termux 助手」三块。自定义供应商显示名称/ID/模型数/Base URL/密钥是否已配置，可点开编辑、可删除（二次确认）；内置供应商来自 `GET /api/integration` 的已连接项（`connections[]` 含 `credential`/`env` 及 `status` 告警），点击可替换 Key 或移除凭据；「添加内置供应商」提供可搜索选择器（只列 `methods[]` 含 `{"type":"key"}` 的集成，按名称排序）。
- **自定义供应商配置**：`opencode.json` 顶层 `providers.<id>`：
  ```json
  {"name":"显示名","package":"@opencode/ai/providers/openai-compatible",
   "settings":{"baseURL":"https://…/v1"},"models":{"model-id":{"name":"model-id"}}}
  ```
  其他顶层字段（`plugins`/`mcp` 等）原样保留；已有 provider 的其他字段也保留。
- **Termux 助手（`TermuxHelper.java` + `assets/opencode-provider-helper.py`）**：
  - App 沙箱不能直接写 `~/.config/opencode/opencode.json`，改由 Termux `RUN_COMMAND` 调 Python 脚本：`python3 ~/.config/opencode/opencode-provider-helper.py <ping|list|upsert|delete> <base64url(json)>`。Intent 发往 `com.termux/.app.RunCommandService`（action `com.termux.RUN_COMMAND`，extras 均为 String：`RUN_COMMAND_PATH`=Termux python3、`RUN_COMMAND_ARGUMENTS`、`RUN_COMMAND_WORKDIR`、`RUN_COMMAND_BACKGROUND="0"`、`RUN_COMMAND_SESSION_ACTION="0"`）。
  - 清单已加 `com.termux.permission.RUN_COMMAND` 与 `<queries><package com.termux/></queries>`。Termux 侧需 `~/.termux/termux.properties` 含 `allow-external-apps = true` 并 `termux-reload-settings`。
  - 首次使用未检测到助手时：自动弹配置说明对话框，并保留顶部横幅 + 页面底部「Termux 助手配置说明」常驻入口；含「复制安装命令」（幂等：把 APK assets 导出的 `/sdcard/Download/opencode/opencode-provider-helper.py` 复制到 `~/.config/opencode/`、chmod 700、补 `allow-external-apps` 行、reload）与「重新检测」（走 `ping`）。超时/不可用统一映射为 `ERR_TIMEOUT`/`ERR_MISSING` 中文提示，写操作失败时也会弹说明。
  - 结果文件 `/sdcard/Download/opencode/provider_helper_result.json` 用 `requestId` 匹配，App 每 150ms 轮询（list/ping 约 4.5–5s，写操作 8s 超时）；脚本原子写结果（临时文件+`os.replace`，共享存储不支持 rename 时退回覆写）。
  - 脚本修改 `opencode.json` 前备份 `opencode.json.bak`（600），临时文件 fsync 后 `os.replace`，最终 `chmod 600`；只返回非密钥元数据。
- **API Key 安全**：Key **不经过 Termux 参数/脚本/opencode.json/公共存储/日志/界面回显**。App 直接 `POST /api/credential` 存入 OpenCode 凭据库（`ProvidersApi.replaceCredential`：新建 `activate=true` 凭据成功后删除该 integration 的旧凭据；`deleteCredentialsForIntegration` 用于删除供应商/移除内置凭据）。`GET /api/credential` 响应含明文 key，`ProvidersApi.listCredentials()` 只取 `id/integrationID/label/active`；唯一读取明文的是 `activeKeyForIntegration()`（编辑自定义供应商时 Key 留空，内存内取旧 key 去请求 `/models`，不打印不落盘）。
- **模型列表**：表单里「从 /models 获取」用当前输入 Key（编辑留空则取已存 key）请求 `baseURL/models`，404/405 时再试 `baseURL/v1/models`（已以 `/v1` 结尾则只试一次）；401/403 直接提示鉴权失败；兼容 `{data:[{id}]}`、`{data:{id:…}}`、裸数组、字符串项；结果与文本框已有手动项合并去重。模型 ID 每行一个，保存前校验 ID（`^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$`，且不能与已有内置/自定义 ID 冲突）、显示名、Base URL（http/https + host）。
- **热加载**：保存/删除自定义供应商、替换/移除内置凭据后调 `POST /api/location/reload`（`{}`，204），不重启 4097 server。
- **纯 Java 无 XML**，遵循 `Palette`/`Ui`/`Edge`/`CrashLogger`；`ProvidersActivity.IntegrationInfo`、`ProviderRow`、`PickerWatcher` 与 `ProvidersApi.Resp`/`Cred`/`ModelFetchException` 均为 static 具名内部类（D8 约束）。

## 4. Server API 表（OpenCode 2.0.12 已核实、2.2.5 补充集成/凭据接口，App 只连 V2）
核实方式：`https://opencode.ai/v2/openapi.json`（117 接口，已存 `$PREFIX/tmp/v2-openapi.json` 即 `/data/data/com.termux/files/usr/tmp/v2-openapi.json`）+ 本机 `2.0.12` 实测（4097 端口测试会话，事后已删）。**全部要 Basic 鉴权**（`opencode:<密码>`，密码来源见第 1 节），**全部包 `{data}` 信封**（列表另有 `cursor` 分页）。V1 表（`1.18.29`）已退役，见 git 历史。

| 方法与路径 | 用途 | 备注 |
|---|---|---|
| `GET /api/info` | 连通检查 → `{version,pid,urls}` | Basic 通过（裸访 401）；V1 的 `/global/health` 已无 |
| `GET /api/session?limit` | 会话列表 `{data:[Session.Info],cursor}` | 默认 50 条；V1 返回裸数组 |
| `POST /api/session` | 建会话，body `{}`/`{"title"}` → `200 {data}` | 实测通过 |
| `GET /api/session/:id` | 会话详情 `{data}`（含 `cost/tokens`） | 费用显示靠它 |
| `PATCH /api/session/:id` | 改名 `{"title"}` → 204 | V1 要 200，V2 204 亦可 |
| `DELETE /api/session/:id` | 删除 → 204 | 实测通过 |
| `GET /api/session/:id/message` | 聊天记录 `{data:[Message],cursor}`，**服务端返回倒序（新在前）**，客户端先反转再按 `time.created` 稳定升序 | user 扁平 `{text,files[]}`；assistant `{agent,model,content[],finish,cost,tokens}`；`idle{outcome}` 为完成标记 |
| `GET /api/session/:id/diff` | 本轮改动 `data:[{file,patch,additions,deletions,status}]`，默认 newest user turn（`?from=` 可指定轮） | 空数组=本轮无文件改动；聊天页“改动”按钮靠它 |
| `POST /api/session/:id/prompt` | 发消息 `{"text","files?[{uri,name}]"}` → `200 {data:{inbox}}` | `text` 必填；无 per-message model/agent（先调 switch）；`FileAttachment{uri,name}` 无 mime，服务端自识别内联 |
| `POST /api/session/:id/model` | 切模型 `{"model":{"providerID","id","variant?"}}` | `Model.Ref` 要 `id`（错用 `modelID` 则 400）；`variant`=思考档位（0.20.0，可选，不带键即模型默认）；发送前按真实下拉值先调；新建会话动态切第一个 opencode 免费模型 |
| `POST /api/session/:id/agent` | 切 Agent `{"agent": id}`（发 id 如 `build`） | 下拉非默认时先调 |
| `POST /api/session/:id/interrupt` | 停止 → `{interrupted:bool}` | 闲时 false，无害 |
| `GET /api/event` | SSE（包络 `{id,type,data}`） | 完成事件 `session.execution.succeeded/failed`；流增量 `session.text.delta` |
| `GET /api/session/active` | 在跑会话表 `{data:{sid:…}}`，缺席即 idle | 替代已消失的 V1 `/session/status`，看门狗+重连对账用 |
| `GET /api/model` | 模型下拉 `{data:[{id,modelID,providerID,name,cost,variants[]}]}` | 0.22.8：opencode 只留 `cost` 全零免费（实测 10 个），其他 provider（openrouter）全显示；标签带 🆓/💳；右侧 🔍 搜索；`variants[].id` = 思考档位（全量建表含收费模型） |
| `GET /api/agent` | Agent 列表 `{data:[{id,name,mode}]}` | `primary` 过滤，排除系统 agent |
| `GET /api/permission/request?sessionID=` | 待审批 `{data:[{id^per,action,resources[],message?}]}` | 实测空为 `{data:[]}` |
| `POST /api/session/:sid/permission/:rid/reply` | 审批 `{"decision":"once"\|"always"\|"reject"}` | 枚举同 V1，键名 `decision`，域限本会话 |
| `GET /api/form?sessionID=` | 待答提问 `{data:[{id^frm_,title,fields[]}]}` | field `{key,title,description,type,options[{value,label,description}],custom,required,hidden}` |
| `POST /api/session/:sid/form/:fid/reply` | 提交 `{"answer":{key: value\|[values]\|bool}}` | `optionValue()` 做 label→value 回查 |
| `DELETE /api/session/:sid/form/:fid` | 跳过提问（取消表单） | 替代 V1 `POST /question/:rid/reject` |
| `GET /api/integration` | 供应商集成目录 `{data:[{id,name,methods[],connections[]}]}` | 2.2.5 实测 338 项；`methods` 含 `{type:"key"}` / `{type:"env",names[]}` / `{type:"oauth"}`；`connections` 含 `{type:"credential",id,label,method,status?}` 或 `{type:"env"}` |
| `GET /api/provider` | 已配置的供应商 `{data:[{id,…}]}` | 含内置已连接与 `opencode.json` 里的自定义供应商（需 reload 后出现） |
| `GET /api/model` | 模型列表 `{data:[…]}` | 2.2.5 实测 450 条（openrouter 353 / opencode 95 / deepseek 2），字段同前 |
| `GET /api/credential` | 凭据列表 `{data:[{id,integrationID,label,active,value{type,key}}]}` | **响应含明文 key**；App 只读元数据，禁止打印/落盘 |
| `POST /api/credential` | 新建凭据：`{"id":"cred_xxx","integrationID","label","value":{"type":"key","key"},"activate":true}` → 200 | 替换 Key = 先建新的并激活，再删旧凭据 |
| `DELETE /api/credential/:id` | 删除凭据 → 204 | 移除内置凭据 / 删除自定义供应商清理 key |
| `POST /api/credential/:id/activate` | 激活指定凭据 | 本次未使用（新建时 `activate=true`） |
| `PATCH /api/credential/:id` | 仅可改 `label` | 本次未使用 |
| `POST /api/location/reload` | 热加载配置（body `{}` 亦可）→ 204 | 改完 `opencode.json` / 凭据后调用，不重启 server |

明确无接口（实测 404 / openapi 无）：`GET /session/:id/todo`（待办显示已隐藏）、`GET /session/status`（V1 全量表）、V1 全套裸路径（`/session`、`/event`、`/permission`、`/question`、`/config/providers`、`/agent`、`/prompt_async`、`/abort`——打 V2 会返回 HTML 或 4xx）。

SSE 事件 `type`（`data` 内含 `sessionID`）：`server.connected` / `session.inbox.enqueued|delivered` / `session.execution.started|succeeded|failed{error?}` / `session.step.started{assistantMessageID,agent,model}|streamed|ended|failed` / `session.reasoning.started{assistantMessageID,ordinal,state}|delta{assistantMessageID,ordinal,delta}|ended` / `session.text.started|delta{assistantMessageID,ordinal,delta}|ended` / `session.usage.updated` / 全套 `*.updated` 配置事件。询问类事件名不在冻结 schema，以子串兜底（见 3.2）。

**0.21.0 实测补充（重要）**：V2 `2.0.12` 现在**确实有工具级 SSE 事件**（旧文档说"未观测到"已过时，见 3.2「工具行现状」）：`session.tool.input.started{assistantMessageID,id,name}` → `session.tool.called{assistantMessageID,id,input}` → `session.tool.progress{assistantMessageID,id,metadata}`（可多次）→ `session.tool.success{assistantMessageID,id,content[]}`，另有 `shell.created/exited/deleted`。0.21.9 已接入这套事件替换掉原先每 3 秒拉 `/message` 的轮询（实测 `input.ended` 早于 `called` 到达，**不能**当完成标志；完成只认 `success`/`failed`/`error`）。抓包样本：`{"type":"session.reasoning.delta","data":{"sessionID":"…","assistantMessageID":"msg_…","ordinal":0,"delta":"…"}}`。

### 4.1 上游依赖与版本锁定（硬规矩）

- **唯一上游**：OpenCode Server 的 V2 API（§4 那张表）。App **不实现** Agent、模型调用、工具系统、联网搜索——全部由 server 承担（见 §1「不做的事」）。稳定性公式是「**自己代码少变 × 上游接口不变**」，上游已免费维护的那半边不要拿回客户端重写，那是净负债。
- **锁定版本**：本机 `2.2.5`（2026-12 `GET /api/info` 的 `version` 自证；此前锁定 `2.1.4`）。**不追新、不自动升级**；升级是独立动作，必须过下面检查表。V1 老服务留在 `4096`（`1.18.29`）不动、App 只连 V2 `4097`——双装共存是版本锁的物理手段，别为了清爽卸掉。
- **已吃过的接口漂移**（同类变更还会再来，当预警信号看）：

  | 变更 | 客户端症状 | 当时的处理 |
  |---|---|---|
  | V1→V2 整体改版 | 接口/SSE/鉴权/消息结构全变 | 0.12.0 整体迁移 |
  | keep-alive 空闲 6 秒 FIN | 低频操作必失败，像断线 | 0.22.9 短请求加 `Connection: close` |
  | 失败原因挪到 `assistant.error{}` | 只显示「failed」，没有原因 | 0.22.4 复制进 `info` 再取 |
  | 历史 `content[].id` 为空 | 重连后重复尾巴 | 0.21.15 改用 `mid#index` 别名 |

- **升级前必查**（逐条过，命中任一条都要真机复验）：
  1. `GET /api/info` 的 `version` + diff `https://opencode.ai/v2/openapi.json`：新增/删除/改名接口；
  2. 连接层：keep-alive 空闲时长、是否回 `Connection: close`、SSE 心跳间隔（2.1.x 实测约 6 秒关连接 / 15 秒一次心跳；2.2.5 下短请求仍统一 `Connection: close`）；
  3. 信封与鉴权：`{data}` 包、Basic、SSE 事件 `type` 命名（`session.tool.*` / `session.execution.*` / `session.text.delta`）；
  4. 消息结构：`content[]` 的 part 种类、`error{}` 挂在哪层、`id` 是否可空；
  5. `Model.Ref` 字段名（`id`，不是 `modelID`）与 `variants[]` 思考档位；
  6. 升级后真机走一遍全链路：发消息 → 工具 → 完成 → 中断 → 审批 → 提问 → 翻历史 → 切模型/Agent/档位。
- **升级失败就回退**：旧版本包留着（V1/V2 双装已示范）。接口若是大改（V1→V2 那种），先评估再动手，不要「在原地改到能跑」。
- 与 §6 的分工：§6 记的是 **上游没提供的接口**（等上游），本节记的是 **上游发生变化**（要跟着改）。

## 5. 构建与安装（必读，有坑）

- **构建方式**：纯 Android SDK，不用 Gradle、不用联网下载依赖。在 `app/` 下跑（手机存储分区可能不支持执行权限，统一用 `bash` 启动）：
  ```
  cd "/sdcard/opencode伪安卓版/app"
  bash build-apk.sh
  ```
  依次做：`aapt2 compile → aapt2 link（--java build/gen 生成 R.java）→ javac（编译 build/gen + src/java）→ d8 → zipalign → apksigner`，产物 `app/OpenCodeClient.apk`。0.24.0 起聊天页用 `R.drawable.ic_*`，构建脚本加 `--java build/gen` 生成 R.java 并纳入 javac 源列表。0.25.0 起 `aapt2 link` 加 `-A assets`，把 `app/assets/opencode-provider-helper.py` 打进 APK（`TermuxHelper.exportScript` 运行时导出到 `/sdcard/Download/opencode/`）。
- **工具链（勿升级）**：`build-tools/34.0.4` + `platforms/android-35` 编译 + `platforms/android-33` 链接 + `javac --release 17`。教训：`35.0.1` 的 `aapt2` 在本机报 `Exec format error`，只能用 `34.0.4`（Gloomfall 同款已验证）。
- **安装**：项目已在手机存储，安装器可直接读取，无须再复制到 Download：
  ```
  termux-open "/sdcard/opencode伪安卓版/app/OpenCodeClient.apk"
  ```
  历史坑：以前项目在 Termux 私有目录（`~/...`）时安装器读不到，会报“解析软件包时出问题”，才需要中转 Download；搬家后已无此问题。
- **版本**：每次发版 `AndroidManifest.xml` 的 `versionCode +1`（否则系统拒更新）。历史：1=0.1.0 空壳连通 → 2=0.2.0 列表新建 → 3=0.3.0 聊天 → 4=0.3.1 键盘+模型 → 5=0.4.0 删除改名复制审批 → 6=0.4.1 一键复制指令 → 7=0.5.0 可信运行状态栏 → 8=0.6.0 网络重试与中断显示 → 9=0.7.0 App 内安装更新按钮 → 10=0.8.0 提问条（question.asked/reply/reject，修“3个问题只显示AI正在处理”）→ 11=0.8.1 提问横幅防盖屏（标题+240dp滚动选项区+常驻提交/跳过，收起/展开）+ 历史提问进页默认折叠（修“提问盖住界面看不到确定键”“旧提问进页就弹”）→ 12=0.8.2 单选点已选项可取消（修“点错无法取消，只能换选，纯手输也被迫带选项”；提交校验不变，每题仍至少要选项或手输其一）→ 13=0.8.3 费用/token 显示（列表行 + 聊天标题，`GET /session`/`GET /session/:id` 的 `cost`/`tokens`，缺口表第 5 条结项）→ 14=0.8.4 Todo 进度显示（聊天标题 `（待办x/y）`，进页/idle/SSE `todo.updated` 刷新，缺口表第 2 条结项）→ 15=0.9.0 Agent 下拉（模型行下方，`GET /agent` 过滤 + `prompt_async.agent`，缺口表第 3 条结项）→ 16=0.10.0 发图片（`＋图` 选图压缩 + `file` part，历史占位行，缺口表第 1 条结项）→ 17=0.10.1 停止移顶栏右侧仅忙时显示、底栏只留图/输入/发送（修“输入框被挤压”）→ 18=0.11.0 附件入口收成顶栏 `＋` 并支持发文件（图片压缩/文件原样 5MB 上限，按 mime 占位行）；另 2026-10-03 项目从 `~/opencode-android-client` 搬到 `/sdcard/opencode伪安卓版`（无代码变更，版本号不动）→ 19=0.11.1 修发 `.md` 后整页被 base64 糊住（历史 file part 的 `data:;base64` 不再进气泡，只显示类型+大小，文件名/`label` 截断）→ 20=0.11.2 修发 `.md` 后 AI 回复看似空白（Server 把文本附件展开成 synthetic 全文转储：隐藏 `Called the Read tool` 噪音、折叠 `>300` 字转储为一行占位；空 reasoning 跳过；无内容 assistant 泡显示 `⋯ AI 正在准备回复 ⋯`）→ 21=0.11.3 修发 `.md` 报错空白（根因：Server 拒收 `text/markdown` mime，`UnknownError` + assistant `parts=[]`，旧占位把错误盖住；现 `.md` 强制发 `text/plain` + 保留原后缀，`info.error` 直接红字显示）→ 22=0.11.4 修标题行与横幅打架（根因：`session.status/error` 分支在 SSE 后台线程直接改 UI 状态调 `showDone()`，与主线程的 `refreshStatus()` 穿插；现分支统一在 `runOnUiThread` 内执行）→ 23=0.11.5 修安装更新一次都没成功过（根因：缺 `STATUS_PENDING_USER_ACTION` 处理，从没拉起过系统确认框；现用 `EXTRA_INTENT` 拉起，失败 toast 带状态码）→ 24=0.11.6 修服务端已完成客户端永久等待（根因：完成只认 `session.status idle`，新规范 `session.idle` 未处理 + SSE 丢事件无兜底；现 `session.idle` 同路径完成 + `busy` 30s 无事件轮询 `GET /session/status` + 重连即对账，三路共用 `onServerIdle()`）→ 25=0.12.0 完整迁 V2（`opencode 2.0.12`，`4097` + Basic 鉴权 + 全 `/api` + `{data}` 解包：A 基建与列表页 → B 历史/发送/SSE/停止 → C 模型/Agent 下拉 → D 审批 permission/form 提问 → E 附件 `FileAttachment` 实测 + 待办隐藏 + 本次文档同步；V2 实测：问答流 `fledge-alpha-free` 免 key 可用，`session.execution.succeeded/failed` 为完成事件，`text.delta` 按 `assistantMessageID` 追加，`todo` 与 `/session/status` 确认消失；`fledge` 免费模型偶发 `provider.invalid-output` 致 run failed，属模型侧抖动非客户端 bug）→ 26=0.13.0 只显示 opencode 免费模型（`GET /api/model` 过滤 `providerID==opencode` 且 `cost` 全零，81 取 10如 `fledge-alpha-free`，收费/openrouter 隐藏，不迁 openrouter key；`toolLine` 按 V2 实测改读 `name`+`streaming`+对象型 `error.message`；文档补 `files[]` 回显/`synthetic` 折叠/`permission.asked` 分支/openapi 路径）→ 27=0.13.1 修选模型发不出+默认不用 opencode（根因：切模型误发 `modelID` 键，服务端要 `Model.Ref{id,providerID}`，一选就 400 中断发送；新建会话跟随服务端默认 `openrouter` 免费；现切模型改发 `id`，新建自动切 `opencode/fledge-alpha-free`，默认会话无模型空转（assistant `content=[]` 常 running）即消失）。→ 28=0.13.2 修聊天记录倒序（根因：V2 服务端 `GET /api/session/:id/message` 返回倒序数组（新在前），App 原样顺序 `addView` 导致最新消息在最上；现 `loadHistory()` 先按 `time.created` 升序排序再渲染）。→ 29=0.13.3 修停止反馈延迟且被标红（根因：`abort()` 只发 Toast 不改 UI 状态，得等十几秒服务端 `session.execution.failed` 才知道已停；且 V2 中断 run 的 `idle.outcome` 为 `interrupted`，被旧逻辑渲成红字「❌ 运行未成功：interrupted」；现 `abort()` 立即 `stoppedAwait` 置位、标题行/横幅即显「⏹️ 已发送停止，等待服务器确认中断…」、`setBusy(false)` 并补一次 `/api/session/active` 对账，`execution.failed` 命中 `stoppedManually` 时只显示中性「已停止」不红字不报错，`interrupted/aborted/cancelled` 的 idle 历史渲染为灰棕「⏹️ 已停止」）。→ 30=0.13.4 修运行中只见空白气泡看不到进展（根因：V2 无 part 级 tool SSE 事件，运行时气泡只收 text delta，用工具期间只剩一条白条；现忙时每 3 秒轮询 `/api/session/:id/message` 快照把 running/pending/streaming 的 tool part 同步进 `runningTools`，上方状态栏即实时显示"正在执行命令/正在修改代码"等；预建 AI 气泡改为"… AI 正在处理，进行中的工具见上方状态栏 …"占位，首个 text delta 到达即移除）。→ 31=0.13.5 修 0.13.4 轮询取错消息（V2 消息倒序，0.13.4 从数组尾部找 assistant 取到的是最老一条，导致工具状态永远不更新；改为从数组头找最新 assistant；另 V2 工具名为 `shell`，白名单补上等同 bash 的映射）。→ 32=0.13.10 修早先对话看不见（根因：服务端 `GET /api/session/:id/message` 默认只回最新 50 条，App 从不跟 `cursor`，长会话早期消息永远不渲染；现存 `cursor.previous`，顶部“⬆ 加载更早记录”按游标向前翻、prepend 后按高度差回滚保持位置；`msgBubbles` 查重防重叠页重复）。→ 33=0.13.11 修 0.13.10 翻页 400（根因：第一页是倒序、“更早”在 `cursor.next` 那边，0.13.10 误跟了 `previous`（往更新方向，空页/400）；现改存 `next`，实测 `next` 链直达首条；另翻页失败 toast 附服务端原文前 120 字，不再盲猜）。→ 34=0.13.12 修翻页后顺序错乱+最新记录丢失（根因有二：① `loadEarlier()` 用 `added++` 计数，把 `idle(succeeded)`/`agent-switched`/`system` 等不渲染的消息也算进去，多搬了底部最新视图到顶部，50 条里约 15 条不渲染，必错位；②搬运循环 `remove(start)+insert(base+i)` 在条数>1 时本就错位；现按 `childCount` 差值只搬实际新增、先收后插，同毫秒并列改先反转再稳定排序；真机 `ses_eeafe354` 两页实测：页内 `assistant/idle/user/agent-switched` 混排，不渲染占比约 30%）。→ 35=0.14.0 加本轮改动查看（`GET /api/session/:id/diff`，`FileDiff.Info{file,patch,additions,deletions,status}`，空即无改动；Agent 行下常驻按钮，进页/idle 刷新数字，点看文件列表+patch，长按复制全文）。→ 36=0.15.0 加跑完叫你（`await_/done_` 记 SharedPreferences；聊天页记/清+离页完成直接通知；进页按 `/api/session/active` 对账；列表页 15 秒轮询+`✅`/`⏳`前缀+点进清绿勾；`POST_NOTIFICATIONS` 权限；返回键销毁后靠列表兜底）。→ 37=0.15.1 修审批串单（根因：`checkPendingPerm()` 在无本会话单子时回退取列表第 0 条，把别的会话的审批弹到本页，回复时 `sid/rid` 对不上必 404；现只收本会话的单、无单时顺手收掉旧条子；回复 404 改为中性提示“这条审批已经没了”）。→ 38=0.15.2 修改动永远显示无改动（根因：`session.diff` 在本机 2.0.12 上所有会话所有轮都回空、无快照；现主力从聊天记录认 newest user turn 后的 edit/write/apply_patch 工具，`diff` 只做 patch 增强，无 patch 时只列文件并明示）。→ 39=0.16.0 加再试一次（顶栏 `↻ 重试`，仅失败后出现；`lastSentText` 复用 `send()` 重发，带附件只回填；无服务端 retry 接口，客户端重发等价）。
→ 40=0.17.0 加浏览器页（AI 代操作网页第1步：`BrowserActivity` 纯手动浏览，地址栏+后退/前进/刷新，`StayClient` 具名类留页内；`MainActivity` 底部加“🌐 浏览器”钮；`versionCode 44`；HTTP 桥下版再加）。
→ 41=0.18.0 加读桥（AI 代操作第2步：`BridgeServer` 手写 ServerSocket 只绑 `127.0.0.1:4098`，随浏览器页生死；`GET /browser/status|/browser/text`；evaluateJavascript 走 UI 线程+latch 同步；`versionCode 45`）。
→ 42=0.18.1 桥状态可见（`Listener` 具名回调：监听中/启动失败异常原文/收到的请求都显示到浏览器页状态行；Termux 侧看不见别家 logcat 与 socket 表，排障全靠这行；`versionCode 46`）。
→ 43=0.18.2 桥常驻进程（关页不断：静态 `live` + `attach/detachWeb/isBound`；重进页复用不断线；列表页“停桥”钮只在桥活时出现；`versionCode 47`）。
→ 44=0.19.0 加写桥（`POST /browser/open|/browser/eval{js}`，点/填/读走一个 JS 口；body 字符读+超时；截图按用户要求暂缓；`versionCode 48`）。
→ 45=0.19.1 浏览器页常驻（`singleTask` + 返回只退列表不销毁 + 底栏“✕ 关页”真关；重进不重载；`versionCode 49`）。
→ 46=0.19.2 修返回真销毁（返回按钮/系统返回误用 `CLEAR_TOP`，把浏览器页一起清掉；改 `REORDER_TO_FRONT` 只搬列表到前面；`versionCode 50`）。
→ 47=0.20.0 加思考深度开关 + 下拉初始值改为会话真实状态（V2 思考档位 = `Model.Ref.variant`：模型/Agent/思考三下拉进页读 `/api/session/:id` 的 `agent`+`model{providerID,id,variant}` 并选中真实项，不再用「默认（跟随会话）」；新增「思考:」下拉与 Agent 同行各半，档位在 `loadModels` 时从 `/api/model` 的 `variants[]` 全量建表（含收费），换模型重建并回落「默认」（守护 static `ModelSelectListener` + `lastVariantModelKey`），发送时把档位并进 `/api/session/:id/model` 请求；实测 `deepseek-v4.1-flash-free` 的 `low/high/max` 切 `high` 回 204、会话 `model.variant=high`。同时修新建会话模型写死 `fledge-alpha-free` 的坑——该模型已从 server 免费列表消失致静默失败，现改为动态取第一个 opencode 免费模型（`MainActivity.switchSessionModel` 先拉 `/api/model` 再切）；`versionCode 51`）。
→ 48=0.21.0 加表格/代码框等宽渲染 + 崩溃日志 + 推理实时显示（① `applyRichText` 把 ``` 代码块、字符框（U+2500–U+257F）、markdown 表格、ASCII 框套 `TypefaceSpan(monospace)`+浅底色，单 TextView 走 Spannable、流式每增量重建，含代码块的历史气泡加 `📋 复制代码`；② `CrashLogger.install()` 全局未捕获异常处理器写 `/sdcard/Download/opencode/crash-*.txt`，列表页按需显示 `🐞 查看崩溃日志`；③ `reasoning.delta` 以前被丢弃，现 `appendReasoning` 实时显示、6 行折叠可展开；另抓包证实 V2 已有 `session.tool.*` 事件，待后续替掉 3 秒轮询；`versionCode 52`）。
→ 49=0.21.1 修表格渲染（真机 0.21.0 实测：markdown 表格仍是原始 `| a | b |` 文本、中文表头对不齐；`📋 复制代码` 按钮跑到了气泡顶部）。① 纯等宽方案对中文表格无解（中文双宽/拉丁单宽非整数倍），改为 `hasMarkdownTable`→`splitSegments`→`addMarkdownTable` 渲成真 `TableLayout` 网格（表头灰底加粗、单元格描边、横滑、长按复制），普通段落仍等宽富文本；② `📋 复制代码` 挪到正文之后；`versionCode 53`）。
→ 50=0.21.2 渲染收尾（按用户反馈三项：表格压缩一屏宽 / 代码块去 ``` 引号 / 历史思考折叠）。① 表格去掉横滑改 `TableLayout` MATCH_PARENT + 单元格换行；② `Seg` 加 `CODE`，`splitSegments` 剥代码围栏与语言行，`addCodeBlock` 等宽浅底（超宽横滑保缩进），正文统一走 `renderTextSegments`；③ `reasoning` part 改 `addCollapsedReasoning` 默认折叠 6 行；`versionCode 54`）。
→ 51=0.21.3 修表格收缩（0.21.2 真机复现：表格被裁、既看不全又不能拖）。根因 `TableLayout` 默认列不可收缩（`mShrinkAllColumns=false`），去横滑后设 MATCH_PARENT 也不会压，只是被裁。加 `setShrinkAllColumns(true)` + `setStretchAllColumns(false)`、单元格 padding 收 6/4；`versionCode 55`）。
→ 52=0.21.4 表格改回可横滑（0.21.3「压缩到一屏宽」对多列表格太糟：列被压窄、文字乱换行；AI 常出超屏宽表、用户又无法拖看。现 `setShrinkAllColumns(false)` 保持列自然宽度 + 外套 `HorizontalScrollView`（开滚动条）可左右拖，`hsv.post` 判定真溢出时才在表下显示「← 表格较宽，可左右滑动查看 →」提示；`versionCode 56`）。
→ 53=0.21.5 加「复制全文」按钮（分段渲染后长按只得一段，用户反馈「复制 AI 回复每次只有一部分」；`renderMessage` 按 AI 消息拼全部 `text` part 原文——含 markdown 表格——挂底部「📋 复制全文」，跳过 `synthetic` 附件转储、用户消息不加；`versionCode 57`）。
→ 54=0.21.6 密码移出源码、仓库公开（原先真实密码硬编码在 `MainActivity` 与文档里，公开即等于公开本机服务密码；现 `loadServerPassword()` 读 `/sdcard/Download/opencode/server_password.txt` 首行、读不到回落占位符 `YOUR_SERVER_PASSWORD`，`SERVE_CMD` 同步用读到的值；§1 新增「复现所需环境」表，写明 Termux 需 F-Droid 版、OpenCode 必须 2.0.12 V2；`versionCode 58`）。
→ 55=0.21.7 修「AI 输出时锁死滚动」（用户真机反馈：回复流式刷新时无法上滑看别的内容）。根因 `scrollDown()` 在 `appendDelta`/`appendReasoning`/`setPartText`/`ensureBubble` 每次都被无条件调用 `fullScroll(FOCUS_DOWN)`，把视图抢回底部。现改为「贴底才跟随」：`stickToBottom` 由 `ScrollView.setOnScrollChangeListener → updateStick()` 维护（`isAtBottom()` 距底 ≤24dp），非贴底时 `scrollDown()` 不动作；滑回底部或点新加的右下角悬浮「⬇ 回到底部」按钮才恢复。新增 `scrollDownForce()` 用于自己发消息/首次进页；消息区改为 `FrameLayout` 承载 ScrollView + 悬浮按钮；`loadHistory()` 重拉时按 `firstRender` 区分（首次进页强制到底；用户上滑则复原原 `scrollY`）；`versionCode 59`）。
→ 56=0.21.8 桥加 token 鉴权（此前 4098 零鉴权：任意 App／任意网页一个简单 POST 就能驱动带登录态的 App 内浏览器）。三道闸：Host 限回环（防 DNS rebinding）、带 `Origin` 一律 403（堵网页 CSRF，含 App 自己 WebView 里的网页）、`X-Bridge-Token` 必须匹配本次起桥生成的随机 token（也收 `?token=`），否则 401。token 每次 `start()` 用 `SecureRandom` 重生成写 `/sdcard/Download/opencode/bridge_token.txt` 首行，停桥删文件；比较用 XOR 累计防时序。**不动 WebView cookie，用户登录态零影响**。AI 侧 `~/AGENTS.md` 已同步 token 读法；`versionCode 60`）。
→ 57=0.21.9 去掉忙时整包轮询 + 草稿保存（① 工具状态改事件驱动：实测 `session.tool.input.started/called/progress/success` 完整，`handleEvent` 直接维护 `runningTools`，`input.started` 的 `name` 用 `liveToolNames` 记住；**删掉 `pollToolStateOnce()`**——原每 3 秒拉 `/api/session/:id/message` 整包 50 条（含工具全量输出，长会话数 MB）只为读工具名；`startToolPoll`→`startBusyPoll` 只保留权限/提问小接口兜底。注意 `session.tool.input.ended` 早于 `called`，不是完成标志，完成只认 success/failed/error；② 草稿保存：`onPause` 写 `SharedPreferences(opencode_drafts)` 键 `d_<sessionID>`，进页 `restoreDraft()` 回填，`send()` 后清掉；`versionCode 61`）。
→ 58=0.21.10 修「看不到正在执行的工具」（0.21.9 事件驱动后真机反馈没看到齿轮）。根因：`date` 这类工具 started→success 仅约 160ms（实测抓包），横幅刚写上就被摘掉，一帧都没画出来；旧 3 秒轮询反而因采样+滞留显得更明显。现工具完成时把结果挂 `✅ 已完成 · <目标>`（失败 `❌ 工具失败`）**1.5 秒**再收（`lingerToolText` + `lingerHideTask`，新工具/新一发/完成对账都清），`refreshStatus` 取值 `runningTools` → `linger` 兜底；另列表页底部加灰色小字 `v<versionName>`，方便确认是否真装上；`versionCode 62`）。
→ 59=0.21.11 修「新会话也显示加载更早记录」+ 思考标题措辞（真机截图发现 5 条消息的新会话顶着翻页按钮：实测服务端第一页 `cursor.next` 永远非空，跟进回 0 条+next=null，所以旧判据恒真。现 `normCursor()` 归一 null/undefined，且只在取满 50 条时才显示按钮；空页/全重复页一律判定为已到最早。另折叠思考标题改按 `Layout.getLineCount()>maxLines` 判断是否真截断，短思考不再显示「点开看全部」；`versionCode 63`）。
→ 60=0.21.12 翻页按钮彻底收敛（0.21.11 之后真机：最老一页刚好 50 条时按钮仍顶着，点一下回 0 条才消失）。实测 `/message` 支持 `?limit=`，故整页取回后用 `?limit=1&cursor=…` 探针确认是否真有更早，回空即收起；`earlierProbeSeq` 防重拉后旧的探针结果乱改状态；网络异常按「有」保留入口；`versionCode 64`）。
→ 61=0.21.13 流式渲染节流（每个 delta 全文重建 Span+setText 是 O(n²)，长回复发热掉帧；现增量先入 buffer，UI 每 100ms 合并刷一次，滚动同步降频；在 text.ended/reasoning.ended/execution.succeeded|failed/abort 强制 flush，新建气泡首字立即刷，loadHistory/onDestroy 丢弃在途任务；`versionCode 65`）。
→ 63=0.21.15 修断线重连丢字/重复（根因：① SSE `setReadTimeout(0)` 无限等，死连接永不报错、横幅不出也不重连；② 重连只补 `busy` 不补正文；③ `text.delta` 按 messageID 定位，历史 `content[].id` 实测为空只能用 `mid#index`，两边键对不上 → 重拉后迟到增量另起 TextView 重复尾巴。现：SSE 读超时 60s（服务端 15s 一条 `: heartbeat`）→ 死连接必现异常走重连；重连 `pollSessionStatus(true)` 对活动会话 `loadHistory()` 补漏；`lastSseLineAt` 心跳时间戳 + `onResume` 超 25s 无字节则对账；`addPartView` 给最后 text 视图加 `mid` 别名、`addCollapsedReasoning(mid)` 登记 `ReasonBlock`，重拉后增量续写同一视图不再重复；`versionCode 67`）。
→ 64=0.22.0 深色模式（三态：跟随系统 / 浅色 / 深色）。新增 `Palette.java`：23 个语义色 + 浅/深两套值，三个 Activity 的 68 处写死颜色全部换掉（`ChatActivity` 59、`MainActivity` 5、`BrowserActivity` 4）；`Palette.apply()` 切框架主题（`Theme_Material[_Light]_NoActionBar`），让 AlertDialog / Spinner 弹层 / EditText / Button 跟着变，并处理窗口底色与状态栏图标明暗；列表页标题行右侧加切换钮（文案即当前档）+ `recreate()`；新增 static `RowAdapter` 给列表项显式文字色（`simple_list_item_1` 的颜色来自主题，深色下会看不清）；`BrowserActivity` 记 `themeGen`，`onResume` 发现变档就 `recreate()`（常驻页不重建会黑底浅控件，cookie 在磁盘不掉登录），并尽力把网页暗化（33+ `setAlgorithmicDarkeningAllowed` / 29–32 `setForceDark`）；`versionCode 68`）。
→ 65=0.22.1 修深色模式表格不可见（0.22.0 只替换了 `Color.parseColor`，漏掉直接写 int 的两处色值：表格单元格 `0xFFEEEEEE/0xFFFFFFFF`、行内代码 `BackgroundColorSpan(0xFFF2F2F2)`；深色下白底配浅字，整张表看着是空的。现改走 `Palette.rowBg()/surface()/codeBg()`；`versionCode 69`）。
→ 66=0.22.2 修「⬆ 加载更早记录」按钮永不出现（0.21.12 加 `?limit=1` 探针时误删了 `earlierCursor = nxt` 赋值，只剩「回空则清空」分支，游标恒 null；长会话超过 50 条就只剩后半段，看着像丢了历史。现 `loadHistory()` 先按「取满一页 && next 非空」设游标，再发探针做最后收敛；`versionCode 70`）。
→ 67=0.22.3 修状态栏压住顶栏（targetSdk 35 在 Android 15 强制 edge-to-edge，本项目纯代码布局从未处理 insets，聊天页标题被状态栏时间/图标遮挡——真机截图实证）。新增 `Edge.java`：`Edge.apply(root[, onImeOpen])` 把 `statusBars|displayCutout` 的 top、`navigationBars/ime` 取最大后的 bottom 加到原 padding 上，三个 Activity 各接一行；`ChatActivity` 的键盘滚动改用同一监听器（删掉旧的纯 IME 监听）；`MainActivity` 顶部 padding 24dp→8dp 交给 insets；API<30 直接跳过，未强制 edge-to-edge 的机型 inset 为 0 不会双重留白；`versionCode 71`）。
→ 68=0.22.4 修「失败原因被吞看起来像断线」（真机：发消息 4 秒就空响应，App 只显示「❌ 运行未成功：failed」）。根因：V2 的失败原因挂在 **assistant 消息对象**上（`error{type,message,status}`，实测 `provider.quota` = 免费额度 429），而 `renderV2Message` 构造的 v1 形态 `info` 只有 role/id，`extractErrorMsg(info)` 永远拿不到 → 历史只剩 outcome，没有原因。现：① assistant 分支把 `m.error` 复制进 `info`；② `errorHint()` 给 quota/invalid-output/network 补中文提示（换模型 / 重试）；③ idle 在已显示原因时不再重复「运行未成功」壳（`lastRunErrorShown`，用户新发言时复位）；④ `execution.failed` 的 toast 从 80 字提到 160 并附提示；`versionCode 72`）。
→ 73=0.22.5 工具输出可见（真机：聊天里工具只有一行状态行 `✅ shell [completed] · df -h`，AI 到底跑了什么、结果一个字都看不到，要核对得切 Termux。实测 `GET /api/session/:id/message` 的 `content[{type:"tool"}].state.content` 携带完整输出（`[{type:"text",text:"…"}` 数组，单条最大 12KB）。现 `addPartView()` tool 分支完成后渲染 `addToolOutput()`：工具行下等宽 + codeBg 折叠 3 行 + 「▸ 展开/点收起」切换 + 长按复制全文；只动历史渲染路径，流式/text/reasoning 零改动；`versionCode 73`）。
→ 74=0.22.6 前台 Service 兜底「跑完叫你」（旧机制只靠列表页 15 秒轮询 + 收尾通知，App 被系统杀死/冻结后没人监听，跑完用户不知道。新增顶层类 `WatchService.java`：前台 Service（`foregroundServiceType="dataSync"`，Android 14+ 强制，清单加 `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` 两权限），15 秒轮询 `GET /api/session/active`，`await_<sid>` 消失 → 复用 `MainActivity.markJustDone()+notifyDone()` 通知 → 清 await → 空闲自停（startForeground 参数作用域见 startForegroundCompat，前台通知走 IMPORTANCE_LOW 渠道 "watch"）。**只在 App 前台时机启动**：`MainActivity.markAwaiting()` 内接 `WatchService.ensureStarted()`（发消息/记等待必经）+ 列表页 `onResume` 补一次（易漏 0.21.15 类后台拒绝场景直接 try-catch 退回旧行为）；**后台绝不 startForegroundService**（Android 14+ 抛 ForegroundServiceStartNotAllowedException）。双通知防重：MainActivity 加 static `CLAIMED` 同步集合 + `claimDone(sid)`，`checkDoneOnce()` 与 Service 谁先 claim 谁出通知；进程死后集合丢失但 `await_` 已被清，`awaitingMap` 空判断兜底不会二次通知。`BASE_URL` 从 private 放宽为包级 static 供 Service 复用，`auth()` 本已包级直用。为 D8 约束：Service 为顶层类无匿名内部类（doc §3.1）；实测 Android 16 真机（versionCode 74）。
→ 75=0.22.7 WatchService 排障日志（真机反馈划掉 App 后跑完收不到通知；`WatchService.log()` 往 `/sdcard/Download/opencode/watch.log` 追加时间戳事件：ensure 起没起 / startForeground 成败 / 每轮轮询结果 / 通知 / onDestroy，便于对账断在哪一环；`versionCode 75`）。
→ 76=0.22.8 开放 openrouter 模型 + 模型搜索（0.22.7 之后模型仍只显示 opencode 免费，免费额度不够没法切。① `loadModels()` 改为「opencode 只留免费、其他 provider 全显示」，排序 opencode→其他、各 provider 内免费优先、再按 `modelID`，标签加 🆓/💳；② 模型行右侧加 🔍 搜索按钮，`AlertDialog` 输入框 + `ListView` 即时过滤（匹配模型名/提供方），点选同步 Spinner，发送与思考档位逻辑复用原下拉；`ModelSearchWatcher`/`ModelPickListener` 均 static 具名类守 D8；③ 清理上一轮误加的聊天页底栏「📦 安装更新」按钮（它挤压输入框、破坏原 UI；安装入口仍只在列表页）与 `installUpdate` 的 static 化回退；`versionCode 76`）。
→ 77=0.22.9 修「隔一会儿就连不上，必须重启 App」（用户反馈 OpenCode 升级后常见）。真机 + raw socket 实测：OpenCode 2.1.4 服务端空闲约 **6 秒**就静默 FIN 掉 keep-alive 连接，而 Android `HttpURLConnection` 连接池仍复用这条死连接，请求要卡满 8 秒读超时才报错；`SocketTimeoutException` 在请求已发出后不会自动重试，于是低频操作（列表刷新、15 秒轮询、发消息）几乎每次都失败，重启 App 清空连接池只是暂时恢复。修法：`MainActivity.auth()` 统一给所有短请求加 `Connection: close`（服务端回包也带 `Connection: close`，客户端不再入池），唯一例外是聊天页 SSE，`startSse()` 里 `auth()` 之后显式改回 `Connection: keep-alive` 保住长连接；`versionCode 77`）。
→ 78=0.22.10 修「Termux 被系统冻结/降频后，断线不显示、模型和 Agent 永久空白，必须重启 App」。根因两层：① `loadModels/loadAgents/loadSessionMeta/loadHistory` 失败一次就放弃且把 loaded 置 true，服务器恢复后也不会再拉；② 请求失败时界面仍显示「空闲」，用户不知道已断。现失败不置位、5 秒起指数退避自动重试（上限 30 秒），成功才应用会话模型/Agent（`applySessionMeta(force)` + 清旧占位）；任何请求失败显示「⚠️ 服务器暂时无响应，正在自动重试…」，SSE 断开超 10 秒也显示；`onResume` 超 25 秒无心跳直接 `sseConn.disconnect()` 立即重连并补拉缺失数据；列表页加载失败 3 秒 × 4 次自动重试；新增 `AppLog` 写 `/sdcard/Download/opencode/app.log`；`SERVE_CMD` 前加 `termux-wake-lock`。服务端侧仍需给 Termux 关电池优化/允许后台活动；`versionCode 78`）。

→ 79=0.22.11 修「已重连、AI 在输出，壳还显示断线」（真机反馈）。根因：`connTrouble` 只由四个数据请求成功时清，SSE 心跳/正文增量不清；`scheduleDataRetry()` 又只重试首次加载失败（`!xxxLoaded`），进过页后再刷新失败既不重试也没人清 → 横幅永久点亮，且优先级压过「正在写回复」。现 ① 加 `lastSseBeatAt` + `sseAliveNow()`（服务端 15 秒一条心跳，25 秒内有任意一行即视为服务器活着），`refreshStatus()` 遇活的 SSE 直接自愈掉 `connTrouble`；② SSE 读循环每读到一行就 `markServerOk()`；③ 断开统一走新 `noteSseDown()`（含服务端正常关流 EOF，以前既不标记也不报错、线程空转）；④ `forceDataRetry` 让刷新失败也真进重试队列（5s→30s 退避，成功即停）；`versionCode 79`）。
→ 80=0.23.0 UI 整理（`Palette` 加 `card()`/`cardBorder()` 卡片层级）：
  ① 会话列表：`RowView`/`SessionAdapter` 卡片化（标题 16sp 主色单行 + 次级行 12sp 灰「状态 · 时间 · 模型 · tokens/费用」，左 3dp 竖条区分刚完成/在等/普通），新增搜索框本地过滤（`SearchWatcher`/`applyFilter`，不额外发请求），`＋ 新建会话` 改整行主色大按钮、刷新收成标题行 `⟳`；
  ② 底部底栏收拢：只留 `🌐 浏览器` + `⚙ 连接/诊断` + 版本号，启动指令/复制指令/安装更新/停桥/崩溃日志折进可展开面板（`setDiagExpanded`），**列表加载失败自动展开**、有崩溃/桥在跑时 toggle 上外露提示；
  ③ 聊天页：模型/Agent/思考三行合并成一行可点参数摘要条（`paramChip` + 可折叠 `paramBox`，原 Spinner 实例与逻辑不变，新增 static `AgentSelectListener` 刷新摘要），`diffBtn` 由 44dp Button 改成 12sp 轻量文字条（无改动弱化色、有改动显示文件数与 +/−）。
  `versionCode 80`）。
→ 81=0.23.1 修 0.23.0 两处体验问题（用户反馈「底栏点开收不回去不明显」「列表看不到 token」）：
  ① 底部「连接/诊断」由内联折叠面板改为标准 `AlertDialog`（`showDiagDialog()`，固定「关闭」+ 点外部/返回可收；里面启动指令可选中、复制启动指令/安装更新/停桥/崩溃日志按钮，点安装/停桥/崩溃先 dismiss）；`refreshDiagLabel(failed)` 维护按钮外露提示与失败红字；
  ② 会话卡片次级行重排：第二行「状态 · 时间 · tokens · 费用」（最多 2 行，不再被长模型名挤成 `tokens 18…`），模型名下移第三行弱化；左侧竖条 46dp；
  ③ 顺带修：顶部刷新由 Button 改紧凑 TextView 40dp（原把「OpenCode 会话」挤成两行）；ListView 去掉 `drawSelectorOnTop` 灰块残留，按下反馈改 `RippleDrawable`；`setBusy` 加 alpha 反馈。`versionCode 81`）。
→ 82=0.24.0 UI 重设计 Phase 2：设计系统 + 聊天页视觉基准（纯 Java Views，零新依赖，业务逻辑零改动）：
   ① 新增 `Ui.java`（圆角/水波/hairline/图标按钮/药丸/ghost/medium 字重）与 19 个 `res/drawable/ic_*.xml` 矢量图标；`build-apk.sh` 加 `aapt2 link --java build/gen` 生成 R.java；
   ② `Palette` 按 OpenCode 桌面 tokens 重定色（中性黑白主色、新 tokens、`setMode`），旧语义方法名保留映射；
   ③ `ChatActivity` 全页视图重排：52dp 顶栏（返回+标题）、参数摘要/改动上下文栏、隐藏滚动条消息区 + 40dp 圆形回到底部、停靠输入区上方的权限/提问卡片、状态行、悬浮圆角 26dp 输入区（＋/输入/发送/独立停止）；消息渲染改用户右侧圆角气泡 + 助手全宽无气泡，代码块带语言标签与复制按钮、表格/思考块/轻量行内 Markdown 统一新样式；状态文案去 emoji；SSE/发送/审批/提问/草稿/翻页/流式节流逻辑未改。`versionCode 82`。
→ 83=0.24.0 UI 重设计 Phase 3a：首页 + 左侧抽屉 + 设置页（业务逻辑零改动）：
   ① `MainActivity` 顶栏重排（☰ + 「会话」+ 搜索/新建图标），可收起圆角搜索条，`statusView` 计数/空态占位，`RowView` 改扁平会话行（8dp 状态点 + 标题/meta/模型三行 + 行尾 ⋯ + hairline），列表按下反馈改 `RippleDrawable`；原主题/浏览器/诊断/启动指令收进左侧抽屉（遮罩 + 圆角面板、头部连接状态、刷新、设置/浏览器/连接诊断/主题/版本），`onBackPressed` 优先关抽屉，`themeGen` 跟随设置页改档重建；
   ② 新增 `SettingsActivity`（主题三态单选、连接/诊断、浏览器、服务器地址/读桥信息、安装更新、崩溃日志条件显示、版本）并在清单注册；`showDiagDialog/installUpdate/showCrashLog/copyToClipboard/appVersionName` 静态化复用；新增 `ic_theme.xml`（图标 20 个）。`versionCode 83`。
→ 84=0.24.1 修「主界面点不进会话」：0.24.0 行尾新增的 `moreBtn`（`ImageButton`）默认 `focusable=true`，`AbsListView.onTouchUp()` 因 `child.hasExplicitFocusable()` 为 true 跳过整行 `performClick`，点行无任何反应；现 `RowView` 里 `moreBtn.setFocusable(false)` 恢复 item click（`⋯` 菜单仍可点）。`versionCode 84`
→ 85=0.24.2 UI 重设计 Phase 3b：统一 `BrowserActivity` 外观（业务/常驻页/themeGen/读桥零改动）：
   ① 52dp 顶栏：44dp `ic_back` 返回首页 + 圆角描边地址胶囊（`ic_globe` + `urlBox` + `ic_chevron_right` 前往，键盘 `IME_ACTION_GO` 回车同效）+ `ic_refresh` 刷新 + `ic_more` 更多菜单（后退/前进/刷新/复制桥地址/关闭本页）；
   ② 桥状态行改 30dp 可点行：6dp 状态圆点（`updateBridgeDot()` 在跑绿/否则红）+ 12sp `textWeak` 单行状态，点开 `showBridgeInfo()` 查看地址/token 路径/请求头；
   ③ 底栏改 hairline + `canvasWeak` 底 4 个 44dp `Ui.ghostButton`（后退/前进/刷新/关页），去硬编码色和旧 emoji，全部走 `Palette` tokens + `Ui` 工厂。`versionCode 85`
→ 86=0.24.3 修「浏览器页按关页后整个壳关闭回桌面」：根因 `BrowserActivity` 是 `singleTask`，常自成一个 task，原关页只 `finish()` 把自己 task 收掉系统即回桌面（首页 task 与桥进程都还活着）；现 `closePage()` = `finish()` + `backToHome()`（`REORDER_TO_FRONT` 拉回首页），底栏「关页」与 ⋯ 菜单「关闭本页」共用，桥仍常驻。`versionCode 86`
→ 87=0.24.4 简化连接入口（用户在 Phase 4 回归中提出）：
   ① 断线时首页列表区直接显示断线卡片（标题「连不上 OpenCode 服务器」+ 错误一行 + 46dp「复制启动指令」主按钮 + 提示每 3 秒自动重试）；首页可见期间无限自动重试，连上自动收卡片直接进会话列表；
   ② 删除「连接/诊断」弹窗与抽屉入口、`diagToggle`/`refreshDiagLabel`；静态 `copyStartCommand()` 供卡片与设置页复用；
   ③ 抽屉直接摆出「安装更新」行；停桥/查看崩溃日志改条件抽屉行（桥在跑/有日志才显示）；设置页「连接/诊断」改「复制启动指令」；浏览器桥详情文案改「首页抽屉里的停桥」。`versionCode 87`。
→ 88=0.25.0 自定义 OpenAI 兼容模型供应商管理 + 模型选择按供应商分组折叠（详见 §3.7）：
   ① 抽屉新增「模型供应商」入口 → `ProvidersActivity`：自定义供应商增删改、Base URL + API Key、从 `/models` 自动获取模型并合并不少手动补充项、内置供应商搜索选择/连接/替换 Key/移除凭据；统一用 `Palette`/`Ui` 新风格，版本 88/0.25.0；
   ② `opencode.json` 的 `providers.<id>` 由 Termux 侧助手 `assets/opencode-provider-helper.py`（RUN_COMMAND 调用，支持 ping/list/upsert/delete，原子写+备份+权限 600、保留其他字段）修改；`TermuxHelper.java` 负责导出脚本、调用与结果轮询，首次未配置弹说明+复制安装命令+重新检测；
   ③ `ProvidersApi.java` 封装 2.2.5 的 `/api/integration`、`/api/credential`（只读元数据）、`/api/model`、`POST /api/location/reload` 与 `/models` 拉取；API Key 直存 OpenCode 凭据库，不经过 Termux 参数/脚本/opencode.json/公共存储/日志/界面回显，清单加 `RUN_COMMAND` 权限与 `<queries>`；
   ④ 聊天页模型选择框（点击 Spinner 或 🔍 均打开）改为按 providerID 分组折叠（组头 `▾/▸ pid（数量）`、默认只展开当前组、搜索跨组、不显示 baseURL、新供应商模型全显示），点选同步原 Spinner，发送/思考档位逻辑不变。`versionCode 88`。

→ 0.25.0 (ver 88) 开源整理（不增 versionCode，只改文档/许可）：2026-12-27 新增 `LICENSE`（MIT，Copyright (c) 2026 526248198-prog），替换 README 原「未附许可文件，默认保留所有权利」表述；`README.md` 重写至 0.25.0 现状（功能、兼容条件、Releases/building 安装方式、安全隐私、许可）；GitHub Release `v0.25.0` 附 `OpenCodeClient.apk`（调试签名，发布说明写明兼容条件与签名差异）；§2 目录结构补 LICENSE/README/TODO。

→ 62=0.21.14 正文链接可点（`applyRichText` 出口统一走 `setLinkifiedText`：Linkify WEB_URLS + 自定义 `UrlClickSpan` 打开 App 内浏览器，失败退回系统；`LinkMovementMethod` + 蓝字下划线；长按复制与点击同时触发的老问题用 `lastLongPressAt` 900ms 抑制；`BrowserActivity.onNewIntent` 支持常驻页二次导航；`versionCode 66`）。
- **环境**：`~/android-sdk`（platforms `android-33/35`、build-tools `34.0.4`）、`gradle` 仅备用（本项目不用）、JDK 21（`javac --release 17`）。

## 6. 已知缺口（V2 已核实，未排期）

> 2026-10-05 本机 `2.0.12` 实测（V1 缺口表已归档见 git 历史）。V2 下 `todo` 无端点、`session.created/updated/deleted` 未在 V2 事件流实测出现，`share` 未在 openapi 117 接口里出现。

| # | 缺口 | Server 证据 | App 现状 | 修法方向 |
|---|---|---|---|---|
| 1 | 发图片/文件附件 | `POST /api/session/:id/prompt` 的 `files[{uri,name}]`；服务端内联 base64 | 0.12.0 已做：`＋` 选图→压缩→`file://` 发送，历史占位显示 | ✅ 结项（V2 无 mime 字段，旧 `text/markdown` 坑消失） |
| 2 | Todo 进度显示 | V2 无 todo 端点（404，openapi 无） | 0.12.0 已隐藏：`refreshTodos()` 清空后缀 | ⛔ V2 侧无解，等上游加端点 |
| 3 | Agent 切换 | `GET /api/agent` → `data[]`（`build` 等，`mode=primary`） | 0.12.0 已做：Agent 下拉（发 id），发送前 switch | ✅ 结项 |
| 4 | 会话回滚 | V2 有三段式 revert（`stage/commit/clear`）+ `session.diff`/`context`，V1 单步语义已变；叠加上游 V1 revert 旧坑（#20955/#10287/#9811） | ⛔ 暂缓：手机上一键回滚可能静默毁代码，比没有按钮更危险 | 在 Termux 里勤 `git commit` 再让 AI 大改；先用 plan 模式审方案 |
| 5 | 费用/token 显示 | `Session.Info.cost/tokens`（列表+详情实测可见） | 0.12.0 已做：列表行 + 聊天标题显示 | ✅ 结项 |
| 6 | 分享会话 | openapi 117 接口里无 share（V1 有 `/session/:id/share`） | 无入口 | 低优，最后做 |
| 7 | 列表多端同步 | V2 事件流实测未见 `session.created/updated/deleted` | 列表页靠手动刷新 | 进页/返回时重拉即可 |

已确认非缺口（不用记）：权限审批、提问、重试/中断显示、停止、中止后对账均已覆盖（见 3.2）。

## 7. 约定（稳定性 > 简单 > 可维护 > 花哨）

1. 零第三方依赖（只用 Android SDK + `org.json`）；Java 不用 Kotlin；UI 用代码写不用 XML（减少 aapt 故障点）。
2. 一次只改一小步，每步在真机编译+安装实测通过再做下一步；修 bug 先在“测试会话”上验证，不动用户重要会话。
3. 新接口先查 V2 `openapi.json` + 本机实测，禁止按 V1 脑补；改名/删除等危险操作必须二次确认。
4. **改完代码必须同步更新本说明书**（见顶部强制条款），并 `versionCode +1`。
5. **0.24.0 UI 规范**：取色一律 `Palette` 新 tokens（`canvas/canvasWeak/codeBand/surfaceStrong/text/bodyText/textWeak/textTertiary/border/accent/onAccent/link/error/success`）；圆角/描边/水波/按钮一律走 `Ui` 工厂方法**每次新建 Drawable**（禁止共享可变 GradientDrawable）；1px 物理像素 hairline 用 `Ui.hairline()`；图标视觉 20–24dp 但 `ImageButton` 触控区 44–48dp；列表项最小高度而非固定高度以兼容字体放大；状态下沉到输入区上方，顶栏只留导航+标题；不引入 Compose/AndroidX/Gradle/第三方库，不动 `WatchService/BridgeServer/ChatActivity` 业务链路。
6. **不追上游新版本**：升级 OpenCode 前先过 §4.1 检查表；不要为了「用上新特性」升级，也不要把 server 能力的活挪回客户端做。

## 8. UI 重设计后续待办（0.24.x，新会话从这里续）

> 当前进度：Phase 1 方案 ✅、Phase 2 设计系统 + 聊天页 ✅（ver 82）、Phase 3a 首页 + 抽屉 + 设置页 ✅（ver 83）、0.24.1 修为行内按钮吞点击 ✅（ver 84）、Phase 3b 统一 `BrowserActivity` 外观 ✅（ver 85，0.24.2）、0.24.3 修关页回桌面 ✅（ver 86）、0.24.4 简化连接入口（断线卡片+抽屉「安装更新」+去诊断弹窗，用户提出）✅（ver 87）、0.25.0 自定义模型供应商管理 + 模型分组折叠 ✅（ver 88，见 §3.7；构建已通过，待真机安装复验 UI/RUN_COMMAND 全链路）。Phase 4 轻量回归进行中（读桥接口已验：status/text/open/eval 正常、无 token 401、带 Origin 403；浏览器页回归中，待真机复验 0.24.4 与 0.25.0）。另 2026-12-27 已做开源整理：新增 MIT `LICENSE`、`README.md` 重写至 0.25.0、发 GitHub Release `v0.25.0` 附 APK（不增 versionCode，见 §5 版本历史）。以下按顺序做，**每完成一个阶段编译一次、真机看效果、`versionCode +1`、同步本文件并推送**。

1. ~~**Phase 3b：统一 `BrowserActivity` 外观**~~ ✅（0.24.2，ver 85，见 §3.3）：
   - 52dp 顶栏（`ic_back` 返回首页 + 圆角地址胶囊 + 刷新 + 更多菜单）、30dp 可点桥状态行（圆点 + 12sp 状态，点开详情）、底栏 4 个 44dp `Ui.ghostButton`；常驻页/`themeGen`/读桥/`StayClient`/`onNewIntent` 逻辑零改动。
   - 清单版本号升到 85（versionName 可继续 `0.24.x`）。
2. **Phase 4：轻量回归**（不搭测试框架，真机手动过一遍）
   - 聊天页：打开会话、发送、流式、Markdown 表格/代码块/复制、翻页、草稿恢复。
   - 发送中：停止、排队发送（运行中再发一条）、权限审批、提问表单、失败重试。
   - 首页：点行进会话、长按改名/删除、行尾 ⋯ 菜单、搜索过滤与清空、空态、抽屉各入口、主题三态切换后各页重建与持久化。
   - 浏览器：打开页、地址栏跳转、后退/前进/刷新、读桥状态行、`/browser/status|text|open|eval` 走桥实测、关页不杀桥、停桥后状态恢复。
   - 回归发现的问题单独小版本修，不顺手重构其他模块。
3. **收尾**：全部通过后把本文件 §8 标成完成，确认 `AndroidManifest.xml` 版本、`DEVELOPER.md` 同步、工作区干净已推送。
