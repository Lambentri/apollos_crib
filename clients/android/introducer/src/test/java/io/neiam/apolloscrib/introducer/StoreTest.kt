package io.neiam.apolloscrib.introducer

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreTest {
    private val store = Store(ApplicationProvider.getApplicationContext())

    @Test
    fun `a sign-on can be finished once`() {
        store.startSso("https://a.example", "verifier")
        assertEquals("https://a.example" to "verifier", store.takeSso())
        assertNull(store.takeSso())
    }

    @Test
    fun `a corrected broker is the server's it was corrected for`() {
        store.signedIn("https://a.example", "one")
        store.broker = Broker("mqtt.lan", 8883, true)

        store.signedIn("https://a.example", "two")
        assertEquals(Broker("mqtt.lan", 8883, true), store.broker)

        store.signedIn("https://b.example", "three")
        assertNull(store.broker)
    }

    @Test
    fun `signing out keeps the server and nothing else`() {
        store.signedIn("https://a.example", "one")
        store.broker = Broker("mqtt.lan", 1883, false)
        store.signOut()
        assertNull(store.token)
        assertNull(store.broker)
        assertEquals("https://a.example", store.server)
    }
}
