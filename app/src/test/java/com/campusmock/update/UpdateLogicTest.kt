package com.campusmock.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    @Test
    fun parsesLatestReleaseWithApkAsset() {
        val json = """
            {
              "tag_name": "v1.2.0",
              "body": "修复若干问题",
              "assets": [
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt", "size": 10},
                {"name": "CampusMockGps-1.2.0.apk", "browser_download_url": "https://example.com/app.apk", "size": 1048576}
              ]
            }
        """.trimIndent()
        val info = UpdateLogic.parseLatestRelease(json)
        assertNotNull(info)
        assertEquals("1.2.0", info!!.versionName)
        assertEquals("https://example.com/app.apk", info.downloadUrl)
        assertEquals("CampusMockGps-1.2.0.apk", info.assetName)
        assertEquals(1048576L, info.sizeBytes)
        assertEquals("修复若干问题", info.notes)
    }

    @Test
    fun releaseWithoutApkIsIgnored() {
        val json = """
            {"tag_name":"v1.1","assets":[{"name":"readme.txt","browser_download_url":"https://example.com/x"}]}
        """.trimIndent()
        assertNull(UpdateLogic.parseLatestRelease(json))
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(UpdateLogic.parseLatestRelease("<html>error</html>"))
    }

    @Test
    fun versionComparisonIsNumericNotLexicographic() {
        assertTrue(UpdateLogic.isNewer("1.10", "1.9"))
        assertTrue(UpdateLogic.isNewer("2.0", "1.99"))
        assertTrue(UpdateLogic.isNewer("v1.0.1", "1.0"))
        assertFalse(UpdateLogic.isNewer("1.0", "1.0"))
        assertFalse(UpdateLogic.isNewer("1.0", "1.0.1"))
        assertFalse(UpdateLogic.isNewer("0.9", "1.0"))
        assertFalse(UpdateLogic.isNewer("1.0-beta", "1.0"))
    }

    @Test
    fun parsesTagWithoutVPrefix() {
        val json = """
            {"tag_name":"1.3","assets":[{"name":"a.apk","browser_download_url":"https://e/a.apk"}]}
        """.trimIndent()
        assertEquals("1.3", UpdateLogic.parseLatestRelease(json)?.versionName)
    }
}
