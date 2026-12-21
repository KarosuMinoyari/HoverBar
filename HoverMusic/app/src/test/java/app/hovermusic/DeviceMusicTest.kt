package app.hovermusic

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceMusicTest {
    @Test
    fun targetNameIsReadableByThePc() {
        assertEquals("Künstler - Titel.mp3", DeviceMusic.targetName("Künstler", "Titel", "MP3"))
        assertEquals("A B - C D.m4a", DeviceMusic.targetName("A/B", "C:D", "m4a"))
        assertEquals("Nur Titel.mp3", DeviceMusic.targetName("", "Nur Titel", "mp3"))
        assertEquals("Song.mp3", DeviceMusic.targetName("", "", "mp3"))
    }

    @Test
    fun unknownArtistIsEmpty() {
        assertEquals("", DeviceMusic.clean("<unknown>"))
        assertEquals("", DeviceMusic.clean(null))
        assertEquals("X", DeviceMusic.clean("X"))
    }
}
