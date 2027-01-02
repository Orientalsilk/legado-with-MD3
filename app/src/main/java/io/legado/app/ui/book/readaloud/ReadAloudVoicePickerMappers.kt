package io.legado.app.ui.book.readaloud

import io.legado.app.help.readaloud.cast.BookCastStore
import io.legado.app.help.readaloud.cast.CastAssignmentStore
import io.legado.app.ui.book.readaloud.casting.VoiceOptionUi
import io.legado.app.ui.book.readaloud.player.ReadAloudVoiceItemUi

/** 统一把各入口的音色候选项映射为选择器 UI 模型，避免字段集合在多个页面漂移。 */
internal fun CastAssignmentStore.VoiceOption.toPickerItem(selectedId: String) = ReadAloudVoiceItemUi(
    id = id,
    name = displayName,
    engineType = engineType,
    engineId = engineId,
    engineName = engineName,
    isSelected = id == selectedId,
    speakerId = speakerId,
    platformKey = platformKey,
    platformName = platformName,
    poolNames = poolNames,
)

internal fun BookCastStore.VoiceCandidate.toPickerItem(selectedId: String) = ReadAloudVoiceItemUi(
    id = id,
    name = displayName,
    engineType = engineType,
    engineId = engineId,
    engineName = engineName,
    isSelected = id == selectedId,
    speakerId = speakerId,
    platformKey = platformKey,
    platformName = platformName,
    poolNames = poolNames,
)

internal fun VoiceOptionUi.toPickerItem(selectedId: String) = ReadAloudVoiceItemUi(
    id = id,
    name = name,
    engineType = engineType,
    engineName = engineName,
    isSelected = id == selectedId,
    speakerId = speakerId,
    platformKey = platformKey,
    platformName = platformName,
    poolNames = poolNames,
)
