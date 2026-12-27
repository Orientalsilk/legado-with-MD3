package io.legado.app.ui.config.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.domain.gateway.AiProfileGateway
import io.legado.app.domain.gateway.AiTextGateway
import io.legado.app.domain.model.AiApiKeys
import io.legado.app.domain.model.AiImageModels
import io.legado.app.domain.model.AiModelDraft
import io.legado.app.domain.model.AiProviderDraft
import io.legado.app.domain.model.AiProviderPresets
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
                    ?.takeIf { id ->
                        snapshot.models.any { model ->
                            model.id == id && providerMap[model.providerId]?.let {
                                AiImageModels.isChatModel(it.protocol, model.modelId, model.capabilities)
                            } == true
                        }
                    }
                    ?: snapshot.models.firstOrNull { model ->
                        providerMap[model.providerId]?.let {
                            AiImageModels.isChatModel(it.protocol, model.modelId, model.capabilities)
                        } == true
                    }?.id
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
                        text = AiImageModels.isChatModel(provider.protocol, model.modelId, model.capabilities),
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

                // 平台轮换按「平台（Provider）」而不是按模型档案排列：每个平台只占一行，
                // 行内选择一个文本模型。旧版按模型展开的链数据会自动收敛为该平台首个文本模型。
                val chatModels = modelItems.filter { it.text && it.enabled }
                val chatByProvider = chatModels.groupBy { it.providerId }
                val chatModelById = chatModels.associateBy { it.modelProfileId }
                val savedEntryByProvider = LinkedHashMap<String, AiPlatformChainEntry>()
                snapshot.chain.forEach { entry ->
                    val providerId = chatModelById[entry.modelProfileId]?.providerId ?: return@forEach
                    if (providerId !in savedEntryByProvider) {
                        savedEntryByProvider[providerId] = entry
                    }
                }
                val orderedProviderIds = buildList {
                    savedEntryByProvider.keys.forEach { if (it in chatByProvider && it !in this) add(it) }
                    chatByProvider.keys.forEach { if (it !in this) add(it) }
                }
                val platformItems = orderedProviderIds.mapNotNull { providerId ->
                    val provider = providerMap[providerId] ?: return@mapNotNull null
                    val models = chatByProvider[providerId].orEmpty()
                    if (models.isEmpty()) return@mapNotNull null
                    val saved = savedEntryByProvider[providerId]
                    val selectedModelId = saved?.modelProfileId
                        ?.takeIf { id -> models.any { it.modelProfileId == id } }
                        ?: currentModelProfileId?.takeIf { id -> models.any { it.modelProfileId == id } }
                        ?: models.first().modelProfileId
                    val selectedModel = models.first { it.modelProfileId == selectedModelId }
                    val test = _uiState.value.testResults[providerId]
                    AiPlatformListItemUi(
                        modelProfileId = selectedModel.modelProfileId,
                        providerId = providerId,
                        providerName = provider.name,
                        protocol = provider.protocol,
                        baseUrl = provider.baseUrl,
                        modelName = selectedModel.modelName,
                        modelId = selectedModel.modelId,
                        maskedKey = maskApiKey(provider.apiKey),
                        keyCount = keyCount(provider.apiKey),
                        enabled = saved?.enabled ?: true,
                        isPrimary = selectedModel.modelProfileId == currentModelProfileId,
                        models = models.toImmutableList(),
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
            is AiConfigIntent.TogglePlatform -> togglePlatform(intent.providerId, intent.enabled)
            is AiConfigIntent.MovePlatform -> movePlatform(intent.providerId, intent.delta)
            is AiConfigIntent.TestPlatform -> testPlatform(intent.providerId)
            is AiConfigIntent.DeletePlatform -> deletePlatform(intent.providerId)
            is AiConfigIntent.SelectPlatformModel -> selectPlatformModel(intent.providerId, intent.modelProfileId)
            is AiConfigIntent.AddPresetPlatform -> addPresetPlatform(intent.presetId, intent.apiKey)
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

    private fun persistPlatforms(platforms: List<AiPlatformListItemUi>) {
        val entries = platforms.map { AiPlatformChainEntry(it.modelProfileId, it.enabled) }
        _uiState.update { it.copy(platforms = platforms.toImmutableList()) }
        viewModelScope.launch {
            runCatching { aiProfileGateway.savePlatformChain(entries) }
                .onFailure { error ->
                    _effects.tryEmit(AiConfigEffect.ShowMessage(error.message ?: "Failed to save platform order"))
                }
        }
    }

    private fun togglePlatform(providerId: String, enabled: Boolean) {
        val updated = _uiState.value.platforms.map { platform ->
            if (platform.providerId == providerId) platform.copy(enabled = enabled) else platform
        }
        persistPlatforms(updated)
    }

    private fun movePlatform(providerId: String, delta: Int) {
        val platforms = _uiState.value.platforms.toMutableList()
        val from = platforms.indexOfFirst { it.providerId == providerId }
        if (from < 0) return
        val to = from + delta
        if (to !in platforms.indices) return
        val moved = platforms.removeAt(from)
        platforms.add(to, moved)
        persistPlatforms(platforms)
    }

    private fun selectPlatformModel(providerId: String, modelProfileId: String) {
        val platforms = _uiState.value.platforms
        val target = platforms.firstOrNull { it.providerId == providerId } ?: return
        if (target.modelProfileId == modelProfileId) return
        if (target.models.none { it.modelProfileId == modelProfileId }) return
        val updated = platforms.map { platform ->
            if (platform.providerId == providerId) {
                platform.copy(modelProfileId = modelProfileId)
            } else {
                platform
            }
        }
        _uiState.update { it.copy(testResults = it.testResults - providerId) }
        persistPlatforms(updated)
    }

    private fun deletePlatform(providerId: String) {
        viewModelScope.launch {
            runCatching {
                aiProfileGateway.deleteProvider(providerId)
                val remaining = _uiState.value.platforms.filterNot { it.providerId == providerId }
                aiProfileGateway.savePlatformChain(
                    remaining.map { AiPlatformChainEntry(it.modelProfileId, it.enabled) }
                )
            }.onSuccess {
                _uiState.update { state ->
                    state.copy(
                        testResults = state.testResults - providerId,
                        platforms = state.platforms.filterNot { it.providerId == providerId }.toImmutableList()
                    )
                }
                _effects.tryEmit(AiConfigEffect.ShowMessage("AI platform deleted"))
            }.onFailure { error ->
                _effects.tryEmit(AiConfigEffect.ShowMessage(error.message ?: "Failed to delete AI platform"))
            }
        }
    }

    private fun setTestResult(providerId: String, result: AiPlatformTestResult) {
        _uiState.update { state ->
            state.copy(
                testResults = state.testResults + (providerId to result),
                platforms = state.platforms.map { platform ->
                    if (platform.providerId == providerId) {
                        platform.copy(testState = result.state, testMessage = result.message)
                    } else {
                        platform
                    }
                }.toImmutableList()
            )
        }
    }

    private fun testPlatform(providerId: String) {
        if (_uiState.value.testResults[providerId]?.state == AiPlatformTestState.Testing) return
        viewModelScope.launch {
            runPlatformTest(providerId)
        }
    }

    private suspend fun runPlatformTest(providerId: String): Boolean {
        setTestResult(providerId, AiPlatformTestResult(AiPlatformTestState.Testing))
        val modelProfileId = _uiState.value.platforms.firstOrNull { it.providerId == providerId }?.modelProfileId
        val config = modelProfileId?.let { runCatching { aiProfileGateway.getModelConfig(it) }.getOrNull() }
        if (config == null) {
            setTestResult(
                providerId,
                AiPlatformTestResult(AiPlatformTestState.Failed, "模型或平台配置不完整")
            )
            return false
        }
        return try {
            val result = aiTextGateway.testModel(config)
            result.fold(
                onSuccess = {
                    setTestResult(providerId, AiPlatformTestResult(AiPlatformTestState.Available))
                    true
                },
                onFailure = { error ->
                    setTestResult(
                        providerId,
                        AiPlatformTestResult(AiPlatformTestState.Failed, error.message ?: "连接失败")
                    )
                    false
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            setTestResult(
                providerId,
                AiPlatformTestResult(AiPlatformTestState.Failed, e.message ?: "连接失败")
            )
            false
        }
    }

    private fun testAllPlatforms() {
        if (_uiState.value.isTestingAll) return
        val targets = _uiState.value.platforms.filter { it.enabled }.map { it.providerId }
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

    private fun addPresetPlatform(presetId: String, rawApiKey: String) {
        val preset = AiProviderPresets.items.firstOrNull { it.id == presetId && it.quickAdd } ?: return
        val apiKey = AiApiKeys.normalize(rawApiKey)
        if (apiKey.isBlank()) {
            _effects.tryEmit(AiConfigEffect.ShowMessage("请填写 API Key"))
            return
        }
        if (_uiState.value.isAddingPreset) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingPreset = true) }
            runCatching {
                val provider = aiProfileGateway.saveProvider(
                    AiProviderDraft(
                        providerName = preset.name,
                        protocol = preset.protocol,
                        baseUrl = preset.baseUrl,
                        modelsUrl = preset.modelsUrl,
                        apiKey = apiKey
                    )
                )
                val model = aiProfileGateway.saveModel(
                    AiModelDraft(
                        providerId = provider.id,
                        modelName = preset.modelName,
                        modelId = preset.modelId
                    )
                )
                val currentChain = _uiState.value.platforms.map {
                    AiPlatformChainEntry(it.modelProfileId, it.enabled)
                }
                aiProfileGateway.savePlatformChain(
                    (currentChain + AiPlatformChainEntry(model.id, true)).distinctBy { it.modelProfileId }
                )
                if (_uiState.value.currentModelProfileId == null) {
                    runCatching { aiProfileGateway.setDefaultModel(model.id) }
                }
                preset.name
            }.onSuccess { name ->
                _effects.tryEmit(AiConfigEffect.ShowMessage("已添加 $name（${apiKey.count { it == '\n' } + 1} 个 Key）"))
            }.onFailure { error ->
                _effects.tryEmit(AiConfigEffect.ShowMessage(error.message ?: "添加平台失败"))
            }
            _uiState.update { it.copy(isAddingPreset = false) }
        }
    }

    private fun keyCount(raw: String): Int = AiApiKeys.parse(raw).size

    private fun maskApiKey(raw: String): String {
        val keys = AiApiKeys.parse(raw)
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
