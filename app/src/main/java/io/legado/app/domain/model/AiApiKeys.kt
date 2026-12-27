package io.legado.app.domain.model

/**
 * 统一解析 AI 平台的多 Key 配置。用户可能从备忘录/聊天里整段粘贴：
 * 换行、空格、制表符、中英文逗号混在一起都要能拆成多个 Key；
 * 所有主流平台 Key 都不含空白，因此按空白/逗号切分是安全的。
 */
object AiApiKeys {
    private val separator = Regex("[,\\s，;；]+")

    fun parse(raw: String): List<String> =
        raw.split(separator)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    fun normalize(raw: String): String = parse(raw).joinToString("\n")
}
