package dev.caraalink.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AaIdentityTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun bundledIdentityLoadsFromAssets() {
        val loaded = AaIdentity.load(app)
        assertTrue(loaded.chain.isNotEmpty())
        assertSame(loaded.chain.first(), loaded.leaf)
        assertEquals("RSA", loaded.key.algorithm)
        assertTrue(loaded.source.contains("headunit.crt"))
        assertTrue(loaded.describe().contains("headunit.crt"))
    }

    @Test
    fun loaderBuildsTlsContextsAndCaches() {
        val loaded = AaIdentity.load(app)
        assertEquals("TLS", loaded.sslContext.protocol)
        assertNotNull(loaded.sslContextLeafOnly)
        assertSame(loaded, AaIdentity.load(app))
        assertTrue(AaIdentity.isAvailable(app))
    }

    @Test
    fun fingerprintIsColonSeparatedSha256Hex() {
        val loaded = AaIdentity.load(app)
        assertTrue(AaIdentity.fingerprint(loaded.leaf).matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
    }
}
