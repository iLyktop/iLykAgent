# iLykAgent

> **把完整的 Linux 虚拟机、无头 Chromium 浏览器与 21 项全副武装工具塞进一台安卓手机——纯原生、免 Root、完全本地直连的移动端 AI Agent 工作站。**

[![Platform](https://img.shields.io/badge/Platform-Android%208%2B%20(arm64)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/iLyktop/iLykAgent/releases)
[![Tech](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](#三项目详细介绍)
[![Linux](https://img.shields.io/badge/Linux-Alpine%203.21%20%2B%20PRoot-0D597F?style=flat-square&logo=alpinelinux&logoColor=white)](#2-配置-linux-虚拟环境一键全副武装)
[![License](https://img.shields.io/badge/License-MIT-B83B4E?style=flat-square)](LICENSE)

- 🌐 **作者网站**：[https://www.iLyk.top](https://www.iLyk.top)
- 💻 **GitHub**：[@iLyktop](https://github.com/iLyktop)

---

## 一、项目简介与核心优点

**iLykAgent** 是一款开源的安卓本地 AI Agent 客户端。它不只是普通的大模型聊天软件，而是让 AI 真正拥有**手机本地的执行手脚**——可以在免 Root 的隔离虚拟项目空间里写代码、跑 Linux / Python / Node.js、操控内置无头浏览器上网与截图，全链路直连你自己的大模型 API。

### 为什么选择 iLykAgent？
- **纯原生体验，拒绝 WebView 兼容坑**：主界面基于 Kotlin + Jetpack Compose（Material 3）编写，流畅跟手、自带暖瓷浅色 / 曜石暗黑双主题，小屏与大屏设备都能舒适浏览。
- **开箱即用，安装包仅 ~16 MB**：APK 直接内置 **PRoot + BusyBox + Alpine Linux 3.21 (`aarch64`)** 底座，免 Root、无需额外安装 Termux，打开即自动完成 Linux 环境初始化。
- **0 MB 额外开销的内置无头浏览器**：直接驱动安卓原生 Chromium 内核，支持完整 JS/SPA 渲染、元素点击、填表提交、实时 PNG 截图，还能**一键拉到前台人工扫码/登录接管**。
- **全副武装 21 项 Agent 工具 + 无限步数模式**：完整支持 **Anthropic (`/messages`)、OpenAI 兼容 (`/chat/completions`)、Google Gemini** 原生流式 Tool Calling，支持自由开关工具分类与不限制调用步数。
- **100% 本地私密，配置一键备份**：所有 API Key、聊天记录、项目文件仅存在手机本地 SQLite 与沙箱目录，直连模型服务商不经过任何第三方中转，并支持 **JSON 一键导出/导入全部配置**。

---

## 二、快速开始（如何使用）

### 1. 下载安装 APK
直接前往本仓库的 [**Releases 页面**](https://github.com/iLyktop/iLykAgent/releases) 下载最新版本的安装包（例如 `iLykAgent-v2.1.0-arm64.apk`），传输到安卓手机（Android 8.0 及以上，64 位 `arm64-v8a` 设备）直接安装即可。

> 首次打开软件时，后台会自动在 1~2 秒内静默解压内置的 Alpine Linux 3.21 文件系统，并启动前台保活服务（切后台运行长任务不易被杀）。

### 2. 配置模型 API（支持 Anthropic / OpenAI / DeepSeek / Gemini / 各类中转站）
1. 打开 App，点击首页卡片 **「1. 添加模型 API」**（或打开左上角抽屉 → **「API」**）→ 点 **「+ 添加 API」**。
2. 可点击顶部快捷模板（**Anthropic / OpenAI / DeepSeek / Gemini**）一键填充接口地址，或自定义填写你的中转站 `Base URL` 与 `API Key`。
3. 点击 **「自动拉取」** 一键获取可用模型列表（或手动每行填一个模型名），点击 **保存配置**。
4. 回到聊天页底部模型条，点击选中支持 Tool Calling 的模型（推荐 Claude Sonnet/Haiku、GPT-4o/4.1、DeepSeek、Gemini 2.5 等）。

### 3. 配置 Linux 虚拟环境（一键全副武装）
1. 点击顶部栏的 **终端图标 (`>_`)**（或左侧抽屉 → **「Linux」**）打开 **Linux 虚拟环境 & 终端**。
2. **镜像源选择**：国内用户保持默认 **阿里云** 或切换为 **清华源（TUNA）**，海外用户可选 **官方源**。
3. 直接点击绿色按钮 **「🚀 一键全副武装（基础 CLI + Python3 + Node.js）」**，等待十几秒观察日志提示安装完成即可！
   - 也可以按需单独点击安装：**基础 CLI (`git`/`curl`/`wget`/`jq`/`ripgrep`/`sqlite`/`zip`/`tree`)**、**Python3 + pip**、**Node.js + npm**、**C/C++ 编译套件 (`build-base`/`cmake`)**。
4. 切换到 **「交互式终端」** 标签页，可以随时手动输入 `apk add ...`、`pip3 install ...`、`npm install ...` 或任意 Linux 命令。

### 4. 开始让 Agent 干活！
确认输入栏左下角 **机器人图标（Agent 模式）** 处于点亮状态，直接用自然语言下达任务即可，例如：
- *「用无头浏览器打开 https://www.iLyk.top ，总结网站内容并截图给我看」*
- *「在当前项目用 Python 写一个数据抓取与统计脚本，运行测试并把结果保存为 report.md」*
- *「新建一个带动画的番茄钟单页应用 index.html，写完后告诉我怎么预览」*

---

## 三、项目详细介绍

### 1. 系统架构
```text
iLykAgent (Android Native App - top.ilyk.iLykAgent)
├── UI 层 (Kotlin + Jetpack Compose Material 3)
│   ├── ChatScreen          # 流式对话、折叠思考链、实时工具卡片、内联截图/生图、高危审批卡片
│   ├── MarkdownView        # 原生 Markdown / 表格 / 深色代码块（复制 / 保存 / HTML 实时预览）
│   ├── DrawerContent       # 3×2 快捷入口、主题切换、可搜索历史对话
│   ├── WorkspaceDialogs    # 多 Project 虚拟工作区、文件浏览器、代码编辑器、图片灯箱
│   ├── LinuxDialog         # Alpine 状态面板、镜像源切换、一键装包日志、交互式终端
│   └── SettingsDialogs     # API 管理、角色系统提示词、Agent 工具箱、思考深度、识图/搜索、配置备份
├── Agent 编排层 (AgentEngine + ToolRegistry + AgentViewModel)
│   ├── 原生 OkHttp SSE 流式解析（OpenAI / Anthropic / Google 三协议统一）
│   ├── <think> / <thinking> 流式标签分离与计时 + 自动标题过滤思考标签
│   ├── 无限步数 / 自定义步数循环 + 高危命令人工弹窗审批机制
│   └── 识图代理（让纯文本模型也能“看图”）、联网预搜索、AI 生图与本地持久化缓存
└── 原生执行底座 (AgentForegroundService + SQLite)
    ├── LinuxRuntime        # 内置 Alpine 3.21 + PRoot + BusyBox，当前 Project 挂载为 /workspace
    ├── ProjectManager      # 严格路径隔离的多项目虚拟文件夹，聊天附件自动同步至 /workspace/uploads/
    ├── HeadlessBrowserEngine # 后台挂载的 Android Chromium WebView，支持交互与一键前台预览接管
    ├── WebSearchEngine     # Bing / DuckDuckGo / 自定义 SearXNG 检索与网页正文抓取
    └── LocalDatabase       # 纯本地 SQLite 存储 + 一键 JSON 导出/导入备份
```

### 2. 全副武装 21 项 Agent 工具一览
所有工具均可在 **Agent 工具箱设置** 中按分类自由开关：

| 分类 | 工具名称 | 功能说明 |
| :--- | :--- | :--- |
| **Linux 虚拟环境** | `bash`、`run_python`、`install_package` | 在当前项目 `/workspace` 内执行 Shell、直接运行 Python 3、通过 `apk`/`pip`/`npm` 装包 |
| **虚拟项目文件** | `list_dir`、`read_file`、`write_file`、`edit_file`、`delete_file`、`search_files`、`find_files` | 隔离在项目沙箱内的目录浏览、按行读取、局部精确 Diff 编辑、正则内容搜索与通配符找文件 |
| **无头 Chromium 浏览器** | `browser_open`、`browser_click`、`browser_type`、`browser_scroll`、`browser_eval`、`browser_extract`、`browser_screenshot`、`browser_back` | 完整渲染动态 JS 页面、自动生成交互元素编号 `[e1]`/`[e2]`、点击/输入/滚动/执行 JS/提取文本与链接/PNG 截图 |
| **联网与 HTTP** | `web_search`、`http_request` | Bing / DuckDuckGo / SearXNG 联网搜索，以及任意 GET/POST/PUT/DELETE 接口请求 |
| **任务规划** | `todo_write` | 复杂多步任务拆解与聊天页实时进度清单卡片 |

### 3. 特色亮点功能
- **无头浏览器人工接管**：AI 浏览网页遇到登录或人机验证时，点顶栏 **🌐 地球图标** 即可把后台浏览器拉到前台手动操作，完成后点「返回」，Cookie 与登录态自动保留，AI 继续执行。
- **虚拟项目空间 + 附件联动**：支持新建和切换多个独立 Project；对话上传的图片/文档/代码/CSV 会自动存入当前项目的 `/workspace/uploads/`，方便 AI 直接用 Python/Bash 读取分析。
- **生图直显与防过期缓存**：支持 OpenAI 兼容生图接口（如智谱 `CogView-3-Flash`、DALL-E 等），自动渲染 `https://` 与 Base64 图片并缓存到本地，防止临时签名链接过期裂图。
- **高危命令安全护栏**：默认开启高危命令确认（如 `rm -rf` 等操作会暂停并弹出「允许执行 / 拒绝」卡片）；可按需在工具箱中开关。
- **配置一键备份与迁移**：在 **设置 → 配置一键备份与恢复** 中，支持一键导出所有 API、角色、项目与设置（或含全部历史对话的完整备份）为 JSON，换机/重装一键导入恢复。

### 4. 从源码编译
环境要求：JDK 17+、Android SDK（`compileSdk = 35`）、Gradle 8.8+。
```bash
git clone https://github.com/iLyktop/iLykAgent.git
cd iLykAgent
# 在 local.properties 中配置 sdk.dir=/path/to/android-sdk
gradle assembleRelease
```
生成的安装包位于 `app/build/outputs/apk/release/app-release.apk`。

---

## 四、开源协议与作者

- 本项目基于 **MIT License** 开源，欢迎 Star、Issue 与 PR！
- 🌐 个人网站：[https://www.iLyk.top](https://www.iLyk.top)
- 💻 GitHub：[@iLyktop](https://github.com/iLyktop)
