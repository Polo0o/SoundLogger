package com.polo.soundlogger.export

import android.util.Base64 as AndroidBase64
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Export WebDAV vers un NAS Synology (spec §5) : paquet « WebDAV Server » du
 * DSM (port 5005 http / 5006 https), authentification Basic. MKCOL récursif du
 * dossier distant puis PUT du fichier. OkHttp est requis car
 * HttpURLConnection ne supporte pas la méthode MKCOL.
 * Limite : certificat https auto-signé non accepté (utiliser http sur le LAN
 * local ou un certificat valide, ex. Let's Encrypt du DSM).
 */
object WebdavUploader {

    data class Config(
        val baseUrl: String,   // ex. http://192.168.1.10:5005/SoundLogger
        val user: String,
        val password: String
    )

    private val octetStream = "application/octet-stream".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Pousse un fichier dans [remoteDir] (créé au besoin, style mkdir -p). */
    fun putFile(cfg: Config, remoteDir: String, fileName: String, content: ByteArray) {
        mkcolAll(cfg, remoteDir)
        put(cfg, cfg.baseUrl.trimEnd('/') + "/" + remoteDir.trim('/') + "/" + fileName, content)
    }

    /** Test de connexion pour l'écran Réglages : PUT d'un petit fichier test à la racine. */
    fun test(cfg: Config): String {
        return try {
            put(cfg, cfg.baseUrl.trimEnd('/') + "/soundlogger_test.txt", "ok".toByteArray())
            "OK — serveur WebDAV accessible"
        } catch (e: Exception) {
            e.message ?: "Erreur inconnue"
        }
    }

    private fun put(cfg: Config, url: String, content: ByteArray) {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", basicAuth(cfg))
            .put(content.toRequestBody(octetStream))
            .build()
        client.newCall(request).execute().use { resp ->
            when (resp.code) {
                200, 201, 204 -> Unit
                401 -> throw IOException("WebDAV : authentification refusée (401)")
                403 -> throw IOException("WebDAV : accès interdit (403)")
                409 -> throw IOException("WebDAV : dossier parent manquant (409)")
                else -> throw IOException("WebDAV PUT : HTTP " + resp.code)
            }
        }
    }

    /** MKCOL récursif (mkdir -p) : 201 = créé, 405 = existe déjà. */
    private fun mkcolAll(cfg: Config, remoteDir: String) {
        val base = cfg.baseUrl.trimEnd('/')
        val segments = remoteDir.trim('/').split('/').filter { it.isNotEmpty() }
        var current = base
        for (seg in segments) {
            current += "/" + seg
            val request = Request.Builder()
                .url(current)
                .header("Authorization", basicAuth(cfg))
                .method("MKCOL", null)
                .build()
            client.newCall(request).execute().use { resp ->
                when (resp.code) {
                    201, 405 -> Unit
                    301, 302, 307 -> throw IOException(
                        "WebDAV : redirection HTTP " + resp.code + " — vérifiez l'URL (http/https, port)"
                    )
                    else -> throw IOException("WebDAV MKCOL " + current + " : HTTP " + resp.code)
                }
            }
        }
    }

    private fun basicAuth(cfg: Config): String =
        "Basic " + AndroidBase64.encodeToString(
            (cfg.user + ":" + cfg.password).toByteArray(Charsets.UTF_8),
            AndroidBase64.NO_WRAP
        )
}
