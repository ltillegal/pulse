package com.ludens.pulse.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.net.URL

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String,
    val sha256: String
)

/// Checks a small public manifest and installs the APK it points to.
object UpdateCenter {
    private const val ENDPOINT = "https://raw.githubusercontent.com/ltillegal/pulse-builds/main/latest.json"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    private var lastCheckAt = 0L

    sealed interface State {
        data object Unknown : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: UpdateInfo) : State
        data object Downloading : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Unknown)
    val state: StateFlow<State> = _state

    suspend fun check(force: Boolean = false) {
        if (!force && _state.value is State.Available) return
        val now = System.currentTimeMillis()
        if (!force && lastCheckAt != 0L && now - lastCheckAt < CHECK_INTERVAL_MS) return
        lastCheckAt = now
        _state.value = State.Checking
        val info = runCatching { fetchLatest() }.getOrNull()
        _state.value = when {
            info == null -> State.Failed("")
            info.versionCode > com.ludens.pulse.BuildConfig.VERSION_CODE -> State.Available(info)
            else -> State.UpToDate
        }
    }

    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) {
        _state.value = State.Downloading
        val file = runCatching { download(context, info) }.getOrNull()
        if (file == null) {
            _state.value = State.Failed("download")
            return
        }
        // Refuse an APK whose digest or signing certificate does not match the manifest/current app.
        if (!verifyChecksum(file, info.sha256)) {
            file.delete()
            _state.value = State.Failed("download")
            return
        }
        if (!sameSigner(context, file)) {
            file.delete()
            _state.value = State.Failed("signature")
            return
        }
        _state.value = State.Available(info)
        install(context, file)
    }

    private fun verifyChecksum(file: File, expected: String): Boolean {
        if (expected.length != 64) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expected, ignoreCase = true)
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun sameSigner(context: Context, file: File): Boolean {
        // Package archive parsing of v2-only APKs needs API 28+; on older versions the
        // SHA-256 from the manifest is the integrity check.
        if (Build.VERSION.SDK_INT < 28) return true
        return runCatching {
            val archive = context.packageManager.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES
            ) ?: return false
            val current = context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            val archiveCertificates = archive.signingInfo?.apkContentsSigners
                ?.map { it.toByteArray().toList() }?.toSet() ?: return false
            val currentCertificates = current.signingInfo?.apkContentsSigners
                ?.map { it.toByteArray().toList() }?.toSet() ?: return false
            archiveCertificates == currentCertificates
        }.getOrDefault(false)
    }

    private suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        try {
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            UpdateInfo(
                versionCode = json.getInt("versionCode"),
                versionName = json.getString("versionName"),
                apkUrl = json.getString("apkUrl"),
                notes = json.optString("notes", ""),
                sha256 = json.optString("sha256", "")
            )
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun download(context: Context, info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val connection = URL(info.apkUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        try {
            val file = File(context.cacheDir, "pulse-${info.versionName}.apk")
            connection.inputStream.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            file
        } finally {
            connection.disconnect()
        }
    }

    private fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
