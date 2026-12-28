# 更新日志

## 2026-12

### 朗读与 MultiTTS 协同
- 接入 `MultiTtsSlaveProtocol`，在配合 [multitts-md3](https://github.com/Orientalsilk/multitts-md3) 时由 Legado 统一负责分句、角色分配、音色绑定、情绪、停顿与播放队列；两个项目保持独立，不强行绑定。
- 播放队列新增同角色台词合并（`mergeSameRoleCues`），覆盖实时朗读、HTTP 朗读与预下载链路。
- 优化 AI 角色分配：引入 `characterId` 身份锚定与证据优先策略，避免别名冲突时误建同名新角色或强行猜人。
- 优化云端角色/旁白音色失败同池会话级临时替补与恢复探测，离线音色保持不自动替换。
- 修复 `GuardedTtsAudioInputStream` 缓冲读取阻塞与 `MultiTtsSlaveProtocol` 文本偏移一致性。

### 界面与 AI 体验
- 收敛为单一 Material 3 中性色板纸墨界面，保留浅色/深色/纯黑、护眼模式与完整阅读页排版设置，精简多余主题包与动态取色入口。
- 完善文本 AI 多平台自动轮换链、常用平台预设及多 Key 解析/逐行编辑，图像接口支持 401/403/429 自动换 Key 重试。
- 精修默认 AI 提示词并补充编辑页格式防呆提示。

### 稳定性、性能与工程化
- 修复并发缓存竞态、文件句柄泄漏、协程取消异常吞没与进度计算除零风险。
- 消除多处数据库 N+1 查询，预编译高频正则，收紧 HTTP TTS 超时并降低听书后台轮询频率。
- 精简无用 UI 存根与旧工作流，统一 JDK 21 与 `arm64-v8a` 单架构打包；`testAppCoreDebugUnitTest`（3394 tests）与 `lintAppCoreDebug`（0 errors）全部通过。
