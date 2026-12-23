package io.neiam.apolloscrib.introducer

import android.net.Uri
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PairingLinkTest {
    // As the server writes it: form encoding, so a space is a plus.
    private val link = "apolloscrib://ankyra?host=ac.neiam.org&pass=a%2Bb%26c&port=1883&tls=0" +
        "&topic=Front+Door+%26+Back&user=dff93bf2"

    @Test
    fun `reads the broker the server guessed`() {
        assertEquals(Broker("ac.neiam.org", 1883, false), PairingLink.broker(link))
    }

    @Test
    fun `a corrected broker changes the broker and nothing else`() {
        val uri = Uri.parse(PairingLink.withBroker(link, Broker("mqtt.lan", 8883, true)))

        assertEquals("apolloscrib", uri.scheme)
        assertEquals("ankyra", uri.host)
        assertEquals("mqtt.lan", uri.getQueryParameter("host"))
        assertEquals("8883", uri.getQueryParameter("port"))
        assertEquals("1", uri.getQueryParameter("tls"))
        assertEquals("dff93bf2", uri.getQueryParameter("user"))
        assertEquals("a+b&c", uri.getQueryParameter("pass"))
        assertEquals("Front Door & Back", uri.getQueryParameter("topic"))
    }

    @Test
    fun `the code says the link and has its quiet zone`() {
        val matrix = qrMatrix(link)
        val (left, top, size) = matrix.enclosingRectangle.toList()
        assertEquals(4, left)
        assertEquals(4, top)

        val modules = BitMatrix(size)
        for (y in 0 until size) for (x in 0 until size) {
            if (matrix[x + left, y + top]) modules.set(x, y)
        }
        assertEquals(link, Decoder().decode(modules).text)
    }
}
