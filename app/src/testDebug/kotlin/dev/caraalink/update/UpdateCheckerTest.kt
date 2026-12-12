package dev.caraalink.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateCheckerTest {

    @Test
    fun picksTheFirstApkAsset() {
        val release = JSONObject(
            """{"assets":[
                {"name":"notes.zip","browser_download_url":"https://example/notes.zip"},
                {"name":"AA-Bridge-XL7.apk","browser_download_url":"https://example/app.apk"}
            ]}""",
        )
        assertEquals("https://example/app.apk", UpdateChecker.apkAssetUrl(release))
    }

    @Test
    fun noApkAssetMeansNoDownloadUrl() {
        val release = JSONObject(
            """{"assets":[{"name":"notes.zip","browser_download_url":"https://example/notes.zip"}]}""",
        )
        assertNull(UpdateChecker.apkAssetUrl(release))
    }

    @Test
    fun missingOrEmptyAssetsMeansNoDownloadUrl() {
        assertNull(UpdateChecker.apkAssetUrl(JSONObject("{}")))
        assertNull(UpdateChecker.apkAssetUrl(JSONObject("""{"assets":[]}""")))
    }
}
