package io.legado.app.data.repository

import io.legado.app.data.appDb
import io.legado.app.data.entities.VoicePoolEntity
import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SpeechIdentity
import io.legado.app.help.readaloud.cast.VoicePoolStore
import org.json.JSONObject
import java.util.UUID

/**
 * 导入 MultiTTS 的 `multitts-md3-full-backup-v1` 备份：
 * - cloudEngines → 阅读器云端引擎（支持多 Key、baseUrl、model、secretKey/region/appId）；
 * - cloudSpeakers → 对应引擎下的云音色；
 * - voicePoolYaml → 阅读器声音池与成员（能按 speakerId/显示名对上的音色）；
 * - 导入的 OpenAI 兼容云引擎同时触发 AI 平台自动发现（不覆盖已有平台）。
 *
 * 不直接读另一个 App 的私有 SharedPreferences（沙箱与 Keystore 都不允许），
 * 而是吃用户从 MultiTTS 导出的同一份备份 JSON。
 */
object MultiTtsBackupImporter {

    data class Summary(
        val cloudEngines: Int = 0,
        val cloudVoices: Int = 0,
        val pools: Int = 0,
        val poolMembers: Int = 0,
        val aiProviders: Int = 0,
        val skippedEngineRows: Int = 0,
        val skippedSpeakerRows: Int = 0,
        val skippedPoolMembers: Int = 0,
    )

    suspend fun importBackup(
        rawJson: String,
        cloudGateway: CloudTtsEngineGateway,
        voiceGateway: ReadAloudVoiceGateway,
        aiProfileGateway: AiProfileGateway? = null,
    ): Summary {
        val root = JSONObject(rawJson)
        if (root.optString("format") != MultiTtsBackupParser.BACKUP_FORMAT) {
            error("不是 MultiTTS 全量备份：format=${root.optString("format").ifBlank { "空" }}")
        }
        val rawEngineArr = root.optJSONArray("cloudEngines")
        val rawSpeakers = root.optJSONArray("cloudSpeakers")
        val (engines, speakers) = MultiTtsBackupParser.parseBackup(rawJson)
        val skippedEngines = (rawEngineArr?.length() ?: 0) - engines.size
        var skippedSpeakers = 0
        var cloudVoices = 0
        var pools = 0
        var poolMembers = 0
        var skippedPoolMembers = 0
        var aiProviders = 0

        for (engine in engines) {
            cloudGateway.upsert(engine)
            if (aiProfileGateway != null) {
                runCatching { AiCloudLlmDiscovery.importEngine(engine, aiProfileGateway) }
                    .onSuccess { if (it != null) aiProviders++ }
            }
        }

        val codeToEngine = HashMap<String, CloudTtsEngine>()
        for (i in 0 until (rawEngineArr?.length() ?: 0)) {
            val obj = rawEngineArr?.optJSONObject(i) ?: continue
            val code = obj.optString("code").trim()
            if (code.isBlank()) continue
            val matched = engines.firstOrNull {
                runCatching { JSONObject(it.optionsJson).optString("multiTtsCode") == code }.getOrDefault(false)
            }
            if (matched != null) codeToEngine[code] = matched
        }
        val enginesByName = engines.associateBy { it.name }
        val voiceIdMap = HashMap<String, String>()
        for (rawSpeaker in speakers) {
            val engine = codeToEngine[rawSpeaker.engineCode]
                ?: enginesByName[rawSpeaker.engineCode]
                ?: rawSpeaker.group.takeIf { it.isNotBlank() }?.let { codeToEngine[it] }
                ?: if (engines.size == 1) engines.first() else null
            if (engine == null) {
                skippedSpeakers++
                continue
            }
            val voiceId = SpeechIdentity.voiceId(
                ReadAloudVoice.ENGINE_CLOUD,
                engine.id,
                rawSpeaker.speakerId,
            )
            val now = System.currentTimeMillis()
            voiceGateway.upsertVoice(
                ReadAloudVoice(
                    id = voiceId,
                    engineType = ReadAloudVoice.ENGINE_CLOUD,
                    engineId = engine.id,
                    speakerId = rawSpeaker.speakerId,
                    displayName = rawSpeaker.displayName,
                    traitsJson = "{}",
                    enabled = true,
                    available = true,
                    createdAt = now,
                    updatedAt = now,
                )
            )
            cloudVoices++
            voiceIdMap[rawSpeaker.speakerId] = voiceId
            voiceIdMap["${rawSpeaker.engineCode}:${rawSpeaker.speakerId}"] = voiceId
        }

        val existingVoices = voiceGateway.getVoices()
        val bySpeaker = existingVoices.groupBy { it.speakerId }
        val byName = existingVoices.groupBy { it.displayName }
        val importedPools = MultiTtsBackupParser.parseVoicePoolYaml(root.optString("voicePoolYaml", ""))
        for (pool in importedPools) {
            val matchedIds = LinkedHashSet<String>()
            val activeById = HashMap<String, Boolean>()
            for (member in pool.members) {
                val voiceId = voiceIdMap[member.value]
                    ?: bySpeaker[member.value]?.firstOrNull()?.id
                    ?: byName[member.name]?.firstOrNull()?.id
                if (voiceId == null) {
                    skippedPoolMembers++
                    continue
                }
                matchedIds += voiceId
                activeById[voiceId] = member.active
            }
            val groupId = if (pool.group.isNotBlank()) {
                val group = appDb.voicePoolDao.getGroups().firstOrNull { it.name == pool.group && it.parentId == "" }
                group?.id ?: run {
                    VoicePoolStore.createGroup(pool.group, "")
                    appDb.voicePoolDao.getGroups().firstOrNull { it.name == pool.group && it.parentId == "" }?.id.orEmpty()
                }
            } else ""
            val existingPool = appDb.voicePoolDao.getByName(pool.name)
            val poolId = if (existingPool != null) {
                existingPool.id
            } else {
                val id = UUID.randomUUID().toString()
                appDb.voicePoolDao.insertIgnore(
                    VoicePoolEntity(
                        id = id,
                        name = pool.name,
                        groupId = groupId,
                        groupName = pool.group,
                        enabled = true,
                        isDefault = false,
                    )
                )
                appDb.voicePoolDao.getByName(pool.name)?.id ?: id
            }
            if (matchedIds.isNotEmpty()) {
                VoicePoolStore.addMembers(poolId, matchedIds)
                for ((voiceId, active) in activeById) {
                    if (!active) appDb.voicePoolDao.setMemberEnabled(poolId, voiceId, false)
                }
                poolMembers += matchedIds.size
            }
            pools++
        }

        return Summary(
            cloudEngines = engines.size,
            cloudVoices = cloudVoices,
            pools = pools,
            poolMembers = poolMembers,
            aiProviders = aiProviders,
            skippedEngineRows = skippedEngines.coerceAtLeast(0),
            skippedSpeakerRows = skippedSpeakers,
            skippedPoolMembers = skippedPoolMembers,
        )
    }
}