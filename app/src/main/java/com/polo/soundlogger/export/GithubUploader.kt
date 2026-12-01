package com.polo.soundlogger.export

import android.util.Base64 as AndroidBase64
import java.io.IOException
import java.net.URLEncoder
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Export vers GitHub via l'API Contents (spec §5) :
 * PUT /repos/{owner}/{repo}/contents/{path}, authentifié par Personal Access
 * Token. Recommandation : PAT fine-grained limité au seul dépôt de données,
 * droit « Contents : read and write », dépôt privé (défaut Polo0o/SoundLogger-data).
 * Le fichier distant est écrasé proprement (SHA récupéré avant le PUT, un seul
 * retry en cas de conflit 422).
 */
object GithubUploader {

    data class Config(
        val owner: String,
        val repo: String,
        val branch: String,
        val token: String
    )

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Pousse (ou écrase) un fichier dans le dépôt. Lève IOException en cas d'échec. */
    fun putFile(cfg: Config, remotePath: String, content: ByteArray, message: String) {
        val created = tryPut(cfg, remotePath, content, message, currentSha(cfg, remotePath))
        if (!created) {
            // 422 : SHA obsolète (commit concurrent entre-temps) → relire et réessayer une fois.
            tryPut(cfg, remotePath, content, message, currentSha(cfg, remotePath))
        }
    }

    /** Test de connexion pour l'écran Réglages : renvoie un message explicite. */
    fun test(cfg: Config): String {
        val request = Request.Builder()
            .url("https://api.github.com/repos/" + enc(cfg.owner) + "/" + enc(cfg.repo))
            .header("Authorization", "Bearer " + cfg.token)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SoundLogger-Android")
            .get().build()
        client.newCall(request).execute().use { resp ->
            return when (resp.code) {
                200 -> "OK — dépôt accessible avec ce token"
                401 -> "Token invalide (401)"
                403 -> "Accès refusé (403) — token sans droit sur ce dépôt ?"
                404 -> "Dépôt introuvable (404) — vérifiez propriétaire/dépôt"
                else -> "HTTP " + resp.code
            }
        }
    }

    /** SHA du fichier distant, null s'il n'existe pas encore. */
    private fun currentSha(cfg: Config, remotePath: String): String? {
        val request = Request.Builder()
            .url(
                "https://api.github.com/repos/" + enc(cfg.owner) + "/" + enc(cfg.repo) +
                    "/contents/" + encPath(remotePath) + "?ref=" + enc(cfg.branch)
            )
            .header("Authorization", "Bearer " + cfg.token)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SoundLogger-Android")
            .get().build()
        client.newCall(request).execute().use { resp ->
            when (resp.code) {
                200 -> return JSONObject(resp.body?.string() ?: "{}")
                    .optString("sha").takeIf { it.isNotEmpty() }
                404 -> return null
                else -> throw IOException("GitHub GET " + remotePath + " : HTTP " + resp.code)
            }
        }
    }

    /** PUT Contents ; false si 422 (conflit de SHA), IOException sur les autres erreurs. */
    private fun tryPut(cfg: Config, remotePath: String, content: ByteArray, message: String, sha: String?): Boolean {
        val body = JSONObject()
            .put("message", message)
            .put("content", AndroidBase64.encodeToString(content, AndroidBase64.NO_WRAP))
            .put("branch", cfg.branch)
            .apply { if (sha != null) put("sha", sha) }
        val request = Request.Builder()
            .url(
                "https://api.github.com/repos/" + enc(cfg.owner) + "/" + enc(cfg.repo) +
                    "/contents/" + encPath(remotePath)
            )
            .header("Authorization", "Bearer " + cfg.token)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SoundLogger-Android")
            .put(body.toString().toRequestBody(jsonMedia))
            .build()
        client.newCall(request).execute().use { resp ->
            return when (resp.code) {
                200, 201 -> true
                422 -> false
                401, 403 -> throw IOException("GitHub PUT : auth refusée (HTTP " + resp.code + ")")
                404 -> throw IOException("GitHub PUT : dépôt/branche introuvable (404)")
                else -> throw IOException(
                    "GitHub PUT " + remotePath + " : HTTP " + resp.code + " — " +
                        (resp.body?.string() ?: "").take(200)
                )
            }
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun encPath(p: String): String = p.split("/").joinToString("/") { enc(it) }
}
