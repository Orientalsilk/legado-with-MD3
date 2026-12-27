package io.legado.app.ui.config.ai

import androidx.compose.runtime.Stable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Stable
data class AiConfigUiState(
    val providers: ImmutableList<AiProviderListItemUi> = persistentListOf(),
    val models: ImmutableList<AiModelListItemUi> = persistentListOf(),
    val platforms: ImmutableList<AiPlatformListItemUi> = persistentListOf(),
    val currentModelProfileId: String? = null,
    val currentModelName: String = "",
    val providerCount: Int = 0,
    val modelCount: Int = 0,
    val presetCount: Int = 0,
    val isTestingAll: Boolean = false,
    val isAddingPreset: Boolean = false,
    val testResults: Map<String, AiPlatformTestResult> = emptyMap()
)

@Stable
data class AiPlatformListItemUi(
    /** 当前为该平台选中的文本模型档案 id（用于请求与测试）。 */
    val modelProfileId: String,
    val providerId: String,
    val providerName: String,
    val protocol: String,
    val baseUrl: String,
    val modelName: String,
    val modelId: String,
    val maskedKey: String,
    val keyCount: Int = 0,
    val enabled: Boolean,
    val isPrimary: Boolean,
    val models: ImmutableList<AiModelListItemUi> = persistentListOf(),
    val testState: AiPlatformTestState = AiPlatformTestState.Untested,
    val testMessage: String = ""
)

enum class AiPlatformTestState {
    Untested,
    Testing,
    Available,
    Failed
}

@Stable
data class AiPlatformTestResult(
    val state: AiPlatformTestState,
    val message: String = ""
)

@Stable
data class AiProviderListItemUi(
    val providerId: String,
    val providerName: String,
    val protocol: String,
    val baseUrl: String,
    val modelCount: Int,
    val enabled: Boolean,
    val models: ImmutableList<AiModelListItemUi> = persistentListOf()
)

@Stable
data class AiModelListItemUi(
    val providerId: String,
    val modelProfileId: String,
    val providerName: String,
    val protocol: String,
    val baseUrl: String,
    val modelName: String,
    val modelId: String,
    val contextWindow: Int,
    val maxOutputTokens: Int,
    val enabled: Boolean,
    val isCurrent: Boolean,
    val text: Boolean = true,
)

sealed interface AiConfigIntent {
    data class SetDefaultModel(val modelProfileId: String) : AiConfigIntent
    data class TogglePlatform(val providerId: String, val enabled: Boolean) : AiConfigIntent
    data class MovePlatform(val providerId: String, val delta: Int) : AiConfigIntent
    data class TestPlatform(val providerId: String) : AiConfigIntent
    data class DeletePlatform(val providerId: String) : AiConfigIntent
    data class SelectPlatformModel(val providerId: String, val modelProfileId: String) : AiConfigIntent
    data class AddPresetPlatform(val presetId: String, val apiKey: String) : AiConfigIntent
    data object TestAllPlatforms : AiConfigIntent
}

sealed interface AiConfigEffect {
    data class ShowMessage(val message: String) : AiConfigEffect
}
