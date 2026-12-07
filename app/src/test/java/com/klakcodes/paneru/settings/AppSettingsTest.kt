package com.klakcodes.paneru.settings

import com.klakcodes.paneru.panels.ReadingDirection.LeftToRight
import com.klakcodes.paneru.panels.ReadingDirection.RightToLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class AppSettingsTest {

    @Test
    fun `defaults are today's behaviour`() {
        val d = AppSettings()
        assertEquals(ThemeMode.System, d.theme)
        assertEquals(ColourChoice.Paneru, d.colours)
        assertTrue(d.keepScreenOn)
        assertFalse(d.volumeKeys)
        assertEquals(AnimationSpeed.Normal, d.animationSpeed)
        assertEquals(TapZones.FollowDirection, d.tapZones)
        assertEquals(NewComicDirection.SameAsLast, d.newComicDirection)
        assertFalse(d.autoBackup)
    }

    @Test
    fun `tap zones follow the reading direction, or keep left as back`() {
        // Western: right goes forward either way.
        assertTrue(TapZones.FollowDirection.isForward(right = true, rtl = false))
        assertFalse(TapZones.FollowDirection.isForward(right = false, rtl = false))
        assertTrue(TapZones.LeftGoesBack.isForward(right = true, rtl = false))
        // Manga: the sides swap, unless left always goes back.
        assertTrue(TapZones.FollowDirection.isForward(right = false, rtl = true))
        assertFalse(TapZones.FollowDirection.isForward(right = true, rtl = true))
        assertTrue(TapZones.LeftGoesBack.isForward(right = true, rtl = true))
        assertFalse(TapZones.LeftGoesBack.isForward(right = false, rtl = true))
    }

    @Test
    fun `new comics start in the chosen direction`() {
        assertEquals(RightToLeft, NewComicDirection.SameAsLast.resolve(RightToLeft))
        assertEquals(LeftToRight, NewComicDirection.SameAsLast.resolve(LeftToRight))
        assertEquals(LeftToRight, NewComicDirection.Western.resolve(RightToLeft))
        assertEquals(RightToLeft, NewComicDirection.Manga.resolve(LeftToRight))
    }

    @Test
    fun `animation speed scales the glides, and the system can turn them off`() {
        assertEquals(380, scaledMillis(380, AnimationSpeed.Normal.durationScale(false)))
        assertTrue(scaledMillis(380, AnimationSpeed.Slow.durationScale(false)) > 380)
        assertTrue(scaledMillis(380, AnimationSpeed.Fast.durationScale(false)) < 380)
        assertEquals(0, scaledMillis(380, AnimationSpeed.Off.durationScale(false)))
        for (speed in AnimationSpeed.entries) assertEquals(0, scaledMillis(300, speed.durationScale(systemAnimationsOff = true)))
    }

    @Test
    fun `keep limits must be one of the choices`() {
        for (n in AppSettings.KEEP_CHOICES) assertEquals(n, AppSettings.validKeep(n.toLong()))
        assertNull(AppSettings.validKeep(7))
        assertNull(AppSettings.validKeep(0))
        assertNull(AppSettings.validKeep(null))
    }

    @Test
    fun `unknown enum names give null`() {
        assertEquals(ThemeMode.Dark, enumOrNull<ThemeMode>("Dark"))
        assertNull(enumOrNull<ThemeMode>("dark"))
        assertNull(enumOrNull<ThemeMode>(null))
    }

    private val zone = ZoneOffset.UTC
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).toInstant(zone).toEpochMilli()
    private val now = at(2026, 12, 7, 15, 0)

    @Test
    fun `backup times are told the friendly way`() {
        assertEquals("today 09:12", BackupStatusText.time(at(2026, 12, 7, 9, 12), now, zone))
        assertEquals("yesterday 21:40", BackupStatusText.time(at(2026, 12, 6, 21, 40), now, zone))
        assertEquals("3 Dec 09:05", BackupStatusText.time(at(2026, 12, 3, 9, 5), now, zone))
        assertEquals("30 Dec 2025 18:00", BackupStatusText.time(at(2025, 12, 30, 18, 0), now, zone))
    }

    @Test
    fun `the backup status says what happened last`() {
        assertEquals(listOf("No backups yet."), BackupStatusText.describe(AutoBackupState(), now, zone))
        val ok = AutoBackupState(folderUri = "t").succeeded(at(2026, 12, 7, 9, 12), "f")
        assertEquals(listOf("Last backup: today 09:12"), BackupStatusText.describe(ok, now, zone))
        val checked = ok.copy(lastCheckedAt = at(2026, 12, 7, 10, 0))
        assertEquals(
            listOf("Last backup: today 09:12", "Checked today 10:00: nothing had changed."),
            BackupStatusText.describe(checked, now, zone),
        )
        val failing = ok.failed(at(2026, 12, 7, 11, 0), "Paneru can't reach the backup folder any more. Choose it again.")
        assertEquals(
            listOf("Couldn't back up: Paneru can't reach the backup folder any more. Choose it again.", "Last good backup: today 09:12"),
            BackupStatusText.describe(failing, now, zone),
        )
    }

    @Test
    fun `one notification after three failures in a row, and none again until it works`() {
        var s = AutoBackupState()
        s = s.failed(1, "x").failed(2, "x")
        assertFalse(s.shouldNotify)
        s = s.failed(3, "x")
        assertTrue(s.shouldNotify)
        s = s.copy(failureNotified = true).failed(4, "x")
        assertFalse(s.shouldNotify)
        s = s.succeeded(5, "f")
        assertFalse(s.isFailing)
        assertEquals(0, s.failures)
        assertFalse(s.failureNotified)
    }
}
