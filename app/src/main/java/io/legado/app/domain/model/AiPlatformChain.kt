package io.legado.app.domain.model

import androidx.annotation.Keep

/**
 * 文本 AI 平台的轮换条目。只保存模型档案 id 与启用开关，顺序就是列表顺序，
 * 平台地址/密钥/模型仍由既有的 Provider / Model 档案维护，避免出现第二份配置真值。
 */
@Keep
data class AiPlatformChainEntry(
    val modelProfileId: String,
    val enabled: Boolean = true
)
