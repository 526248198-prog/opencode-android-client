# OpenCode Android 极简客户端

在 **同一台 Android 手机** 上操作 [OpenCode](https://opencode.ai) 的极简客户端：Termux 里跑 `opencode serve`，App 通过 `http://127.0.0.1:4097` 直连，只做「大按钮 + 会话列表 + 聊天」，防误触优先。

不是 OpenCode Web UI 的复刻，也不实现 Agent / 模型 / 工具系统——全部交给本机的 OpenCode Server（V2 API）。

> 当前版本 **0.25.0**（versionCode 88，完整版本历史见 [`DEVELOPER.md`](DEVELOPER.md) 第 5 节）。
> 许可：[MIT License](LICENSE)。

## 它做什么

- **会话列表**
  - 新建 / 改名 / 删除，搜索框本地过滤，显示每会话的 tokens 与费用
  - 「跑完叫你」：前台 Service 兜底轮询，App 切后台/被系统杀掉后仍会发通知；列表标记 `✅` / `⏳`
- **聊天页**
  - 流式正文（100ms 节流防发热、贴底才跟随滚动、可上滑回看、回到底部按钮）
  - 推理过程实时显示并折叠；工具状态实时行 + 历史工具输出（折叠 3 行，展开看全文，长按复制）
  - Markdown 表格（可横滑）、代码块（带语言标签和复制按钮）、行内格式、正文链接在 App 内浏览器打开
  - 权限审批卡片、提问表单、附件（图片压缩 / 文件）、停止、运行中继续发送（排队）、失败重试、本轮改动查看、草稿自动保存、历史记录翻页
  - 复制单段 / 一键复制整条 AI 回复
- **模型 / Agent / 思考深度**
  - 三个下拉进页即显示会话真实状态；思考档位来自 OpenCode `variants[]`
  - 模型选择按供应商分组折叠，支持搜索；`opencode` 只显示免费模型，其他已配置供应商全部显示
- **模型供应商管理（0.25.0）**
  - 一页管理自定义 OpenAI 兼容供应商（新增 / 编辑 / 删除、Base URL、API Key、从 `/models` 自动拉取模型并合并手动项）
  - 内置供应商：搜索选择、连接、替换 Key、移除凭据
  - 自定义供应商的 `providers.<id>` 经 Termux 助手脚本原子写入 `~/.config/opencode/opencode.json`（保留其他字段、自动备份 `opencode.json.bak`）；API Key 直接存入 OpenCode 凭据库，**不经过 Termux 参数 / 脚本 / 公共存储 / 日志 / 界面回显**
- **浏览器页 + 本机 HTTP 桥**
  - App 内浏览器（常驻页，不重载）+ 本机桥 `127.0.0.1:4098`，让 AI 代读/代点网页：`/browser/status|text|open|eval`
  - 三道安全闸：回环绑定 + 每次起桥随机 token（`X-Bridge-Token`）+ 带 `Origin` 请求一律 403
- **可靠性**
  - 短请求 `Connection: close`（避开 OpenCode 2.1.x 起的 6 秒 keep-alive 断开坑），SSE 断线自动重连并补漏
  - 崩溃日志（`/sdcard/Download/opencode/crash-*.txt`）一键查看；运行日志 `app.log`、看门狗日志 `watch.log`
- **外观与设置**
  - 0.24.x 新版 UI：首页 + 左侧抽屉、会话行、参数摘要栏、消息气泡、停靠卡片、悬浮输入区
  - 主题三态（跟随系统 / 浅色 / 深色），设置页集中管理；Android 15 edge-to-edge 已适配
- **工程**：纯 Android SDK 构建，**零第三方依赖**（只用 `HttpURLConnection` + `org.json`），Java 代码写 UI，无 Gradle

## 跑起来需要什么（兼容条件）

| 项 | 要求 |
|---|---|
| Android | 8.0+（minSdk 26，targetSdk 35） |
| Termux | **F-Droid 版**（Play 商店版已废弃） |
| OpenCode | **2.x（V2 API）**；本机锁定 2.2.5（2.1.4 / 2.0.12 也验证过）。V1（1.18.x）接口完全不同，**不兼容** |
| 服务地址 | 固定 `http://127.0.0.1:4097`，只连本机回环 |
| 服务器密码 | 读 `/sdcard/Download/opencode/server_password.txt` 第一行；读不到会先用占位符（连不上 401） |
| 供应商管理（可选） | Termux 需 `allow-external-apps = true` 并授予 `RUN_COMMAND`，App 内会引导复制配置命令 |
| 自行构建（可选） | `build-tools 34.0.4` + `platforms android-35`（编译）/ `android-33`（链接）+ JDK 21 |

> 说明：本项目是给「同一台手机上的 Termux + OpenCode」用的；电脑上的 OpenCode 或 V1 服务不能直接用。

## 安装与启动

### 方式一：下载现成 APK（推荐给普通用户）

到 [GitHub Releases](https://github.com/526248198-prog/opencode-android-client/releases/latest) 下载 `OpenCodeClient.apk`，用系统安装器安装。

- Release 里的 APK 用**调试签名**构建，适合直接侧载；Google Play / 应用商店不适用。
- 如果你之前自己编译安装过（签名不同），切换前先卸载旧版，否则系统会拒绝覆盖安装。
- 安装后首次打开：先确保 Termux 里服务已启动（见下）。

### 方式二：自己编译

```bash
# 1) 在 Termux 里起 OpenCode 服务（密码自己定）
termux-wake-lock
OPENCODE_SERVER_PASSWORD='你的密码' opencode serve --hostname 127.0.0.1 --port 4097 --print-logs

# 2) 让 App 读到密码（文件第一行就是密码）
mkdir -p /sdcard/Download/opencode
echo '你的密码' > /sdcard/Download/opencode/server_password.txt

# 3) 编译（不用 Gradle，零联网依赖）
cd app && bash build-apk.sh     # 产物 app/OpenCodeClient.apk

# 4) 安装
termux-open app/OpenCodeClient.apk
```

`build-apk.sh` 在缺少 `debug.keystore` 时会自动生成一个；如果想长期升级且不被签名拦住，请保留自己的 keystore（已被 `.gitignore` 排除，不会上传）。

App 内的「安装更新」按钮读取固定路径 `/sdcard/opencode伪安卓版/app/OpenCodeClient.apk`，只对原机方便；其他用户请用 `termux-open` 或系统安装器。

## 安全与隐私

- **仓库不含密码、keystore、APK 或日志**（见 `.gitignore`）；服务端密码只存在你的手机文件里，App 发送时用 HTTP Basic 鉴权。
- OpenCode 服务、浏览器桥都只绑定 `127.0.0.1`，不监听局域网。
- 脱离 OpenCode 时本 App 不做任何联网请求，无统计、无广告、无遥测。
- 仓库在公开前已检查过提交历史不含真实密码。

## 文档

- **改代码前必读 [`DEVELOPER.md`](DEVELOPER.md)** —— 完整代码地图、V2 API 表、SSE 事件、构建坑（D8 / aapt2 / TableLayout / edge-to-edge）、版本历史，以及「改代码必须同步改文档」的强制条款。
- 剩余待修项见 [`TODO.md`](TODO.md)。

## 状态与限制

个人项目，按「能跑 > 稳定 > 简单 > 可维护」推进；接口随 OpenCode 2.x 演进，遇到上游改动请以 `openapi.json` + 本机实测为准。

- 只支持 OpenCode **2.x V2 API**，上游大改版可能需要适配。
- V2 无待办（todo）端点，待办显示已隐藏。
- 同一台手机上 V2 服务建议固定 `4097` 端口；与 V1（`4096`）可共存。
- 服务器跑在 Termux 里，系统省电策略可能冻结 Termux，建议按 `DEVELOPER.md` 做后台保活（`termux-wake-lock` + 关闭 Termux 电池优化）。

## 许可

本项目以 [MIT License](LICENSE) 开源，版权归 526248198-prog 所有（2026）。

你可以自由使用、修改、分发、商用，只需保留版权声明和许可声明。本项目与 OpenCode 官方无关；OpenCode 名称及相关权利归其作者所有。
