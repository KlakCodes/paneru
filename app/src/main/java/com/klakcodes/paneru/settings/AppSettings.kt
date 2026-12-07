package com.klakcodes.paneru.settings

import com.klakcodes.paneru.panels.ReadingDirection
import kotlin.math.roundToInt

// The Settings screen's choices. Pure Kotlin, so the rules are JVM-tested (AppSettingsTest).
// Every enum is stored by name (SharedPreferences and backups): don't rename the entries.

enum class ThemeMode { System, Light, Dark }

/** Paneru's own palette, or the wallpaper's colours (Android 12+). */
enum class ColourChoice { Paneru, Wallpaper }

/** How long the camera's glide between panels and the page slide take, as a multiple of the normal time. */
enum class AnimationSpeed(val scale: Float) {
    Slow(1.6f),
    Normal(1f),
    Fast(0.55f),
    Off(0f),
    ;

    /**
     * The multiple to use. The system's "remove animations" (animator duration scale 0) turns them off
     * whatever is chosen here. Other system scales are applied by Compose itself, so they aren't repeated.
     */
    fun durationScale(systemAnimationsOff: Boolean): Float = if (systemAnimationsOff) 0f else scale
}

/** [millis] scaled by [scale] (see [AnimationSpeed.durationScale]); 0 means move at once. */
fun scaledMillis(millis: Int, scale: Float): Int = (millis * scale).roundToInt().coerceAtLeast(0)

/** Which side of the screen a tap on the edge goes forward on. */
enum class TapZones {
    /** Right goes forward in Western comics, left in manga (the sides swap with the reading direction). */
    FollowDirection,

    /** Left always goes back and right forward, also in manga. */
    LeftGoesBack,
    ;

    /** Whether a tap on the [right] (or left) edge goes forward, reading right to left if [rtl]. */
    fun isForward(right: Boolean, rtl: Boolean): Boolean = when (this) {
        FollowDirection -> right != rtl
        LeftGoesBack -> right
    }
}

/** The direction a comic opened for the first time starts in. */
enum class NewComicDirection {
    /** The direction last chosen for any comic (people tend to read runs of manga). */
    SameAsLast,
    Western,
    Manga,
    ;

    fun resolve(last: ReadingDirection): ReadingDirection = when (this) {
        SameAsLast -> last
        Western -> ReadingDirection.LeftToRight
        Manga -> ReadingDirection.RightToLeft
    }
}

enum class BackupFrequency(val days: Long) { Daily(1), Weekly(7) }

/**
 * The settings on the Settings screen. The reader's view settings (whole pages, outlines) and the last
 * direction are kept separately in ReadingStore, as before.
 */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.System,
    val colours: ColourChoice = ColourChoice.Paneru,
    val keepScreenOn: Boolean = true,
    val volumeKeys: Boolean = false,
    val animationSpeed: AnimationSpeed = AnimationSpeed.Normal,
    val tapZones: TapZones = TapZones.FollowDirection,
    val newComicDirection: NewComicDirection = NewComicDirection.SameAsLast,
    val autoBackup: Boolean = false,
    val backupFrequency: BackupFrequency = BackupFrequency.Daily,
    /** How many automatic backups to keep: one of [KEEP_CHOICES]. */
    val backupKeep: Int = 10,
) {
    companion object {
        val KEEP_CHOICES = listOf(5, 10, 30)

        /** A keep limit from storage or a backup: one of the choices, or the default if it isn't. */
        fun validKeep(n: Long?): Int? = n?.toInt()?.takeIf { n in KEEP_CHOICES.map(Int::toLong) }
    }
}

/** An enum entry by [name], or null if there's no such entry (e.g. one from a newer version). */
inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = enumValues<E>().firstOrNull { it.name == name }
