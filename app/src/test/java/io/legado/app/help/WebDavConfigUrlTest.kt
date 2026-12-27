package io.legado.app.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavConfigUrlTest {

    @Test
    fun blankUsesDefaultJianguoyunEndpoint() {
        assertEquals("https://dav.jianguoyun.com/dav/", WebDavConfigUrl.normalizeBase(""))
        assertEquals("https://dav.jianguoyun.com/dav/", WebDavConfigUrl.normalizeBase("   "))
    }

    @Test
    fun jianguoyunBareHostGetsDavPath() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/",
            WebDavConfigUrl.normalizeBase("https://dav.jianguoyun.com"),
        )
        assertEquals(
            "https://dav.jianguoyun.com/dav/",
            WebDavConfigUrl.normalizeBase("https://dav.jianguoyun.com/"),
        )
    }

    @Test
    fun jianguoyunExistingDavPathIsNotDuplicated() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/",
            WebDavConfigUrl.normalizeBase("https://dav.jianguoyun.com/dav/"),
        )
        assertEquals(
            "https://dav.jianguoyun.com/dav/",
            WebDavConfigUrl.normalizeBase("https://dav.jianguoyun.com/dav"),
        )
    }

    @Test
    fun customServerOnlyGetsTrailingSlash() {
        assertEquals(
            "https://example.com/remote.php/dav/",
            WebDavConfigUrl.normalizeBase(" https://example.com/remote.php/dav "),
        )
        assertEquals(
            "http://192.168.1.5:8080/webdav/",
            WebDavConfigUrl.normalizeBase("http://192.168.1.5:8080/webdav"),
        )
    }

    @Test
    fun rootUrlCombinesNormalizedBaseAndTrimmedDir() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/legado/",
            WebDavConfigUrl.buildRoot("https://dav.jianguoyun.com/", " /legado/ "),
        )
        assertEquals(
            "https://dav.jianguoyun.com/dav/",
            WebDavConfigUrl.buildRoot("https://dav.jianguoyun.com", "   "),
        )
        assertEquals(
            "https://example.com/dav/books/",
            WebDavConfigUrl.buildRoot("https://example.com/dav", "books"),
        )
    }

    @Test
    fun rootUrlDoesNotDuplicateDirAlreadyInBasePath() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/legado/",
            WebDavConfigUrl.buildRoot("https://dav.jianguoyun.com/dav/legado/", "legado"),
        )
    }

    @Test
    fun detectsJianguoyunEvenWhenUserOnlyTypedHost() {
        assertTrue(WebDavConfigUrl.isJianguoyun("https://dav.jianguoyun.com"))
        assertTrue(WebDavConfigUrl.isJianguoyun("https://dav.jianguoyun.com/dav/"))
        assertFalse(WebDavConfigUrl.isJianguoyun("https://example.com/dav/"))
        assertFalse(WebDavConfigUrl.isJianguoyun("https://dav.jianguoyun.com.evil.test/dav/"))
    }
}