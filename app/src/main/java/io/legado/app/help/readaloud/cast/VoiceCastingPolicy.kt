package io.legado.app.help.readaloud.cast

import io.legado.app.data.appDb
import io.legado.app.data.entities.CastCharacter
import io.legado.app.data.entities.ReadAloudVoiceEntity
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.data.repository.toDomain

/**
 * 从 MultiTTS VoiceCastingPolicy 收敛出的通用选音策略：
 * - 男女主（核心角色）优先独占音色：池内还有未被其他核心角色占用的音色时，不重复分给第二个核心角色；
 * - 配角/龙套在池内按最少使用次数共享，音色被删除或全部失败时允许兜底；
 * - 不按具体书名、角色名生成规则，所有判断只基于角色档次与当前书的实际占用。
 */
object VoiceCastingPolicy {
    const val VERSION = "voice-casting-v2"

    private val coreRoles = setOf("male_lead", "female_lead")

    fun isCoreRole(role: String): Boolean = role in coreRoles

    fun pickCandidates(
        poolVoices: List<String>,
        usage: Map<String, Int>,
        core: Boolean,
        otherCoreVoiceIds: Set<String>,
    ): List<String> {
        if (poolVoices.isEmpty()) return emptyList()
        val available = if (core) {
            poolVoices.filterNot { it in otherCoreVoiceIds }.ifEmpty { poolVoices }
        } else {
            poolVoices
        }
        return CastVoicePicker.leastUsedVoices(available, usage)
    }

    /** 本书除当前角色外，已绑定音色的男女主/女主集合。 */
    suspend fun coreVoiceIdsForBook(
        bookUrl: String,
        excludeCharacterId: String,
    ): Set<String> {
        val characters = appDb.castCharacterDao.getByBook(bookUrl)
        val result = HashSet<String>()
        for (character in characters) {
            if (character.id == excludeCharacterId || character.voiceId.isBlank()) continue
            val profile = appDb.bookKnowledgeDao.getCharacterProfile(bookUrl, character.name)
            if (isCoreRole(profile?.role.orEmpty())) {
                result += character.voiceId
            }
        }
        return result
    }

    suspend fun roleOf(character: CastCharacter): String =
        appDb.bookKnowledgeDao.getCharacterProfile(character.bookUrl, character.name)?.role.orEmpty()
}

/**
 * 云/在线失败后的离线兜底选择：优先同一声音池里的系统 TTS 音色，其次任意可用的系统/离线音色；
 * 如果系统目录里还没有可用的音色行，则给 Android 默认 TTS 留一个可执行的兜底路由（空引擎/空音色）。
 */
object OfflineFallbackVoiceResolver {

    fun isOfflineVoice(entity: ReadAloudVoiceEntity): Boolean =
        entity.engineType == ReadAloudVoice.ENGINE_SYSTEM &&
            entity.enabled && entity.available && !entity.excluded

    suspend fun candidates(
        preferredPoolLabel: String,
        failedVoiceIds: Set<String>,
        currentVoiceId: String,
    ): List<ReadAloudVoice> {
        val all = appDb.readAloudVoiceDao.getEnabledVoices()
            .filter(::isOfflineVoice)
            .map { it.toDomain() }
            .filter { it.id !in failedVoiceIds && it.id != currentVoiceId }
        if (all.isEmpty()) return emptyList()
        val poolMap = runCatching { VoicePoolStore.voicePoolMap() }.getOrDefault(emptyMap())
        val preferred = if (preferredPoolLabel.isBlank()) {
            emptyList()
        } else {
            all.filter { voice -> poolMap[voice.id]?.contains(preferredPoolLabel) == true }
        }
        return (preferred + all.filterNot { it in preferred }).distinctBy { it.id }
    }

    suspend fun pick(
        preferredPoolLabel: String,
        failedVoiceIds: Set<String>,
        currentVoiceId: String,
    ): ReadAloudVoice? {
        candidates(preferredPoolLabel, failedVoiceIds, currentVoiceId).firstOrNull()?.let { return it }
        if (DEFAULT_OFFLINE_VOICE_ID in failedVoiceIds) return null
        return ReadAloudVoice(
            id = DEFAULT_OFFLINE_VOICE_ID,
            engineType = ReadAloudVoice.ENGINE_SYSTEM,
            engineId = "",
            speakerId = "",
            displayName = "系统离线音色",
            managedBy = ReadAloudVoice.MANAGED_BY_CONFIGURED_TTS,
        )
    }

    const val DEFAULT_OFFLINE_VOICE_ID = "offline-system-default"
}