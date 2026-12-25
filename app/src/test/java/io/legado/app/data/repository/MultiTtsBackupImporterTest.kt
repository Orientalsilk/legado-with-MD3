package io.legado.app.data.repository

import io.legado.app.domain.model.readaloud.CloudTtsProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiTtsBackupImporterTest {

    @Test
    fun `cloud backup engines map to reader providers and keep multiline keys`() {
        val json = """
            {
              "format": "multitts-md3-full-backup-v1",
              "cloudEngines": [
                {
                  "code": "fish-1",
                  "name": "Fish 官方",
                  "type": "cloud_fishaudio",
                  "url": "",
                  "param": "{\"providerType\":\"cloud_fishaudio\",\"baseUrl\":\"https://api.fish.audio\",\"apiKey\":\"k1\\nk2\",\"model\":\"speech-1.5\",\"maxConcurrency\":3}"
                },
                {
                  "code": "compat-1",
                  "name": "自建兼容接口",
                  "type": "cloud_openai_compat",
                  "url": "https://tts.example.com/v1",
                  "param": "{\"apiKey\":\"token\",\"model\":\"tts-1\",\"timeoutSeconds\":30}"
                },
                {
                  "code": "unknown-1",
                  "name": "未知无地址",
                  "type": "cloud_mystery",
                  "param": "{}"
                }
              ]
            }
        """.trimIndent()
        val (engines, _) = MultiTtsBackupParser.parseBackup(json)
        assertEquals(2, engines.size)
        assertEquals(CloudTtsProviderType.FishAudio, engines[0].provider)
        assertEquals("https://api.fish.audio", engines[0].baseUrl)
        assertEquals("k1\nk2", engines[0].apiKey)
        assertEquals("speech-1.5", engines[0].model)
        assertEquals(CloudTtsProviderType.OpenAiCompat, engines[1].provider)
        assertEquals("https://tts.example.com/v1", engines[1].baseUrl)
        assertTrue(engines.all { it.enabled })
    }

    @Test
    fun `speakers attach to engine by code and preserve locale and gender`() {
        val json = """
            {
              "format": "multitts-md3-full-backup-v1",
              "cloudEngines": [
                {"code": "volc", "name": "火山云端", "type": "cloud_volcengine", "param": "{\"appId\":\"a\",\"apiKey\":\"k\"}"}
              ],
              "cloudSpeakers": [
                {"id": "s1", "code": "BV001", "group": "volc", "name": "温柔女声", "locale": "zh-CN", "gender": "female"},
                {"id": "s2", "code": "BV002", "group": "volc", "param": "{\"voice\":\"x\"}", "name": "沉稳男声", "gender": "male"},
                {"id": "", "code": "", "group": "volc", "name": "无 id 无效项"}
              ]
            }
        """.trimIndent()
        val (_, speakers) = MultiTtsBackupParser.parseBackup(json)
        assertEquals(2, speakers.size)
        assertEquals("volc", speakers[0].engineCode)
        assertEquals("BV001", speakers[0].speakerId)
        assertEquals("温柔女声", speakers[0].displayName)
        assertEquals("zh-CN", speakers[0].locale)
        assertEquals("female", speakers[0].gender)
        assertEquals("{\"voice\":\"x\"}", speakers[1].speakerId)
    }

    @Test
    fun `voice pool yaml parses nested member maps and inline lists`() {
        val yaml = """
            主角组:
              - activate: true
                name: 林晚
                value: v-1
              - name: 陆沉
                value: v-2
                activate: false
            配角组:
              - {activate: true, group: 主角组, name: 张三, value: v-3}
        """.trimIndent()
        val pools = MultiTtsBackupParser.parseVoicePoolYaml(yaml)
        assertEquals(2, pools.size)
        assertEquals("主角组", pools[0].group)
        assertEquals(2, pools[0].members.size)
        assertEquals("林晚", pools[0].members[0].name)
        assertEquals("v-1", pools[0].members[0].value)
        assertTrue(pools[0].members[0].active)
        assertFalse(pools[0].members[1].active)
        assertEquals("v-3", pools[1].members.single().value)
    }

    @Test
    fun `non multitts backup is rejected explicitly`() {
        val error = runCatching { MultiTtsBackupParser.parseBackup("""{"format":"legado-backup"}""") }
            .exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("不是 MultiTTS 全量备份"))
    }
}