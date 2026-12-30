package com.rajdipdhar.frontlit.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rajdipdhar.frontlit.capture.ShotPlan
import com.rajdipdhar.frontlit.face.FaceFilters
import com.rajdipdhar.frontlit.film.FilmLooks
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

enum class FlashMode { Off, Auto, On }

/** The colour of the screen light. White is neutral; the others flatter or correct skin. */
enum class LightTone(val argb: Long) { White(0xFFFFFFFF), Warm(0xFFFFE3C2), Rose(0xFFFFDDE0) }

/** Photo shape, as short edge / long edge. */
enum class Shape(val ratio: Float, val label: String) { Classic(3f / 4f, "3:4"), Tall(9f / 16f, "9:16"), Square(1f, "1:1") }

data class Settings(
    val plan: ShotPlan = ShotPlan(count = 1, gapSeconds = 3, delaySeconds = 0),
    val flash: FlashMode = FlashMode.Auto,
    val lightTone: LightTone = LightTone.White,
    val shape: Shape = Shape.Classic,
    val lookId: String = FilmLooks.ORIGINAL_ID,
    val lookAmount: Float = 1f,
    /** The face filter, or null for none. */
    val filterId: String? = null,
    /** Background blur in portrait, 0..1. */
    val blur: Float = 0.6f,
    val slowdown: Int = 4,
    val mirror: Boolean = true,
    val grid: Boolean = false,
    val sounds: Boolean = true,
    val haptics: Boolean = true,
)

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    val settings: Flow<Settings> = context.store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::read)

    suspend fun save(value: Settings) {
        try {
            context.store.edit { p ->
                p[COUNT] = value.plan.count
                p[GAP] = value.plan.gapSeconds
                p[DELAY] = value.plan.delaySeconds
                p[FLASH] = value.flash.name
                p[TONE] = value.lightTone.name
                p[SHAPE] = value.shape.name
                p[LOOK] = value.lookId
                p[AMOUNT] = value.lookAmount
                p[FILTER] = value.filterId.orEmpty()
                p[BLUR] = value.blur
                p[SLOWDOWN] = value.slowdown
                p[MIRROR] = value.mirror
                p[GRID] = value.grid
                p[SOUNDS] = value.sounds
                p[HAPTICS] = value.haptics
            }
        } catch (_: IOException) {
            // A full disk should not stop the camera; the choice still holds until the app closes.
        }
    }

    private fun read(p: Preferences): Settings {
        val d = Settings()
        return Settings(
            plan = ShotPlan(p[COUNT] ?: d.plan.count, p[GAP] ?: d.plan.gapSeconds, p[DELAY] ?: d.plan.delaySeconds).sanitized(),
            flash = pick(p[FLASH], d.flash),
            lightTone = pick(p[TONE], d.lightTone),
            shape = pick(p[SHAPE], d.shape),
            lookId = FilmLooks.byId(p[LOOK]).id,
            lookAmount = (p[AMOUNT] ?: d.lookAmount).coerceIn(0f, 1f),
            filterId = FaceFilters.byId(p[FILTER])?.id,
            blur = (p[BLUR] ?: d.blur).coerceIn(0f, 1f),
            slowdown = p[SLOWDOWN] ?: d.slowdown,
            mirror = p[MIRROR] ?: d.mirror,
            grid = p[GRID] ?: d.grid,
            sounds = p[SOUNDS] ?: d.sounds,
            haptics = p[HAPTICS] ?: d.haptics,
        )
    }

    private inline fun <reified T : Enum<T>> pick(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        val BLUR = floatPreferencesKey("blur")
        val COUNT = intPreferencesKey("count")
        val GAP = intPreferencesKey("gap")
        val DELAY = intPreferencesKey("delay")
        val FLASH = stringPreferencesKey("flash")
        val TONE = stringPreferencesKey("tone")
        val SHAPE = stringPreferencesKey("shape")
        val LOOK = stringPreferencesKey("look")
        val AMOUNT = floatPreferencesKey("amount")
        val FILTER = stringPreferencesKey("filter")
        val SLOWDOWN = intPreferencesKey("slowdown")
        val MIRROR = booleanPreferencesKey("mirror")
        val GRID = booleanPreferencesKey("grid")
        val SOUNDS = booleanPreferencesKey("sounds")
        val HAPTICS = booleanPreferencesKey("haptics")
    }
}
