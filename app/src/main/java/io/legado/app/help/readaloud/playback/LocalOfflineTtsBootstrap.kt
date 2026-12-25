package io.legado.app.help.readaloud.playback

import android.content.Context
import io.legado.app.data.appDb
import io.legado.app.domain.gateway.CloudTtsEngineGateway
import io.legado.app.domain.gateway.ReadAloudVoiceGateway
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.CloudTtsVoiceConfig
import io.legado.app.domain.model.readaloud.ReadAloudVoice
import io.legado.app.domain.model.readaloud.SpeechIdentity
import io.legado.app.help.readaloud.cast.VoicePoolStore
import io.legado.app.utils.GSON
import org.koin.core.context.GlobalContext

/**
 * 启动时幂等注册随 APK 内置的离线引擎、音色和默认声音池成员。
 * 只在音色首次写入时加入声音池，之后用户手动移出不复活。
 */
object LocalOfflineTtsBootstrap {

    const val ENGINE_ID = "builtin-local-offline"
    const val ENGINE_NAME = "内置离线引擎"

    suspend fun ensureRegistered(@Suppress("UNUSED_PARAMETER") context: Context) = runCatching {
        val engineGateway = GlobalContext.get().get<CloudTtsEngineGateway>()
        val voiceGateway = GlobalContext.get().get<ReadAloudVoiceGateway>()
        val now = System.currentTimeMillis()
        if (engineGateway.get(ENGINE_ID) == null) {
            engineGateway.upsert(
                CloudTtsEngine(
                    id = ENGINE_ID,
                    name = ENGINE_NAME,
                    provider = CloudTtsProviderType.LocalOffline,
                    model = LocalOfflineTtsEngine.MODEL_NAME,
                    enabled = true,
                    createdAt = now,
                    updatedAt = now,
                )
            )
        }
        val newVoiceIdsByPool = mutableMapOf<String, MutableSet<String>>()
        for (voice in LocalOfflineTtsEngine.voices) {
            val voiceId = SpeechIdentity.voiceId(
                ReadAloudVoice.ENGINE_CLOUD,
                ENGINE_ID,
                voice.id,
            )
            if (voiceGateway.getVoice(voiceId) == null) {
                voiceGateway.upsertVoice(
                    ReadAloudVoice(
                        id = voiceId,
                        engineType = ReadAloudVoice.ENGINE_CLOUD,
                        engineId = ENGINE_ID,
                        speakerId = voice.id,
                        displayName = voice.displayName,
                        traitsJson = GSON.toJson(CloudTtsVoiceConfig(format = "wav")),
                        managedBy = ReadAloudVoice.MANAGED_BY_USER,
                        enabled = true,
                        available = true,
                        revision = 1L,
                        createdAt = now,
                        updatedAt = now,
                    )
                )
                val poolName = if (voice.gender == "male") "男青年" else "女青年"
                newVoiceIdsByPool.getOrPut(poolName) { mutableSetOf() }.add(voiceId)
            }
        }
        if (newVoiceIdsByPool.isNotEmpty()) {
            VoicePoolStore.ensureSeeded()
            for ((poolName, voiceIds) in newVoiceIdsByPool) {
                val pool = appDb.voicePoolDao.getByName(poolName) ?: continue
                VoicePoolStore.addMembers(pool.id, voiceIds)
            }
        }
    }.onFailure { t ->
        io.legado.app.constant.AppLog.put("内置离线引擎注册失败：${t.message}", t)
    }
}