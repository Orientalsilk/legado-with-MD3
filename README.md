# Legado with MD3

<p align="left">
  <a href="https://github.com/HapeLee/legado-with-MD3">简体中文</a> ｜ 
  <a href="https://github.com/HapeLee/legado-with-MD3/blob/main/English.md">English</a>
</p>
<strong>Telegram 群组：</strong> <a href="https://t.me/+8dfq3TzJLSMzM2Q1" rel="nofollow">Legado with MD3修复</a></br>
## 📖 介绍

**Legado with MD3** 是基于开源项目 [阅读 (Legado)](https://github.com/gedoor/legado) 开发的 Material
Design 3 风格重构版本。

本项目在对 UI 进行重绘的基础上，加入了多项分支独有功能，并正在逐步从传统 View 迁移至 Jetpack Compose
框架，目标是提供更加现代、流畅且一致的阅读体验。

---

## ✨ 分支特性

相比于官方版本，本项目具有以下独有特性：

* **全新主题：** 全新 Material Design 3 设计界面，支持 **预测性返回手势** 与 **共享元素动画**。
* **阅读界面：** 更加个性化的阅读界面与菜单配置。
* **阅读记录：** 提供详尽的阅读记录，支持 **时间轴** 与 **章节维度** 统计。
* **体验增强：** 更健全的 **漫画阅读** 、 **有声书** 与 **发现** 等界面体验。
* **书架布局：** 更多的书架布局选择，针对 **平板端** 进行了专门的界面优化。
* **实用功能：** 新增书籍备注、智能伴生分组（自动归类已读/未读），支持**手柄**上下**翻页**。

---

## 🛠️ 核心功能

1. **多格式支持：** 支持本地 TXT、EPUB 阅读，智能扫描本地文件。
2. **高度自定义：** 切换字体、背景、行距、段距、加粗、简繁转换等。
3. **净化替换：** 强力去除广告，替换正文内容。
4. **翻页模式：** 覆盖、仿真、滑动、滚动等多种模式随心切换。
5. **完全开源：** 无广告，持续迭代优化。

---

## 🚀 相比原版 (HapeLee/legado-with-MD3) 的修复与优化

基于上游 [HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3) 源码，本分支额外完成了多项稳定性修复、性能调优、Material 3 纸墨界面打磨与 AI 体验改进：

### 1. Bug 修复与稳定性加固
* **日期天数计算修正**（`StringUtils.kt`）：修复 `dateConvert` 将小时数误除以 `60` 导致 24~59 小时前被误判为“今天”的逻辑错误（改为除以 `HOUR_OF_DAY`）。
* **协程取消异常保护**（`ReadBook.kt`、`Restore.kt`）：在阅读正文加载、阅读会话保存及配置恢复的 `catch (e: Exception)` 中显式重抛 `CancellationException`，避免切章/取消任务时吞掉取消信号并误报错误日志。
* **阅读锚点「回到阅读位置」回到章首修复**（`ReadBook.kt`）：修复 `saveCurrentBookProgress` 读取异步滞后的 `book.durChapterPos` 导致回到阅读位置退回章首的问题，改为读取实时内存进度并在朗读跟随时对齐 `BaseReadAloudService` 实际朗读位置与跟随状态。
* **并发竞态与内存/句柄泄漏修复**：
  * `BookCover.kt`：将无界非线程安全 `randomDrawableCache` 改为加锁的有界 `LruCache<String, Drawable>(32)`，防止并发 `ConcurrentModificationException` 与封面驻留内存泄漏。
  * `BookController.kt`：移除 Web 服务 `getImg` 中共享可变字段消除并发请求不同书籍图片时的数据竞态，并对 `defaultCoverCache`（`WeakHashMap`）加同步保护。
  * `BackstageWebView.kt`：在 `destroy()` 中补充 `mHandler.removeCallbacksAndMessages(null)`，防止 WebView 销毁后延迟回调继续执行。
  * `ZipUtils.kt`：`getFilesPath` 改用 `ZipFile(zipFile).use { ... }`，确保异常时也能释放文件描述符。
  * `LogUtils.kt`：将共享非线程安全 `SimpleDateFormat` 改为有界 `LruCache + ThreadLocal` 缓存。
* **进度计算除零防护**（`ExportBookService.kt`）：为分卷导出进度累加增加 `scope.isNotEmpty()` 与 `epubList.isNotEmpty() && total > 0` 守卫，避免出现 `NaN`/`Infinity`。
* **SAF 外部文件空指针防护与背景图回收**（`UriExtensions.kt`、`AppContainerBackground.kt`）：移除 `openFileDescriptor(...)!!` 强解包避免空指针闪退，并在 `.9.png` 校验失败时及时回收 `Bitmap`。
* **云端 TTS 页面释放系统 TTS 连接**（`CloudTtsViewModel.kt`）：补齐 `onCleared()`，退出云端 TTS 配置页时主动关闭 `TextToSpeech` 服务连接，避免连接与回调泄漏。

### 2. 核心性能优化
* **正则预编译与有界缓存**（`ContentHelp.kt`、`LocalBookSemanticHtml.kt`、`AnalyzeByRegex.kt`、`BookExtensions.kt`、`TitleStyleParser.kt`、`ContentProcessor.kt`）：
  * 将章节段落重排（含段落循环内）14 处内联 `.toRegex()` 与 EPUB CSS 解析 6 处 `Regex` 提升为静态常量，并将 `\n` 正则切分替换为 `split('\n')`。
  * 为书源正则提取、标签高亮/自动分组、标题分段与去重标题正则增加线程安全 `LruCache`，并消除 `AnalyzeByRegex.getElements` 先 `find` 再 `findAll` 的双重全文扫描。
* **消除数据库 N+1 查询**：
  * `BookDomainRepositoryImpl.kt`、`BookshelfAutoGroupRepository.kt`：改用 `bookDao.getBooksByUrls` 按 500 条分片批量 `IN` 查询，书架分组名改用内存位掩码匹配替代逐本 SQL。
  * `ReadAloudVoiceDao.kt` / `HttpTtsRepository.kt`、`BookSourceDao.kt` / `SearchRepository.kt`：分别新增 `deleteHttpVoicesByIds` 与 `getBookSourceParts` 批量 `IN` 操作，按 500 条分片替代循环单条删查。
* **主线程阻塞缓解**（`LocalConfig.kt`）：为 `password`、`lastBackup`、`privacyPolicyOk` 增加 `@Volatile` 内存缓存，首读后直接命中内存，避免反复在主线程 `runBlocking` 等待 DataStore。
* **HTTP TTS 超时快失败修复**（`HttpTtsAudioSynthesizer.kt`、`HttpReadAloudService.kt`）：将 HTTP TTS 读超时从 5 分钟/总超时 10 分钟缩短至 **20 秒 / 45 秒**，并将超时连续重试上限从 6 次降至 3 次，解决试听长期空转与转发器挂起时朗读卡死 0% 的问题。
* **听书后台省电降频与列表解析缓存**（`HttpReadAloudService.kt`、`MarkingSheet.kt`）：听书进度轮询由固定 40ms 优化为亮屏 100ms / 息屏 500ms 显著降低唤醒耗电；笔记样式反序列化增加 `LruCache(64)` 缓存。
* **Compose UI 与列表流畅度**：
  * `MangaZoomableImageSource.kt`、`DownloadSheet.kt`、`ReaderAudioDownloadSheet.kt`、`ReaderBookSheet.kt`、`GroupManageSheet.kt`、`HtmlContent.kt`：将残余 `collectAsState()` 统一迁移为 `collectAsStateWithLifecycle()`，避免后台继续收集 Flow。
  * `SearchContentScreen.kt`、`ChangeChapterSourceSheet.kt`、`ThemeConfigScreen.kt`、`CrashLogSheet.kt`、`VideoPlayerScreen.kt`、`ImportBookScreen.kt`、`RemoteBookScreen.kt`、`AppCouiTabRow.kt`：补齐 `LazyColumn`/`LazyRow` 稳定唯一 `key` 及 `scrollToItem` 索引边界校验。
  * `AiChatScreen.kt` & `StringUtils.kt`：通过 `ThreadLocal<SimpleDateFormat>` 缓存避免列表渲染与高频工具调用时重复分配格式化器。

### 3. AI 提示词与防呆体验优化
* **默认提示词精修**（`values-zh-rCN/strings.xml`、`values/strings.xml`）：
  * **对话 (`ai_prompt_default_chat`)**：细化为严谨、简洁的阅读与通用助手约束，要求基于上下文回答、不捏造情节。
  * **章节翻译 (`ai_prompt_default_translate`)**：消除“仅输出译文”与词典映射格式之间的冲突，明确保留空行与段落结构，并补充防正文提示词注入约束。
  * **章节总结 (`ai_prompt_default_summary`)**：补充防剧透、条理化输出与防注入约束。
  * **多角色朗读分析 (`ai_prompt_default_analyze_speech`)**：明确每个字与标点不增删、不改写，降低对齐失败率。
  * **人物识别 (`ai_prompt_default_identify_characters`)**：修复 `role` 枚举末尾悬空竖线（`female_supporting|` → `female_supporting|""`）。
* **提示词编辑防呆提示**（`AiPromptConfigScreen.kt`）：编辑翻译或 JSON 结构化任务提示词时，在输入框下方展示格式约束提示，降低误改导致解析失败的概率。
* **云端角色音色失败同池自动替换**（`HttpReadAloudService.kt`、`CastVoicePicker.kt`、`SystemTtsFileSynthesizer.kt`）：多角色朗读期间若某个云端音色（含 Legado 云 TTS、HTTP TTS 及 MultiTTS 中 `isNetworkConnectionRequired = true` 的云音色）合成失败，自动从该角色所属声音池中挑选可用备选音色并按新音色独立缓存 Key 重试（离线音色永不自动替换）；同样支持**旁白（narrator）**回退，且仅做会话级临时替补（不改写用户原配置）；每 2 分钟自动探测原默认音色是否恢复，恢复后即自动切回原音色，同时将 `ExoPlayer` 卡死缓冲检测超时从默认 10 分钟缩短至 30 秒。


### 4. 应用 UI 主题精简与纸墨界面打磨
* **单一 Material 3 外观**：应用界面固定使用 Material 3 + 中性色板，保留「跟随系统 / 浅色 / 深色」与纯黑开关；移除 12 套彩色预设、动态/自定义取色、透明主题及对应配色文件。
* **移除主题包与深度个性化入口**：删除自定义主题页、主题管理（主题包）页、应用背景图/大容器/项目背景图、毛玻璃/模糊、卡片圆角描边、分割线等设置入口及相关路由；旧配置值自动回落到默认 Material 外观，不清空用户的听书、字体、护眼、书架等其它设置。
* **保留阅读与基础设置**：阅读页的纸张配色、字体排版、字号等阅读主题不受影响；主题设置页继续保留字体设置、字体缩放、应用图标、导航/文字动画、主界面导航、状态栏、底栏、平板/多栏、书详情、护眼模式等非配色功能。
* **纸墨色板与层级统一**：细化中性色板、字体层级、卡片表面与设置项留白；同类设置项合并进柔和圆角容器并移除组内冗余描边，减少视觉碎片。
* **朗读控制面板可读性修复**：朗读控制面板改为实色高不透明度背景，播控按钮居中均匀排布，修复底部「朗读语速」与按钮栏重叠/说明文字截断；朗读设置弹层顶部留白，避免首项被裁切；标题区分「朗读控制」与「朗读设置」。
* **阅读与书架细节**：弱化正文角色标签的存在感，降低对阅读视线的干扰；无封面书籍移除中间大书签图标，限制书名行数并为右上角章节数角标预留安全区。

### 5. AI 多平台轮换与多 Key 管理
* **文本 AI 自动平台轮换**（`PlatformFailoverAiTextGateway.kt`、`AiPlatformChainStore.kt`）：按平台（Provider）顺序配置文本 AI 轮换链，当前模型失败后自动切换下一个已启用平台；所有平台失败时保留主平台原始报错；流式请求一旦输出正文、工具调用或推理内容后不再切换平台，避免半截内容拼接；不同 Provider 下相同模型 ID 可正常参与降级；连接测试直达当前模型，不经过平台轮换。
* **平台卡片式配置**（`AiConfigScreen.kt`、`AiConfigViewModel.kt`）：按 Provider 分组展示轮换卡片（当前模型、独立配置、Key 数量、启用开关、上移/下移/测试/改模型/编辑/删除），并过滤 TTS、语音、嵌入、重排、图像、视频等非聊天模型，避免把语音模型列为文本平台。
* **常用平台预设**：新增硅基流动、阿里云百炼、智谱 GLM、Google Gemini（OpenAI 兼容端点）、Groq、OpenRouter、xAI Grok、月之暗面 Kimi 等常用聊天平台预设，并为 DeepSeek、OpenAI、Anthropic、Xiaomi MiMo 提供快捷添加；添加常用平台时只需填写 API Key，自动创建平台与模型并加入轮换链。
* **多 Key 健壮解析与逐行编辑**（`AiApiKeys.kt`、`AiProviderEditScreen.kt`）：统一按换行、空格、中英文逗号/分号拆分、去重并规范化 Key；Provider 编辑页每行一个 Key、独立输入框，增删改实时保存，关闭弹窗/丢失焦点时不再丢掉备用 Key；文本与图像请求统一使用该解析。
* **图像请求多 Key 轮换**（`AiImageRepository.kt`）：调用图像接口遇到 401/403/429 时自动切换下一个 Key 重试，并统一抛出 `AiHttpException` 便于诊断。

---

## 从源码构建

使用 JDK 21，在 `local.properties` 配置 `sdk.dir` 或设置 `ANDROID_HOME`，安装 Android 36、37.0、37.1 平台后直接运行 Gradle 即可，无需额外初始化子模块或构建第三方 UI 组件。GitHub 的验证、Release 和手动 APK 工作流会自动安装所需 Android SDK 平台。

## ❤️ 致谢

感谢以下优秀开源项目提供的灵感与技术支持：

* [gedoor/legado](https://github.com/gedoor/legado) (这个项目最吊的老爹)
* [Luoyacheng/legado](https://github.com/Luoyacheng/legado) (提供了更多的扩展功能)
* [rimvoid/legado](https://github.com/rimvoid/legado) (提供了更多的扩展功能)
* [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (适用于 Compose Multiplatform 的可自定义 Liquid Glass 特效库)
* [komikku-app/komikku](https://github.com/komikku-app/komikku) (提供了界面灵感与漫画相关实现参考)
* [FoedusProgramme/Gramophone](https://github.com/FoedusProgramme/Gramophone) (提供了界面灵感)
* [jordond/MaterialKolor](https://github.com/jordond/MaterialKolor) (基于 Jetpack Compose
  优秀的取色实现)
* [Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable) (基于 Jetpack Compose
  优秀的拖动排序实现)
* 以及更多开源项目...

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
3. 为提升软件稳定性与兼容性，本软件可能集成第三方统计或崩溃分析服务（如 Firebase Crashlytics
   等），用于收集匿名化的崩溃日志、性能信息及基础设备信息。
4. 部分网络、存储或同步权限，仅用于实现用户主动启用的本地备份、WebDAV 同步或跨设备数据同步等功能。

### 五、知识产权保护

1. 开发者尊重并保护知识产权权利人的合法权益，并反对任何侵犯著作权、商标权或其他合法权益的行为。
2. 用户应确保其使用本软件获取、处理或访问相关内容的行为符合适用法律法规及权利要求。
3. 若权利人认为某些第三方规则存在涉嫌侵权情形，可依法向相关内容实际托管方主张权利。
4. 权利人亦可向开发者提交包含身份证明、权属证明、具体规则信息及相关说明的有效通知。开发者将在合理技术能力范围内，对涉嫌违规规则采取必要处理措施。

