package io.legado.app.help.readaloud.cast

import io.legado.app.data.appDb
import io.legado.app.data.entities.BookVoiceBindingEntity
import io.legado.app.data.entities.CastCharacter
import io.legado.app.data.repository.toDomain
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.BookVoiceBinding
import io.legado.app.ui.config.readConfig.ReadConfig

/**
 * 角色音色的本地自动选择（不联网、不调 AI）：在该池**启用**的音色里挑本书用得最少的一批、
 * 随机取一个——没被占用的必定优先，整池用遍一次后才会开始重复；随机是为了让「男青年」「少女」
 * 这类每章新建的角色不要永远落在池子第一格。
 */
object CastVoicePicker {

    /** 角色没选音色、或音色已被删掉时按声音池就近补一个；无需/无法补选时原样返回。 */
    suspend fun ensureVoice(character: CastCharacter): CastCharacter {
        if (character.poolLabel.isBlank()) return character
        val picked = character.voiceId.isNotBlank()
        val stale = picked && appDb.readAloudVoiceDao.getVoice(character.voiceId) == null
        if (picked && !stale) return character
        // 没选过音色的角色只在多角色朗读/分配表开启时才补；音色被删掉的必须换，
        // 不换就永远卡在配音页那句「已指定的声音不可用」，朗读也拿不到角色音
        if (!picked && !ReadConfig.useMultiSpeaker && !ReadConfig.multiRoleCast) return character
        val poolVoices = VoicePoolStore.enabledVoiceIdsOfPool(character.poolLabel)
        if (poolVoices.isEmpty()) return character
        val usage = appDb.castCharacterDao.getByBook(character.bookUrl)
            .filter { it.id != character.id && it.voiceId.isNotBlank() }
            .groupingBy { it.voiceId }
            .eachCount()
        val core = VoiceCastingPolicy.isCoreRole(VoiceCastingPolicy.roleOf(character))
        val otherCoreVoiceIds = if (core) {
            VoiceCastingPolicy.coreVoiceIdsForBook(character.bookUrl, character.id)
        } else {
            emptySet()
        }
        val voiceId = VoiceCastingPolicy.pickCandidates(
            poolVoices = poolVoices,
            usage = usage,
            core = core,
            otherCoreVoiceIds = otherCoreVoiceIds,
        ).random()
        val updated = character.copy(voiceId = voiceId, updatedAt = System.currentTimeMillis())
        appDb.castCharacterDao.update(updated)
        syncBinding(updated, force = stale)
        return updated
    }

    /**
     * 运行时云端音色不可用时，从同一声音池 [CastCharacter.poolLabel] 中挑选一个未失败的启用音色替换，
     * 并同步更新角色表与书内绑定表。
     */
    suspend fun replaceUnavailableCloudVoice(
        bookUrl: String,
        characterId: String,
        failedVoiceIds: Set<String>,
        persist: Boolean = true,
    ): ReadAloudVoice? {
        if (bookUrl.isBlank() || characterId.isBlank()) return null
        val character = appDb.castCharacterDao.getById(characterId) ?: return null
        if (character.poolLabel.isBlank()) return null
        val poolVoices = VoicePoolStore.enabledVoiceIdsOfPool(character.poolLabel)
            .filterNot { it in failedVoiceIds || it == character.voiceId }
        val usage = appDb.castCharacterDao.getByBook(bookUrl)
            .filter { it.id != character.id && it.voiceId.isNotBlank() }
            .groupingBy { it.voiceId }
            .eachCount()
        val core = VoiceCastingPolicy.isCoreRole(VoiceCastingPolicy.roleOf(character))
        val otherCoreVoiceIds = if (core) {
            VoiceCastingPolicy.coreVoiceIdsForBook(bookUrl, character.id)
        } else {
            emptySet()
        }
        val candidates = if (poolVoices.isEmpty()) {
            emptyList()
        } else {
            VoiceCastingPolicy.pickCandidates(
                poolVoices = poolVoices,
                usage = usage,
                core = core,
                otherCoreVoiceIds = otherCoreVoiceIds,
            ).shuffled()
        }
        for (candidateId in candidates) {
            val entity = appDb.readAloudVoiceDao.getVoice(candidateId) ?: continue
            if (persist) {
                val now = System.currentTimeMillis()
                val updated = character.copy(voiceId = candidateId, updatedAt = now)
                appDb.castCharacterDao.update(updated)
                syncBinding(updated, force = true)
                val directBinding = appDb.readAloudVoiceDao.getBinding(
                    bookUrl,
                    BookVoiceBinding.SUBJECT_CHARACTER,
                    character.id,
                )
                if (directBinding != null && directBinding.voiceId != candidateId) {
                    appDb.readAloudVoiceDao.upsertBinding(
                        directBinding.copy(voiceId = candidateId, updatedAt = now)
                    )
                }
            }
            return entity.toDomain()
        }
        // 池内在线音色都不行时，再用同池/任意可用的系统离线音色兜底，保证有声音。
        val offline = OfflineFallbackVoiceResolver.pick(
            preferredPoolLabel = character.poolLabel,
            failedVoiceIds = failedVoiceIds,
            currentVoiceId = character.voiceId,
        ) ?: return null
        if (persist) {
            val now = System.currentTimeMillis()
            val updated = character.copy(voiceId = offline.id, updatedAt = now)
            appDb.castCharacterDao.update(updated)
            syncBinding(updated, force = true)
        }
        return offline
    }

    /**
     * 旁白（无具体角色 ID）云端音色不可用时的备选：优先同池（中性/男声/女声），
     * 否则从所有已启用且可用的音色中挑一个未失败的音色。
     */
    suspend fun pickNarratorFallbackVoice(
        failedVoiceIds: Set<String>,
        currentVoiceId: String,
    ): ReadAloudVoice? {
        val poolCandidates = listOf("中性声", "男声", "女声")
            .flatMap { VoicePoolStore.enabledVoiceIdsOfPool(it) }
            .distinct()
            .filterNot { it in failedVoiceIds || it == currentVoiceId }
        for (candidateId in poolCandidates) {
            val entity = appDb.readAloudVoiceDao.getVoice(candidateId) ?: continue
            if (entity.enabled && entity.available && !entity.excluded) {
                return entity.toDomain()
            }
        }
        OfflineFallbackVoiceResolver.candidates(
            preferredPoolLabel = "",
            failedVoiceIds = failedVoiceIds,
            currentVoiceId = currentVoiceId,
        ).firstOrNull()?.let { return it }
        val allVoices = appDb.readAloudVoiceDao.getVoices()
            .filter {
                it.enabled && it.available && !it.excluded &&
                    it.id !in failedVoiceIds && it.id != currentVoiceId
            }
        return allVoices.firstOrNull()?.toDomain()
    }

    /** 池内启用音色里本书用得最少的那一批（[poolVoices] 非空）；调用方在这一批里随机取。 */
    internal fun leastUsedVoices(poolVoices: List<String>, usage: Map<String, Int>): List<String> {
        val least = poolVoices.minOf { usage[it] ?: 0 }
        return poolVoices.filter { (usage[it] ?: 0) == least }
    }

    /**
     * 用户亲自给角色挑的音色写进 book_voice_bindings。
     *
     * 绑定才是权威读取处：配音页显示的是它（`BookVoiceCastingViewModel`），发音链路取角色音
     * 走的也是它（`BuildSpeechPlanUseCase`、[CastSpeechOverlay]），`cast_characters.voiceId`
     * 只是分配表那一侧的副本。正文胶囊与配音页两条入口都必须调这里，否则各写一半就互相看不见。
     *
     * 主体 id 有两套并存：新建配音角色时档案 id 就是角色 id（见 [CastProfileMirror.ensure]），
     * 但先有人物档案、后来才配音的角色档案 id 与角色 id 不同，而配音页按档案 id 读绑定、
     * 朗读侧按角色 id 读——所以两个 id 都要写，改一次两边才都跟着变。
     * 按「用户锁定」写入（locked=true），自动补音 [syncBinding] 不会再改动它（音色被删时除外）。
     * 角色这一份没有音色（[CastCharacter.voiceId] 为空）就是清掉绑定：留着旧绑定，
     * 配音页与朗读都会继续显示/使用用户已经换掉或去掉的那一个。
     */
    suspend fun bindUserVoice(character: CastCharacter) {
        val bookUrl = character.bookUrl
        val voiceId = character.voiceId
        if (bookUrl.isBlank() || character.id.isBlank()) return
        val subjectIds = (
            listOf(character.id) +
                appDb.bookKnowledgeDao.getCharacterProfiles(bookUrl, 500)
                    .filter { it.bookUrl == bookUrl && it.name == character.name }
                    .map { it.id }
            ).distinct()
        val now = System.currentTimeMillis()
        subjectIds.forEach { subjectId ->
            val existing = appDb.readAloudVoiceDao.getBinding(
                bookUrl,
                BookVoiceBinding.SUBJECT_CHARACTER,
                subjectId,
            )
            if (voiceId.isBlank()) {
                existing?.let { appDb.readAloudVoiceDao.deleteBinding(it) }
                return@forEach
            }
            if (existing?.voiceId == voiceId && existing.locked) return@forEach
            appDb.readAloudVoiceDao.upsertBinding(
                existing?.copy(voiceId = voiceId, locked = true, updatedAt = now)
                    ?: BookVoiceBindingEntity(
                        bookUrl = bookUrl,
                        subjectType = BookVoiceBinding.SUBJECT_CHARACTER,
                        subjectId = subjectId,
                        voiceId = voiceId,
                        locked = true,
                    ),
            )
        }
    }

    /**
     * 把角色音色镜像到 book_voice_bindings（发音链路的权威读取处）。
     *
     * 只有本书角色档案里存在同名/同 id 档案时才写：绑定主体必须是发音分析产出的
     * profileId，凭空插入的绑定永远读不到，只会污染配音页。用户手动锁定的绑定不覆盖
     * （[force] 例外：那条音色已经被删掉了）。
     */
    private suspend fun syncBinding(character: CastCharacter, force: Boolean) {
        val profile = appDb.bookKnowledgeDao
            .getCharacterProfile(character.bookUrl, character.name) ?: return
        val existing = appDb.readAloudVoiceDao.getBinding(
            character.bookUrl,
            BookVoiceBinding.SUBJECT_CHARACTER,
            profile.id,
        )
        if (existing?.locked == true && !force) return
        if (existing == null || existing.voiceId != character.voiceId) {
            appDb.readAloudVoiceDao.upsertBinding(
                existing?.copy(
                    voiceId = character.voiceId,
                    updatedAt = System.currentTimeMillis(),
                )
                    ?: BookVoiceBindingEntity(
                        bookUrl = character.bookUrl,
                        subjectType = BookVoiceBinding.SUBJECT_CHARACTER,
                        subjectId = profile.id,
                        voiceId = character.voiceId,
                    ),
            )
        }
    }
}
