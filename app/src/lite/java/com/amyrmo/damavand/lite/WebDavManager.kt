package com.amyrmo.damavand.lite

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL

/**
 * The WebDAV backup config (1.0.5, PattNG's WebDavConfig):
 * base URL, optional Basic-auth credentials, remote path
 * (default "backups"), timeout.
 */
data class WebDavConfig(
    val baseUrl: String,
    val username: String? = null,
    val password: String? = null,
    val remotePath: String = "backups",
    val timeoutSeconds: Long = 30,
)

/**
 * WebDAV backup (1.0.5, PattNG's WebDavManager + BackupViewModel):
 * upload the JSON backup bundle to the configured server and
 * download it back. No list method — the remote name is fixed,
 * like PattNG's backup_ng.zip.
 *
 * The app has no OkHttp (HttpFetch is HttpURLConnection), so this
 * uses HttpURLConnection directly: MKCOL for parent dirs
 * (best-effort, 201/405/409 all mean "exists"), PUT for the
 * upload, GET for the download, HTTP Basic auth when a username
 * is set.
 */
object WebDavManager {

    const val BACKUP_FILE_NAME = "damavand-backup.json"

    private fun remoteUrl(config: WebDavConfig, fileName: String): String {
        val base = config.baseUrl.trimEnd('/')
        val path = config.remotePath.trim().trim('/').ifEmpty { "backups" }
        return "$base/$path/$fileName"
    }

    private fun authHeader(config: WebDavConfig): String? {
        val user = config.username.orEmpty()
        if (user.isEmpty()) return null
        val raw = "$user:${config.password.orEmpty()}"
        return "Basic " + Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun open(config: WebDavConfig, url: String, method: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        val timeoutMs = (config.timeoutSeconds * 1000).toInt().coerceAtLeast(5_000)
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        authHeader(config)?.let { conn.setRequestProperty("Authorization", it) }
        return conn
    }

    /** MKCOL each parent dir (best-effort — any failure just means the PUT may fail). */
    private fun ensureRemoteDirs(config: WebDavConfig) {
        val parts = config.remotePath.trim().trim('/').split("/").filter { it.isNotEmpty() }
        var prefix = config.baseUrl.trimEnd('/')
        for (part in parts) {
            prefix += "/$part"
            try {
                val conn = open(config, prefix, "MKCOL")
                conn.connect()
                val code = conn.responseCode
                conn.disconnect()
                // 201 created, 405/409 already exists — all fine.
                if (code !in listOf(200, 201, 204, 405, 409)) return
            } catch (_: Exception) {
                return
            }
        }
    }

    fun uploadBackup(config: WebDavConfig, text: String): Boolean {
        if (config.baseUrl.isBlank()) return false
        return try {
            ensureRemoteDirs(config)
            val conn = open(config, remoteUrl(config, BACKUP_FILE_NAME), "PUT")
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        } catch (_: Exception) {
            false
        }
    }

    fun downloadBackup(config: WebDavConfig): String? {
        if (config.baseUrl.isBlank()) return null
        return try {
            val conn = open(config, remoteUrl(config, BACKUP_FILE_NAME), "GET")
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return null
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            conn.disconnect()
            text
        } catch (_: Exception) {
            null
        }
    }
}
