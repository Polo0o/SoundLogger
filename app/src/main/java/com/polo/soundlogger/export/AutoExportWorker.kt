package com.polo.soundlogger.export

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.polo.soundlogger.data.AppDatabase
import com.polo.soundlogger.data.NightStats
import com.polo.soundlogger.data.SettingsRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Tâche de fond post-arrêt (spec §4.2/§5), unique par nuit (idempotente,
 * ExistingWorkPolicy.KEEP) : régénère le rapport HTML autonome et le CSV de la
 * nuit, puis les pousse vers GitHub (API Contents) et/ou le NAS Synology
 * (WebDAV) si ces exports sont activés dans les Réglages. Reprise automatique
 * sur échec réseau (backoff exponentiel), sans jamais envoyer de données si
 * aucun export n'est configuré (privacy).
 */
class AutoExportWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val nightId = inputData.getLong(KEY_NIGHT_ID, -1L)
        if (nightId <= 0) return Result.failure()

        val dao = AppDatabase.get(applicationContext).nightDao()
        val night = dao.nightById(nightId) ?: return Result.failure()
        if (night.endTime == null) return retryOrGiveUp("nuit non clôturée")

        val s = SettingsRepository.get(applicationContext).settings.value
        val exportEnabled = (s.githubEnabled && s.githubToken.isNotBlank()) ||
            (s.webdavEnabled && s.webdavUrl.isNotBlank())
        if (!s.reportEnabled && !exportEnabled) return Result.success()

        val samples = dao.samplesOfNight(nightId)
        val events = dao.eventsOfNight(nightId)
        val stats = NightStats.compute(samples)

        val report = if (s.reportEnabled) {
            HtmlReportGenerator.generate(applicationContext, night, samples, events, stats)
        } else null
        val csv = if (exportEnabled) CsvExporter.export(applicationContext, night, samples) else null

        if (report == null && csv == null) return Result.success()
        if (!exportEnabled) return Result.success()

        // Arborescence distante commune aux deux cibles : nights/YYYY-MM-DD/
        val date = Instant.ofEpochMilli(night.startTime).atZone(ZoneId.systemDefault()).toLocalDate()
        val remoteDir = "nights/" + date
        val errors = mutableListOf<String>()

        if (s.githubEnabled && s.githubToken.isNotBlank()) {
            try {
                val cfg = GithubUploader.Config(
                    owner = s.githubOwner.trim(), repo = s.githubRepo.trim(),
                    branch = s.githubBranch.trim(), token = s.githubToken
                )
                report?.let {
                    GithubUploader.putFile(cfg, "$remoteDir/${it.name}", it.readBytes(),
                        "Rapport nuit du $date (SoundLogger)")
                }
                csv?.let {
                    GithubUploader.putFile(cfg, "$remoteDir/${it.name}", it.readBytes(),
                        "Données nuit du $date (SoundLogger)")
                }
            } catch (e: Exception) {
                errors += "GitHub : ${e.message}"
            }
        }

        if (s.webdavEnabled && s.webdavUrl.isNotBlank()) {
            try {
                val cfg = WebdavUploader.Config(
                    baseUrl = s.webdavUrl.trim(), user = s.webdavUser, password = s.webdavPassword
                )
                report?.let { WebdavUploader.putFile(cfg, remoteDir, it.name, it.readBytes()) }
                csv?.let { WebdavUploader.putFile(cfg, remoteDir, it.name, it.readBytes()) }
            } catch (e: Exception) {
                errors += "WebDAV : ${e.message}"
            }
        }

        return if (errors.isEmpty()) Result.success()
        else retryOrGiveUp(errors.joinToString(" ; "))
    }

    private fun retryOrGiveUp(reason: String): Result =
        if (runAttemptCount < MAX_ATTEMPTS) Result.retry()
        else Result.failure(workDataOf(KEY_ERRORS to reason))

    companion object {
        const val KEY_NIGHT_ID = "night_id"
        const val KEY_ERRORS = "errors"
        private const val MAX_ATTEMPTS = 6

        /** Programme le rapport/export d'une nuit (une seule tâche par nuit, KEEP). */
        fun enqueue(context: Context, nightId: Long) {
            val request = OneTimeWorkRequestBuilder<AutoExportWorker>()
                .setInputData(workDataOf(KEY_NIGHT_ID to nightId))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30_000L, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "auto_export_$nightId", ExistingWorkPolicy.KEEP, request
            )
        }
    }
}
