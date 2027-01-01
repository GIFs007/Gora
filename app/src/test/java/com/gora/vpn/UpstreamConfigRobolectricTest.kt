package com.gora.vpn

import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.data.transfer.UpstreamConfigCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpstreamConfigRobolectricTest {

    @Test
    fun `export and reimport round trip omits license key`() {
        val original = WarpAccount(
            deviceId = "dev-roundtrip-1",
            token = "tok-secret-value",
            privateKey = "priv-key-base64",
            publicKey = "pub-key-base64",
            peerPublicKey = "peer-pub-base64",
            defaultEndpoint = "162.159.198.2:443",
            ipv4 = "172.16.0.2",
            ipv6 = "2606:4700:110::2",
            accountType = "unlimited",
            licenseKey = "SHOULD-NOT-BE-EXPORTED"
        )
        val exported = UpstreamConfigCodec.exportConfig(original, endpointV4 = "162.159.198.2")
        assertTrue(exported.endsWith("\n"))
        assertFalse("Exported config must never include license key", exported.contains("SHOULD-NOT-BE-EXPORTED"))
        assertFalse("Exported config must not contain license_key field", exported.contains("license_key"))

        val reimported = UpstreamConfigCodec.importConfig(exported)
        assertTrue(reimported is UpstreamConfigCodec.ImportResult.Success)
        val acct = (reimported as UpstreamConfigCodec.ImportResult.Success).config.account
        assertEquals(original.deviceId, acct.deviceId)
        assertEquals(original.token, acct.token)
        assertEquals(original.privateKey, acct.privateKey)
        assertEquals(original.peerPublicKey, acct.peerPublicKey)
        assertEquals(original.ipv4, acct.ipv4)
        assertEquals(original.ipv6, acct.ipv6)
        assertEquals(null, acct.licenseKey)
    }
}
