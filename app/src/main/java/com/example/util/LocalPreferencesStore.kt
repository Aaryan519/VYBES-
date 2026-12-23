package com.example.util

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.vybesPrefsDataStore by preferencesDataStore(name = "vybes_app_preferences")

data class LocalAppPreferences(
    val darkTheme: Boolean = true,
    val language: String = "English",
    val reduceMotion: Boolean = false,
    val highContrast: Boolean = false,
    val captionsEnabled: Boolean = true,
    val dataSaver: Boolean = false,
    val autoplayVideos: Boolean = true,
    val dailyGoalMinutes: Int = 60,
    val screenTimeTodayMinutes: Int = 0
)

/**
 * Real device-local preferences and active in-app screen-time tracker backed by DataStore.
 */
class LocalPreferencesStore(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val LANGUAGE = stringPreferencesKey("language")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val CAPTIONS_ENABLED = booleanPreferencesKey("captions_enabled")
        val DATA_SAVER = booleanPreferencesKey("data_saver")
        val AUTOPLAY_VIDEOS = booleanPreferencesKey("autoplay_videos")
        val DAILY_GOAL_MIN = intPreferencesKey("daily_goal_min")
        val SCREEN_TIME_DATE = stringPreferencesKey("screen_time_date")
        val SCREEN_TIME_SECONDS = longPreferencesKey("screen_time_seconds")
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    val preferences: Flow<LocalAppPreferences> = context.vybesPrefsDataStore.data.map { prefs ->
        val storedDate = prefs[Keys.SCREEN_TIME_DATE]
        val secondsToday = if (storedDate == todayKey()) prefs[Keys.SCREEN_TIME_SECONDS] ?: 0L else 0L
        LocalAppPreferences(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            language = prefs[Keys.LANGUAGE] ?: "English",
            reduceMotion = prefs[Keys.REDUCE_MOTION] ?: false,
            highContrast = prefs[Keys.HIGH_CONTRAST] ?: false,
            captionsEnabled = prefs[Keys.CAPTIONS_ENABLED] ?: true,
            dataSaver = prefs[Keys.DATA_SAVER] ?: false,
            autoplayVideos = prefs[Keys.AUTOPLAY_VIDEOS] ?: true,
            dailyGoalMinutes = prefs[Keys.DAILY_GOAL_MIN] ?: 60,
            screenTimeTodayMinutes = (secondsToday / 60L).toInt()
        )
    }

    suspend fun addActiveSeconds(deltaSeconds: Long) {
        if (deltaSeconds <= 0L) return
        val today = todayKey()
        context.vybesPrefsDataStore.edit { prefs ->
            val currentDate = prefs[Keys.SCREEN_TIME_DATE]
            val prev = if (currentDate == today) prefs[Keys.SCREEN_TIME_SECONDS] ?: 0L else 0L
            prefs[Keys.SCREEN_TIME_DATE] = today
            prefs[Keys.SCREEN_TIME_SECONDS] = prev + deltaSeconds
        }
    }

    suspend fun setBoolean(keyName: String, value: Boolean) {
        context.vybesPrefsDataStore.edit { prefs ->
            when (keyName) {
                "darkTheme" -> prefs[Keys.DARK_THEME] = value
                "reduceMotion" -> prefs[Keys.REDUCE_MOTION] = value
                "highContrast" -> prefs[Keys.HIGH_CONTRAST] = value
                "captionsEnabled" -> prefs[Keys.CAPTIONS_ENABLED] = value
                "dataSaver" -> prefs[Keys.DATA_SAVER] = value
                "autoplayVideos" -> prefs[Keys.AUTOPLAY_VIDEOS] = value
            }
        }
    }

    suspend fun setLanguage(language: String) {
        context.vybesPrefsDataStore.edit { it[Keys.LANGUAGE] = language }
    }

    suspend fun setDailyGoalMinutes(minutes: Int) {
        context.vybesPrefsDataStore.edit { it[Keys.DAILY_GOAL_MIN] = minutes.coerceIn(15, 480) }
    }
}
