package io.legado.app.data.repository.ai

import android.content.SharedPreferences
import io.legado.app.domain.model.AiPlatformChainEntry
import io.legado.app.utils.GSON
import splitties.init.appCtx
import com.google.gson.reflect.TypeToken

/**
 * 平台轮换顺序与启停的轻量持久化。顺序是列表顺序；配置本体仍在 Room 的 AI 档案里。
 * 单独用一份小偏好文件，避免为一张只有顺序的队列表升级数据库版本。
 */
class AiPlatformChainStore(
    private val prefsProvider: () -> SharedPreferences = {
        appCtx.getSharedPreferences("ai_platform_chain", android.content.Context.MODE_PRIVATE)
    }
) {
    private val prefs by lazy { prefsProvider() }

    fun load(): List<AiPlatformChainEntry> {
        val raw = runCatching { prefs.getString(KEY_ENTRIES, null) }.getOrNull()
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<AiPlatformChainEntry>>() {}.type
            val parsed: List<AiPlatformChainEntry>? = GSON.fromJson(raw, type)
            parsed.orEmpty()
        }.getOrDefault(emptyList())
            .filter { it.modelProfileId.isNotBlank() }
            .distinctBy { it.modelProfileId }
    }

    fun save(entries: List<AiPlatformChainEntry>) {
        runCatching {
            prefs.edit()
                .putString(KEY_ENTRIES, GSON.toJson(entries))
                .apply()
        }
    }

    private companion object {
        const val KEY_ENTRIES = "entries_v1"
    }
}
