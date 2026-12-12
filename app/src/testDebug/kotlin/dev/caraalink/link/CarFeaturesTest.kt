package dev.caraalink.link

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarFeaturesTest {

    private val features = CarFeatures(RuntimeEnvironment.getApplication())

    private fun replyJson(cmd: Int): JSONObject =
        JSONObject(String(features.replyBody(cmd) ?: ByteArray(0), Charsets.UTF_8))

    @Test
    fun gpsReplyReportsNoFixBeforeAnyLocationArrives() {
        val body = features.replyBody(CarFeatures.QUERY_GPS)
        assertNotNull(body)
        assertFalse(replyJson(CarFeatures.QUERY_GPS).optBoolean("status"))
    }

    @Test
    fun networkReplyReportsOnlineStatusAsZeroOrOne() {
        val json = replyJson(CarFeatures.CHECK_NETWORK)
        assertTrue(json.has("status"))
        val status = json.optInt("status")
        assertTrue("status was $status", status == 0 || status == 1)
    }

    @Test
    fun unknownCommandsHaveNoReplyBody() {
        assertNull(features.replyBody(0x999))
        assertEquals("{}", JSONObject().toString())
    }
}
