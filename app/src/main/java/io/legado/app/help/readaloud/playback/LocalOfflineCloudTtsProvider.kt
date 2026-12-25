package io.legado.app.help.readaloud.playback

import io.legado.app.domain.model.readaloud.CloudTtsAudio
import io.legado.app.domain.model.readaloud.CloudTtsEngine
import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import io.legado.app.domain.model.readaloud.CloudTtsSynthesisRequest
import io.legado.app.domain.model.readaloud.CloudTtsVoiceDescriptor

/** 带外云/在线引擎全部失败时，以及用户在引擎列表里手动选择时的本机离线通道。 */
internal class LocalOfflineCloudTtsProvider : CloudTtsProvider {
    override val type = CloudTtsProviderType.LocalOffline

    override fun fetchVoices(engine: CloudTtsEngine): List<CloudTtsVoiceDescriptor> =
        LocalOfflineTtsEngine.descriptors()

    override fun synthesize(
        engine: CloudTtsEngine,
        request: CloudTtsSynthesisRequest,
    ): CloudTtsAudio = LocalOfflineTtsEngine.synthesize(request)
}