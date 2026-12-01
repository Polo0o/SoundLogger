package com.polo.soundlogger.data

import android.content.Context
import com.polo.soundlogger.detection.DetectionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Réglages de l'app (spec §4.4), persistés en SharedPreferences.
 * - windowMs : hop de mesure, 100–1000 ms (défaut 250 ms, spec §2.2)
 * - calibrationOffsetDb : offset de calibration du micro (dB), réglable
 *   finement avec un sonomètre de référence (spec §2.1)
 * - paramètres de détection d'événements (spec §3 / §4.1, invariants AGENTS.md)
 * - reportEnabled : rapport HTML autonome généré à l'arrêt (spec §4.2/§5)
 * - export auto opt-in (spec §5) : GitHub (API Contents) et/ou WebDAV Synology.
 *   Identifiants stockés localement (privacy : aucune donnée ne quitte
 *   l'appareil sans configuration explicite ; désactivé par défaut).
 */
data class AppSettings(
    val windowMs: Int = 250,
    val calibrationOffsetDb: Double = 90.0,
    val detectionMode: DetectionMode = DetectionMode.DEFERRED_RELATIVE,
    val absoluteThresholdDb: Double = 55.0,
    val deltaDb: Double = 10.0,
    val minAboveDurationMs: Long = 500,
    val calmDurationMs: Long = 10_000,
    val autoStartEnabled: Boolean = false,
    val autoStartMinutes: Int = 23 * 60,
    val autoStopMinutes: Int = 7 * 60,
    /** 0 = illimité (défaut, spec §5). */
    val retentionNights: Int = 0,
    /** Rapport HTML autonome à l'arrêt de l'enregistrement (spec §4.2). */
    val reportEnabled: Boolean = true,
    /** Export auto GitHub (opt-in) : dépôt par défaut recommandé privé. */
    val githubEnabled: Boolean = false,
    val githubOwner: String = "Polo0o",
    val githubRepo: String = "SoundLogger-data",
    val githubBranch: String = "main",
    val githubToken: String = "",
    /** Export auto NAS Synology via WebDAV (opt-in). */
    val webdavEnabled: Boolean = false,
    val webdavUrl: String = "",
    val webdavUser: String = "",
    val webdavPassword: String = ""
)

class SettingsRepository private constructor(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    fun update(block: AppSettings.() -> AppSettings) {
        val next = _settings.value.block()
        _settings.value = next
        prefs.edit().apply {
            putInt(KEY_WINDOW_MS, next.windowMs)
            putLong(KEY_CALIBRATION, next.calibrationOffsetDb.toBits())
            putString(KEY_MODE, next.detectionMode.name)
            putLong(KEY_ABS_THRESHOLD, next.absoluteThresholdDb.toBits())
            putLong(KEY_DELTA, next.deltaDb.toBits())
            putLong(KEY_MIN_ABOVE, next.minAboveDurationMs)
            putLong(KEY_CALM, next.calmDurationMs)
            putBoolean(KEY_AUTO_ENABLED, next.autoStartEnabled)
            putInt(KEY_AUTO_START, next.autoStartMinutes)
            putInt(KEY_AUTO_STOP, next.autoStopMinutes)
            putInt(KEY_RETENTION, next.retentionNights)
            putBoolean(KEY_REPORT_ENABLED, next.reportEnabled)
            putBoolean(KEY_GH_ENABLED, next.githubEnabled)
            putString(KEY_GH_OWNER, next.githubOwner)
            putString(KEY_GH_REPO, next.githubRepo)
            putString(KEY_GH_BRANCH, next.githubBranch)
            putString(KEY_GH_TOKEN, next.githubToken)
            putBoolean(KEY_WEBDAV_ENABLED, next.webdavEnabled)
            putString(KEY_WEBDAV_URL, next.webdavUrl)
            putString(KEY_WEBDAV_USER, next.webdavUser)
            putString(KEY_WEBDAV_PASSWORD, next.webdavPassword)
            apply()
        }
    }

    private fun load(): AppSettings = AppSettings(
        windowMs = prefs.getInt(KEY_WINDOW_MS, 250).coerceIn(100, 1000),
        calibrationOffsetDb = Double.fromBits(prefs.getLong(KEY_CALIBRATION, 90.0.toBits())),
        detectionMode = runCatching { DetectionMode.valueOf(prefs.getString(KEY_MODE, "") ?: "") }
            .getOrDefault(DetectionMode.DEFERRED_RELATIVE),
        absoluteThresholdDb = Double.fromBits(prefs.getLong(KEY_ABS_THRESHOLD, 55.0.toBits())),
        deltaDb = Double.fromBits(prefs.getLong(KEY_DELTA, 10.0.toBits())),
        minAboveDurationMs = prefs.getLong(KEY_MIN_ABOVE, 500),
        calmDurationMs = prefs.getLong(KEY_CALM, 10_000),
        autoStartEnabled = prefs.getBoolean(KEY_AUTO_ENABLED, false),
        autoStartMinutes = prefs.getInt(KEY_AUTO_START, 23 * 60),
        autoStopMinutes = prefs.getInt(KEY_AUTO_STOP, 7 * 60),
        retentionNights = prefs.getInt(KEY_RETENTION, 0),
        reportEnabled = prefs.getBoolean(KEY_REPORT_ENABLED, true),
        githubEnabled = prefs.getBoolean(KEY_GH_ENABLED, false),
        githubOwner = prefs.getString(KEY_GH_OWNER, "Polo0o") ?: "Polo0o",
        githubRepo = prefs.getString(KEY_GH_REPO, "SoundLogger-data") ?: "SoundLogger-data",
        githubBranch = prefs.getString(KEY_GH_BRANCH, "main") ?: "main",
        githubToken = prefs.getString(KEY_GH_TOKEN, "") ?: "",
        webdavEnabled = prefs.getBoolean(KEY_WEBDAV_ENABLED, false),
        webdavUrl = prefs.getString(KEY_WEBDAV_URL, "") ?: "",
        webdavUser = prefs.getString(KEY_WEBDAV_USER, "") ?: "",
        webdavPassword = prefs.getString(KEY_WEBDAV_PASSWORD, "") ?: ""
    )

    companion object {
        private const val PREFS_NAME = "soundlogger_settings"
        private const val KEY_WINDOW_MS = "window_ms"
        private const val KEY_CALIBRATION = "calibration_offset_db"
        private const val KEY_MODE = "detection_mode"
        private const val KEY_ABS_THRESHOLD = "absolute_threshold_db"
        private const val KEY_DELTA = "delta_db"
        private const val KEY_MIN_ABOVE = "min_above_ms"
        private const val KEY_CALM = "calm_ms"
        private const val KEY_AUTO_ENABLED = "auto_start_enabled"
        private const val KEY_AUTO_START = "auto_start_minutes"
        private const val KEY_AUTO_STOP = "auto_stop_minutes"
        private const val KEY_RETENTION = "retention_nights"
        private const val KEY_REPORT_ENABLED = "report_enabled"
        private const val KEY_GH_ENABLED = "github_enabled"
        private const val KEY_GH_OWNER = "github_owner"
        private const val KEY_GH_REPO = "github_repo"
        private const val KEY_GH_BRANCH = "github_branch"
        private const val KEY_GH_TOKEN = "github_token"
        private const val KEY_WEBDAV_ENABLED = "webdav_enabled"
        private const val KEY_WEBDAV_URL = "webdav_url"
        private const val KEY_WEBDAV_USER = "webdav_user"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"

        @Volatile private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                SettingsRepository(context.applicationContext).also { instance = it }
            }
    }
}
