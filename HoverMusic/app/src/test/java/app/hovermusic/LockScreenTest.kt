package app.hovermusic

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenTest {
    @Test fun bleibtNurGesperrtUndBeiMusik() {
        assertTrue(staysOpen(Intent.ACTION_SCREEN_OFF, playing = true, locked = false))
        assertFalse(staysOpen(Intent.ACTION_SCREEN_OFF, playing = false, locked = true))
        assertTrue(staysOpen(Intent.ACTION_SCREEN_ON, playing = false, locked = true))
        assertFalse(staysOpen(Intent.ACTION_SCREEN_ON, playing = true, locked = false))
        assertFalse(staysOpen(Intent.ACTION_USER_PRESENT, playing = true, locked = false))
    }
}
