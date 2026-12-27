package io.legado.app.ui.config.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.model.AiImageModels
import io.legado.app.domain.model.AiPlatformChainEntry
import io.legado.app.domain.model.AiTaskType
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AiConfigViewModel(
    private val aiProfileGateway: AiProfileGateway,
    private val aiTextGateway: AiTextGateway
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiConfigUiState())
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<AiConfigEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            combine(
                aiProfileGateway.observeProviders(),
                aiProfileGateway.observeModels(),
                aiProfileGateway.observePresets(),
                aiProfileGateway.observePlatformChain()
            ) { providers, models, presets, chain ->
                AiSnapshot(providers, models, presets, chain)
            }.collect { snapshot ->
                val providerMap = snapshot.providers.associateBy { it.id }
                val defaultTranslatePreset = snapshot.presets.firstOrNull {
                    it.taskType == AiTaskType.TRANSLATE_CHAPTER && it.isDefault
                }
                val currentModelProfileId = defaultTranslatePreset?.modelProfileId
                    ?.takeIf { id -> snapshot.models.any { model -> model.id == id && providerMap[model.providerId]?.let { AiImageModels.isTextModel(it.protocol, model.modelId, model.capabilities) } == true } }
                    ?: snapshot.models.firstOrNull { model -> providerMap[model.providerId]?.let { AiImageModels.isTextModel(it.protocol, model.modelId, model.capabilities) } == true }?.id
                val modelItems = snapshot.models.mapNotNull { model ->
                    val provider = providerMap[model.providerId] ?: return@mapNotNull null
                    AiModelListItemUi(
                        providerId = provider.id,
                        modelProfileId = model.id,
                        providerName = provider.name,
                        protocol = provider.protocol,
                        baseUrl = provider.baseUrl,
                        modelName = model.displayName,
                        modelId = model.modelId,
                        contextWindow = model.contextWindow,
                        maxOutputTokens = model.maxOutputTokens,
                        enabled = provider.enabled && model.enabled,
                        isCurrent = model.id == currentModelProfileId,
                        text = AiImageModels.isTextModel(provider.protocol, model.modelId, model.capabilities),
                    )
                }
                val modelItemsByProvider = modelItems.groupBy { it.providerId }
                val providerItems = snapshot.providers.map { provider ->
                    val providerModels = modelItemsByProvider[provider.id].orEmpty().toImmutableList()
                    AiProviderListItemUi(
                        providerId = provider.id,
                        providerName = provider.name,
                        protocol = provider.protocol,
                        baseUrl = provider.baseUrl,
                        modelCount = providerModels.size,
                        enabled = provider.enabled,
                        models = providerModels
                    )
                }.toImmutableList()
                val modelNameById = snapshot.models.associate { it.id to it.displayName }
                val currentModelName = currentModelProfileId
                    ?.let { modelNameById[it] }
                    .orEmpty()

                // 文本模型按保存的轮换顺序排列；新出现的模型自动追加到末尾且默认启用，
                // 已经被删除/改成图像模型的条目自然从列表消失。
                val textModels = modelItems.filter { it.text }.associateBy { it.modelProfileId }
                val orderedIds = buildList {
                    snapshot.chain.map { it.modelProfileId }.forEach { id ->
                        if (id in textModels && id !in this) add(id)
                    }
                    modelItems.forEach { item ->
                        if (item.text && item.modelProfileId !in this) add(item.modelProfileId)
                    }
                }
                val enabledById = snapshot.chain.associate { it.modelProfileId to it.enabled }
                val platformItems = orderedIds.mapNotNull { id ->
                    val item = textModels[id] ?: return@mapNotNull null
                    val provider = providerMap[item.providerId] ?: return@mapNotNull null
                    val test = _uiState.value.testResults[id]
                    AiPlatformListItemUi(
                        modelProfileId = item.modelProfileId,
                        providerId = item.providerId,
                        providerName = item.providerName,
                        protocol = item.protocol,
                        baseUrl = item.baseUrl,
                        modelName = item.modelName,
                        modelId = item.modelId,
                        maskedKey = maskApiKey(provider.apiKey),
                        enabled = enabledById[id] ?: true,
                        isPrimary = item.modelProfileId == currentModelProfileId,
                        testState = test?.state ?: AiPlatformTestState.Untested,
                        testMessage = test?.message.orEmpty()
                    )
                }.toImmutableList()

                _uiState.update { current ->
                    current.copy(
                        providers = providerItems,
                        models = modelItems.toImmutableList(),
                        platforms = platformItems,
                        currentModelProfileId = currentModelProfileId,
                        currentModelName = currentModelName,
                        providerCount = snapshot.providers.size,
                        modelCount = snapshot.models.size,
                        presetCount = snapshot.presets.size
                    )
                }
            }
        }
    }

    fun onIntent(intent: AiConfigIntent) {
        when (intent) {
            is AiConfigIntent.SetDefaultModel -> setDefaultModel(intent.modelProfileId)
            is AiConfigIntent.TogglePlatform -> updatePlatform(intent.modelProfileId) { it.copy(enabled = intent.enabled) }
            is AiConfigIntent.MovePlatform -> movePlatform(intent.modelProfileId, intent.delta)
            is AiConfigIntent.TestPlatform -> testPlatform(intent.modelProfileId)
            is AiConfigIntent.DeletePlatform -> deletePlatform(intent.modelProfileId)
            AiConfigIntent.TestAllPlatforms -> testAllPlatforms()
        }
    }

    private fun setDefaultModel(modelProfileId: String) {
        viewModelScope.launch {
            runCatching {
                aiProfileGateway.setDefaultModel(modelProfileId)
            }.onSuccess {
                _effects.tryEmit(AiConfigEffect.ShowMessage("Default AI model saved"))
            }.onFailure { error ->
                _effects.tryEmit(AiConfigEffect.ShowMessage(error.message ?: "Failed to save default AI model"))
            }
        }
    }

    private fun persistedChain(): List<AiPlatformChainEntry> =
        _uiState.value.platforms.map { AiPlatformChainEntry(it.modelProfileId, it.enabled) }

    private fun saveChain(entries: List<AiPlatformChainEntry>) {
        viewModelScope.launch {
            runCatching { aiProfileGateway.savePlatformChain(entries) }
                .onFailure { error ->
                    _effects.tryEmit(AiConfigEffect.ShowMessage(error.message ?: "Failed to save platform order"))
                }
        }
    }

    private fun updatePlatform(modelProfileId: String, update: (AiPlatformChainEntry) -> AiPlatformChainEntry) {
        val entries = persistedChain().map { entry ->
            if (entry.modelProfileId == modelProfileId) update(entry) else entry
        }
        saveChain(entries)
    }

    private fun movePlatform(modelProfileId: String, delta: Int) {
        val entries = persistedChain().toMutableList()
        val from = entries.indexOfFirst { it.modelProfileId == modelProfileId }
        if (from < 0) return
        val to = from + delta
        if (to !in entries.indices) return
        val moved = entries.removeAt(from)
        entries.add(to, moved)
        saveChain(entries)
    }

    private fun deletePlatform(modelProfileId: String) {
        viewModelScope.launch {
            runCatching {
                aiProfileGateway.deleteModel(modelProfileId)
                val remaining = persistedChain().filterNot { it.modelProfileId == modelProfileId }
                aiProfileGateway.savePlatformChain(remaining)
            }.onSuccess {
                _uiState.update { state ->
                    state.copy(
                        testResults = state.testResults - modelProfileId,
                        platforms = state.platforms.filterNot { it.modelProfileId == modelProfileId }.toImmutableList()
                    )
                }
                _effects.tryEmit(AiConfigEffect.ShowMessage("AI platform deleted"))
            }.onFailure { error ->
                _effects.tryEmit(AiConfigEffect.ShowMessage(error.message ?: "Failed to delete AI platform"))
            }
        }
    }

    private fun setTestResult(modelProfileId: String, result: AiPlatformTestResult) {
        _uiState.update { state ->
            state.copy(
                testResults = state.testResults + (modelProfileId to result),
                platforms = state.platforms.map { platform ->
                    if (platform.modelProfileId == modelProfileId) {
                        platform.copy(testState = result.state, testMessage = result.message)
                    } else {
                        platform
                    }
                }.toImmutableList()
            )
        }
    }

    private fun testPlatform(modelProfileId: String) {
        if (_uiState.value.testResults[modelProfileId]?.state == AiPlatformTestState.Testing) return
        viewModelScope.launch {
            runPlatformTest(modelProfileId)
        }
    }

    private suspend fun runPlatformTest(modelProfileId: String): Boolean {
        setTestResult(modelProfileId, AiPlatformTestResult(AiPlatformTestState.Testing))
        val config = runCatching { aiProfileGateway.getModelConfig(modelProfileId) }.getOrNull()
        if (config == null) {
            setTestResult(
                modelProfileId,
                AiPlatformTestResult(AiPlatformTestState.Failed, "模型或平台配置不完整")
            )
            return false
        }
        return try {
            val result = aiTextGateway.testModel(config)
            result.fold(
                onSuccess = {
                    setTestResult(modelProfileId, AiPlatformTestResult(AiPlatformTestState.Available))
                    true
                },
                onFailure = { error ->
                    setTestResult(
                        modelProfileId,
                        AiPlatformTestResult(AiPlatformTestState.Failed, error.message ?: "连接失败")
                    )
                    false
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            setTestResult(
                modelProfileId,
                AiPlatformTestResult(AiPlatformTestState.Failed, e.message ?: "连接失败")
            )
            false
        }
    }

    private fun testAllPlatforms() {
        if (_uiState.value.isTestingAll) return
        val targets = _uiState.value.platforms.filter { it.enabled }.map { it.modelProfileId }
        if (targets.isEmpty()) {
            _effects.tryEmit(AiConfigEffect.ShowMessage("没有已启用的 AI 平台"))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingAll = true) }
            var ok = 0
            var failed = 0
            try {
                for (id in targets) {
                    if (runPlatformTest(id)) ok++ else failed++
                }
            } finally {
                _uiState.update { it.copy(isTestingAll = false) }
            }
            _effects.tryEmit(AiConfigEffect.ShowMessage("测试完成：可用 $ok，失败 $failed"))
        }
    }

    private fun maskApiKey(raw: String): String {
        val keys = raw.split(',', '\r', '\n').map { it.trim() }.filter { it.isNotBlank() }
        if (keys.isEmpty()) return "未配置 Key"
        if (keys.size > 1) return "已配置 ${keys.size} 个 Key（自动轮换）"
        val key = keys.single()
        return if (key.length <= 8) {
            "Key ••••"
        } else {
            "${key.take(4)}••••${key.takeLast(4)}"
        }
    }

    private data class AiSnapshot(
        val providers: List<io.legado.app.data.entities.AiProviderProfile>,
        val models: List<io.legado.app.data.entities.AiModelProfile>,
        val presets: List<io.legado.app.data.entities.AiTaskPreset>,
        val chain: List<AiPlatformChainEntry>
    )
}
