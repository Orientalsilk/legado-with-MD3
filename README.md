# Legado with MD3

<p align="left">
  <a href="https://github.com/Orientalsilk/legado-with-MD3">简体中文</a> ｜
  <a href="https://github.com/Orientalsilk/legado-with-MD3/blob/main/English.md">English</a> ｜
  <a href="https://github.com/Orientalsilk/legado-with-MD3/blob/main/CHANGELOG.md">更新日志</a>
</p>

<p align="left">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20%7C%20Material%203-006B6F?style=flat-square" alt="Jetpack Compose / Material 3">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-2E7D32?style=flat-square" alt="arm64-v8a">
  <a href="https://github.com/Orientalsilk/legado-with-MD3/releases"><img src="https://img.shields.io/github/v/release/Orientalsilk/legado-with-MD3?style=flat-square&label=release&color=6750A4" alt="Latest release"></a>
</p>

## 📖 简介

**Legado with MD3** 是一款基于 Jetpack Compose 与 Material Design 3 打造的开源本地/规则阅读器，支持 TXT、EPUB 等格式阅读、净化替换、书架分组、漫画阅读、有声书与 AI 多角色朗读。

项目聚焦**纸墨可读性、稳定性、AI 多平台容灾**以及**可控的多角色朗读体验**，并默认按 `arm64-v8a` 精简打包。

## 📸 界面预览

<p align="center"><sub>以下截图取自 Android 真机当前版本界面（已裁去手机顶部状态栏，浅色主题）；重点展示相对上游官方版的本 fork 增强：音色全局搜索、按平台 / 按角色标签筛选与分组折叠、AI 多平台轮换等。</sub></p>

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/legado-voice-picker-platform.jpg" alt="Legado 音色选择器：搜索、按平台标签与分组折叠" width="100%"><br>
      <sub><b>音色选择器 · 搜索 + 平台标签 + 折叠</b><br>全局搜索音色 / 平台 / 声音池 / ID；按平台分组显示数量，支持全部收起与分组折叠</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/legado-voice-picker-role.jpg" alt="Legado 音色选择器：按角色分组与平台标签筛选" width="100%"><br>
      <sub><b>音色选择器 · 按角色视图 + 标签筛选</b><br>按角色池分组，可用百度 / 小米 / 讯飞 / 字节等平台标签二次筛选，分组可单独折叠</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/legado-voice-picker-search.jpg" alt="Legado 音色全局搜索跨平台结果" width="100%"><br>
      <sub><b>音色全局搜索 · 跨平台分组结果</b><br>输入关键词直接跨引擎检索，结果按平台分组并支持折叠收起</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/legado-reading.jpg" alt="Legado 纸墨阅读页与正文角色胶囊" width="100%"><br>
      <sub><b>纸墨阅读 · 正文角色胶囊</b><br>护眼纸张、字体排版与说话人角色提示同屏呈现</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/legado-cast-pool.jpg" alt="Legado 角色声音池" width="100%"><br>
      <sub><b>角色声音池 · 分组管理</b><br>按年龄与角色类型分组绑定 MultiTTS 音色</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/legado-ai-settings.jpg" alt="Legado AI 设置多平台轮换" width="100%"><br>
      <sub><b>AI 多平台轮换 · 多 Key</b><br>主用 / 备用降级链与 Key 自动轮换配置</sub>
    </td>
  </tr>
</table>

## ✨ 核心特色

### 1. 克制统一的 Material 3 纸墨界面
- 固定 Material 3 中性色板，提供「跟随系统 / 浅色 / 深色」、纯黑开关与护眼模式，阅读页纸张配色、字体、字号与排版完整保留。
- 精简了彩色预设、动态取色、透明/毛玻璃与主题包等冗余入口，设置项收拢进柔和圆角容器，视觉层级更清晰。
- 支持预测性返回手势、共享元素动画、平板多栏适配、时间轴与章节维度阅读记录、智能伴生分组与手柄翻页。

<p align="center">
  <img src="docs/screenshots/legado-settings.jpg" alt="Legado MD3 设置页" width="32%"><br>
  <sub><b>克制统一的设置页</b> · 常用入口收拢进柔和圆角容器</sub>
</p>

### 2. AI 多平台自动轮换与多 Key 管理
- **文本 AI 平台轮换链**：按 Provider 顺序配置降级链，当前模型失败后自动切换下一个已启用平台；流式输出已开始时不再切换，避免半截拼接。
- **常用平台预设**：内置硅基流动、阿里云百炼、智谱 GLM、Google Gemini（OpenAI 兼容端点）、Groq、OpenRouter、xAI Grok、Kimi、DeepSeek、OpenAI、Anthropic、Xiaomi MiMo 等快捷入口。
- **多 Key 容灾**：统一拆分、去重与逐行编辑 API Key；图像请求遇到 401/403/429 自动切换下一个 Key 重试。
- **提示词精修与防呆**：优化对话、翻译、总结、人物识别与多角色朗读分析默认提示词，补充防注入与格式约束提示。

### 3. 可控的多角色朗读
- 支持分句、说话人归属、AI 角色分配、音色绑定、情绪与停顿编排，并提供统一的播放队列与同角色台词合并（`mergeSameRoleCues`）。
- AI 角色分配采用身份锚定（`characterId`）与证据优先策略，避免别名冲突时误建同名新角色或强行猜人。
- **云端音色失败同池替补**：多角色朗读中若云端音色（含 HTTP TTS、云 TTS 及需要网络的 MultiTTS 云音色）合成失败，会话内自动从同音色池临时挑选备选音色重试（离线音色不自动替换），每 2 分钟自动探测原音色是否恢复并切回。
- 朗读控制面板与设置弹层排版清晰，播放状态轮询亮屏 100ms / 息屏 500ms 降频省电，`ExoPlayer` 卡死缓冲超时缩短至 30 秒。
- **音色选择器与平台分组统一（`v3.26.31`）**：支持全局搜索（音色名、引擎、平台、声音池与 ID），拆分为「按平台 / 按角色」视图切换与对应筛选芯片两行；与 `multitts-md3` 共享 `VoicePlatformResolver` 单一 `PlatformSpec` 表与契约测试，修复未映射引擎分组 key 碰撞、别名双重前缀、多池截断、展开/折叠状态闪烁与 `narrator` 显示；统一 `ReadAloudCastSheet` / `CastRoleEditing` 候选映射并保持空 `group`（如「默认（跟随全局）」）无分组头；正文测量期精确剥离 `<<角色名（声音池）>>` 标记不外露。

### 4. 独立可用，也支持与 MultiTTS 协同
**Legado with MD3** 与 [multitts-md3](https://github.com/Orientalsilk/multitts-md3) 是**两个完全独立的项目，彼此非强行绑定**：
- 你可以单独使用 Legado 配合系统 TTS、HTTP TTS 或任意云端/离线引擎。
- 也可以单独使用 MultiTTS 的完整独立模式（追书、对话归属、角色分析与后处理功能均保留）。

当你同时安装并选择 MultiTTS 时，两者会通过可选的 `MultiTtsSlaveProtocol` / `CallerProtocol` 协议协同工作：
- **明确分工（导演 + 发声引擎）**：Legado 负责分句、说话人归属、AI 角色分配、音色绑定、情绪、停顿与播放队列；MultiTTS 在从属模式下只按指令发声，跳过自身追书、角色分析与后处理。
- **不叠两层处理**：从属模式下 MultiTTS 关闭自身的标点韵律、自动响度、淡入淡出与额外停顿倍率，听感节奏和音量完全由 Legado 统一掌控。
- **短句情绪不串味**：情绪、风格、角色类型与表演指令均纳入缓存键，短句也不会丢语义，同角色不同情绪彼此独立缓存。
- **失败静默可诊断**：从属模式合成失败只写入诊断日志，不向宿主弹 Toast 打断阅读。

### 5. 常规阅读与稳定性加固
- 支持本地 TXT / EPUB 阅读、净化替换、多种翻页模式（覆盖、仿真、滑动、滚动）与本地/WebDAV 备份同步。
- 强化协程取消语义、并发缓存与文件句柄释放，消除多处数据库 N+1 查询并预编译高频正则。
- HTTP TTS 读超时 / 总超时收紧至 20 秒 / 45 秒，重试上限 3 次，避免试听或朗读长时间卡死。

## 🛠️ 从源码构建

1. 安装 **JDK 21**。
2. 在 `local.properties` 配置 `sdk.dir`（或设置 `ANDROID_HOME`），安装 Android 36 / 37.0 / 37.1 平台。
3. 直接运行 Gradle 构建即可，无需初始化子模块或额外构建第三方 UI 组件。GitHub Actions 验证与 Release 工作流会自动安装所需 SDK 平台并仅打包 `arm64-v8a`。

> **升级与签名说明**：本 fork 应用内更新指向 `Orientalsilk/legado-with-MD3` Releases（语义化 Tag 如 `v3.26.31`，资产名形如 `legado-<version>-core-arm64-v8a.apk`）。因个人正式签名与上游 `HapeLee/legado-with-MD3` 不同，首次切换请先备份书架与配置再卸载重装；后续版本可直接在应用内覆盖升级。

## ❤️ 致谢

感谢以下开源项目：

* [gedoor/legado](https://github.com/gedoor/legado)
* [HapeLee/legado-with-MD3（原 MD3 重构版本作者，谨致谢意）](https://github.com/HapeLee/legado-with-MD3)
* [Luoyacheng/legado](https://github.com/Luoyacheng/legado)
* [rimvoid/legado](https://github.com/rimvoid/legado)
* [komikku-app/komikku](https://github.com/komikku-app/komikku)
* [FoedusProgramme/Gramophone](https://github.com/FoedusProgramme/Gramophone)
* [Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable)

## ⚠️ 用户协议与免责声明

> **【特别提示】**
> 在下载、安装或使用本软件前，请您务必仔细阅读并充分理解本协议及免责声明的全部内容。您一旦下载、安装或使用本软件，即视为已阅读、理解并同意接受本声明的全部内容。

### 一、软件性质说明

1. 本软件是一款用户可配置的本地化网页内容浏览工具，提供网页访问、内容解析、文本提取、阅读排版与数据管理等技术功能。
2. 本软件默认状态下不预置、不内置、不提供任何第三方网站内容、数据资源或解析规则。
3. 本软件开发者不提供任何内容运营、内容存储、内容发布或内容传播服务。
4. 用户可基于自身需求，自行配置或导入第三方规则，以实现对公开网页内容的个性化浏览与处理。

### 二、用户行为与规则说明

1. 用户可自行创建、编辑、导入或使用第三方分享的解析规则（以下简称"规则"）。
2. 相关规则仅用于定义网页内容的获取、提取与显示方式，其来源、合法性、准确性与适用性均由用户自行判断并承担责任。
3. 用户使用规则访问第三方网站时，相关网络请求由用户设备直接向目标网站发起并接收数据。本软件仅提供本地解析与展示能力，不对第三方网站内容进行修改、编辑或再分发。
4. 用户应遵守所在地法律法规、网络安全要求以及相关网站的服务协议与版权规范，不得利用本软件从事侵犯知识产权、非法传播、未授权数据获取、破坏网络服务或其他违法违规行为。

### 三、第三方内容与社区说明

1. 任何由第三方建立或维护的规则分享平台、论坛、交流群组、网站或其他社区，均属于独立运营的第三方平台，与本软件开发者无隶属关系。
2. 开发者不参与第三方规则、内容或社区的制作、发布、运营、维护与传播行为，亦不对相关内容承担主动审查义务。
3. 用户因使用第三方规则或访问第三方网站而产生的风险，包括但不限于版权纠纷、数据安全风险、网络访问风险或其他法律风险，应由相关行为主体依法承担相应责任。

### 四、隐私与数据说明

1. 本软件主要功能运行于用户本地设备，不设立用于提供网页内容服务的自有内容服务器。
2. 本软件不会主动收集、上传或存储用户的阅读内容、规则列表、浏览记录或其他个人隐私数据。
3. 为提升软件稳定性与兼容性，本软件可能集成第三方统计或崩溃分析服务（如 Firebase Crashlytics 等），用于收集匿名化的崩溃日志、性能信息及基础设备信息。
4. 部分网络、存储或同步权限，仅用于实现用户主动启用的本地备份、WebDAV 同步或跨设备数据同步等功能。

### 五、知识产权保护

1. 开发者尊重并保护知识产权权利人的合法权益，并反对任何侵犯著作权、商标权或其他合法权益的行为。
2. 用户应确保其使用本软件获取、处理或访问相关内容的行为符合适用法律法规及权利要求。
3. 若权利人认为某些第三方规则存在涉嫌侵权情形，可依法向相关内容实际托管方主张权利。
4. 权利人亦可向开发者提交包含身份证明、权属证明、具体规则信息及相关说明的有效通知。开发者将在合理技术能力范围内，对涉嫌违规规则采取必要处理措施。
