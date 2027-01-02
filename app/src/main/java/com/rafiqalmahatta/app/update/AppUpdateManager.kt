package com.rafiqalmahatta.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.rafiqalmahatta.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelogAr: String = "",
    val changelogEn: String = "",
    val sha256: String = "",
    val apkSizeBytes: Long = -1L
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersionName: String) : AppUpdateState
    data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateState
    data class Downloading(
        val release: AppReleaseInfo,
        val progressPercent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateState
    data class ReadyToInstall(
        val apkFile: File,
        val release: AppReleaseInfo,
        val deferredForActiveTrip: Boolean = false
    ) : AppUpdateState
    data class Error(val message: String) : AppUpdateState
}

/**
 * Pure-Kotlin version comparison, SHA-256 integrity verification, startup throttling,
 * and direct-download URL normalizer (JVM unit-testable).
 */
object AppUpdateParser {

    const val DEFAULT_AUTO_CHECK_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L

    /**
     * Converts Google Drive sharing links (`/file/d/<ID>/view` or `?id=<ID>`) into direct HTTPS
     * download URLs (`https://drive.usercontent.google.com/download?id=<ID>&export=download&confirm=t`),
     * and leaves normal HTTPS JSON / GitHub Releases / direct APK URLs untouched.
     */
    fun normalizeDownloadUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        val fileRegex = Regex("""drive\.google\.com/file/d/([a-zA-Z0-9_-]+)""")
        val fileMatch = fileRegex.find(trimmed)
        if (fileMatch != null) {
            val id = fileMatch.groupValues[1]
            return "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
        }
        val queryIdRegex = Regex("""drive\.google\.com/(?:open|uc)\?.*[?&]?id=([a-zA-Z0-9_-]+)""")
        val queryMatch = queryIdRegex.find(trimmed)
        if (queryMatch != null) {
            val id = queryMatch.groupValues[1]
            return "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
        }
        // Convert GitHub repository or releases page URLs directly into GitHub Releases Latest API
        val githubRepoRegex = Regex(
            """^https?://(?:www\.)?github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\.git)?(?:/releases(?:/latest)?)?/?$""",
            RegexOption.IGNORE_CASE
        )
        val ghMatch = githubRepoRegex.find(trimmed)
        if (ghMatch != null) {
            val owner = ghMatch.groupValues[1]
            val repo = ghMatch.groupValues[2]
            return "https://api.github.com/repos/$owner/$repo/releases/latest"
        }
        return trimmed
    }

    /**
     * Returns true if [remoteVersionName] is strictly newer than [localVersionName] (e.g. "3.0.0" > "2.5.0").
     */
    fun isNewerSemanticVersion(remoteVersionName: String, localVersionName: String): Boolean {
        val remoteParts = remoteVersionName.trim().removePrefix("v").removePrefix("V")
            .split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val localParts = localVersionName.trim().removePrefix("v").removePrefix("V")
            .split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    /**
     * Checks whether a byte header matches a valid ZIP/APK file (`PK\x03\x04`).
     */
    fun hasValidApkMagicHeader(header: ByteArray): Boolean {
        return header.size >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
    }

    /**
     * Computes lowercase SHA-256 hex digest of an in-memory byte array.
     */
    fun computeSha256Hex(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Computes lowercase SHA-256 hex digest of a file on disk using streaming I/O.
     */
    fun computeFileSha256Hex(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifies [file] against [expectedSha256Hex] (case-insensitive). Returns false if checksum
     * does not match or file cannot be read.
     */
    fun verifyFileSha256(file: File, expectedSha256Hex: String): Boolean {
        val cleanExpected = expectedSha256Hex.trim().lowercase()
        if (cleanExpected.length != 64 || !cleanExpected.all { it in '0'..'9' || it in 'a'..'f' }) {
            return false
        }
        if (!file.exists() || !file.isFile) return false
        return runCatching { computeFileSha256Hex(file) == cleanExpected }.getOrDefault(false)
    }

    /**
     * Returns true when enough time has elapsed since the previous automatic startup check so
     * app launch does not issue unnecessary repeated network requests.
     */
    fun shouldRunAutomaticStartupCheck(
        lastCheckAtMillis: Long,
        nowMillis: Long,
        minIntervalMs: Long = DEFAULT_AUTO_CHECK_INTERVAL_MS
    ): Boolean {
        if (lastCheckAtMillis <= 0L) return true
        return (nowMillis - lastCheckAtMillis) >= minIntervalMs
    }

    /**
     * Prevents launching an installer while a trip is active or paused so live trip tracking
     * and state are never disrupted mid-journey.
     */
    fun canInstallUpdateSafely(isTripActive: Boolean): Boolean = !isTripActive

    fun formatFileSize(bytes: Long, isArabic: Boolean): String? {
        if (bytes <= 0L) return null
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            val formatted = String.format(java.util.Locale.US, "%.1f", mb)
            if (isArabic) "$formatted ميجابايت" else "$formatted MB"
        } else {
            val kb = (bytes / 1024L).coerceAtLeast(1L)
            if (isArabic) "$kb كيلوبايت" else "$kb KB"
        }
    }
}

/**
 * In-app self-updater supporting:
 * 1. Official GitHub `releases` branch JSON manifest (`versionCode`, `versionName`, `apkUrl`, `sha256`, `apkSizeBytes`, changelogs).
 * 2. GitHub Releases API (`https://api.github.com/repos/<owner>/<repo>/releases/latest`).
 * 3. Integrity verification: ZIP/APK magic header + SHA-256 digest + Android package-ID verification.
 * 4. Local APK installation via FileProvider without deleting user data, settings, or contacts.
 */
class AppUpdateManager(private val context: Context) {

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    fun resetState() {
        _state.value = AppUpdateState.Idle
    }

    fun markInstallDeferredForActiveTrip() {
        val current = _state.value
        if (current is AppUpdateState.ReadyToInstall) {
            _state.value = current.copy(deferredForActiveTrip = true)
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownAppSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    suspend fun checkForUpdates(
        rawFeedUrl: String,
        isArabic: Boolean,
        silentOnNoUpdateOrError: Boolean = false
    ): AppUpdateState {
        val url = rawFeedUrl.trim().ifBlank { BuildConfig.DEFAULT_UPDATE_FEED_URL.trim() }
        if (url.isBlank()) {
            if (silentOnNoUpdateOrError) return _state.value
            val err = if (isArabic) {
                "تعذر التحقق من وجود تحديثات حاليًا. يمكنك متابعة استخدام التطبيق بصورة طبيعية."
            } else {
                "Unable to check for updates right now. You can continue using the app normally."
            }
            _state.value = AppUpdateState.Error(err)
            return _state.value
        }

        if (!silentOnNoUpdateOrError) {
            _state.value = AppUpdateState.Checking
        }
        val normalizedUrl = AppUpdateParser.normalizeDownloadUrl(url)

        // Direct APK link shortcut
        if (normalizedUrl.lowercase().substringBefore("?").endsWith(".apk")) {
            val release = AppReleaseInfo(
                versionCode = BuildConfig.VERSION_CODE + 1,
                versionName = if (isArabic) "تحديث مباشر (APK)" else "Direct APK Update",
                apkUrl = normalizedUrl,
                changelogAr = "تحديث جاهز للتحميل والتثبيت المباشر.",
                changelogEn = "Direct APK update ready to download and install."
            )
            _state.value = AppUpdateState.UpdateAvailable(release)
            return _state.value
        }

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val conn = openHttpConnection(normalizedUrl)
                val code = conn.responseCode
                if (code == 404 && normalizedUrl.contains("api.github.com", ignoreCase = true)) {
                    error(
                        if (isArabic) "لا توجد إصدارات منشورة بعد."
                        else "No published releases found yet."
                    )
                }
                if (code !in 200..299) {
                    error("HTTP $code")
                }
                val contentType = conn.contentType.orEmpty().lowercase()
                if (contentType.contains("application/vnd.android.package-archive") ||
                    contentType.contains("application/octet-stream")
                ) {
                    return@runCatching AppReleaseInfo(
                        versionCode = BuildConfig.VERSION_CODE + 1,
                        versionName = if (isArabic) "إصدار أحدث" else "Newer Release",
                        apkUrl = normalizedUrl,
                        changelogAr = "ملف تحديث جاهز للتحميل والتثبيت من داخل التطبيق.",
                        changelogEn = "APK package ready to download and install."
                    )
                }

                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                if (body.contains("download-form", ignoreCase = true) && body.contains("uuid", ignoreCase = true)) {
                    val resolvedDriveApk = extractDriveConfirmUrl(normalizedUrl, body) ?: normalizedUrl
                    return@runCatching AppReleaseInfo(
                        versionCode = BuildConfig.VERSION_CODE + 1,
                        versionName = if (isArabic) "إصدار أحدث" else "Newer Release",
                        apkUrl = resolvedDriveApk,
                        changelogAr = "ملف تحديث جاهز للتحميل والتثبيت من داخل التطبيق.",
                        changelogEn = "APK package ready to download and install."
                    )
                }
                if (!body.startsWith("{")) {
                    error(
                        if (isArabic) "مصدر التحديثات لم يُرجع بيانات صالحة."
                        else "Update feed did not return valid JSON metadata."
                    )
                }
                parseReleaseJson(body)
                    ?: error(
                        if (isArabic) "تعذّر قراءة بيانات الإصدار من ملف التحديثات."
                        else "Could not parse release info from update feed."
                    )
            }
        }

        val resolvedState = result.fold(
            onSuccess = { release ->
                val isNewer = release.versionCode > BuildConfig.VERSION_CODE ||
                    AppUpdateParser.isNewerSemanticVersion(release.versionName, BuildConfig.VERSION_NAME)
                if (isNewer && release.apkUrl.isNotBlank()) {
                    AppUpdateState.UpdateAvailable(release)
                } else if (silentOnNoUpdateOrError) {
                    AppUpdateState.UpToDate(BuildConfig.VERSION_NAME)
                } else {
                    AppUpdateState.UpToDate(BuildConfig.VERSION_NAME)
                }
            },
            onFailure = { _ ->
                if (silentOnNoUpdateOrError) {
                    _state.value
                } else {
                    AppUpdateState.Error(
                        if (isArabic) {
                            "تعذر التحقق من وجود تحديثات حاليًا. يمكنك متابعة استخدام التطبيق بصورة طبيعية."
                        } else {
                            "Unable to check for updates right now. You can continue using the app normally."
                        }
                    )
                }
            }
        )
        if (!silentOnNoUpdateOrError || resolvedState is AppUpdateState.UpdateAvailable) {
            _state.value = resolvedState
        }
        return resolvedState
    }

    suspend fun downloadAndPrepareApk(release: AppReleaseInfo, isArabic: Boolean): AppUpdateState {
        var downloadUrl = AppUpdateParser.normalizeDownloadUrl(release.apkUrl)
        _state.value = AppUpdateState.Downloading(release, 0, 0L, release.apkSizeBytes)

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

                val safeName = release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val targetFile = File(updatesDir, "rafiq-update-$safeName.apk")

                var conn = openHttpConnection(downloadUrl, readTimeoutMs = 30_000)
                if (conn.responseCode !in 200..299) {
                    error("HTTP ${conn.responseCode}")
                }
                if (conn.contentType.orEmpty().contains("text/html", ignoreCase = true)) {
                    val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val confirmedUrl = extractDriveConfirmUrl(downloadUrl, html)
                        ?: error(
                            if (isArabic) {
                                "الرابط غير متاح للتنزيل المباشر."
                            } else {
                                "Link is not available for direct download."
                            }
                        )
                    conn.disconnect()
                    downloadUrl = confirmedUrl
                    conn = openHttpConnection(downloadUrl, readTimeoutMs = 30_000)
                    if (conn.responseCode !in 200..299) {
                        error("HTTP ${conn.responseCode}")
                    }
                }
                val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)
                var headerChecked = false

                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (!headerChecked) {
                                headerChecked = true
                                if (read < 4 || !AppUpdateParser.hasValidApkMagicHeader(buffer)) {
                                    targetFile.delete()
                                    error(
                                        if (isArabic) {
                                            "الملف الذي تم تنزيله ليس حزمة تطبيق صالحة."
                                        } else {
                                            "Downloaded file is not a valid APK package."
                                        }
                                    )
                                }
                            }
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = if (totalBytes > 0L) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                -1
                            }
                            _state.value = AppUpdateState.Downloading(release, pct, downloaded, totalBytes)
                        }
                    }
                }
                if (downloaded < 50_000L) {
                    targetFile.delete()
                    error(if (isArabic) "ملف التحديث غير مكتمل." else "Downloaded APK is incomplete.")
                }

                // Verify SHA-256 checksum when supplied by the trusted release manifest
                if (release.sha256.isNotBlank()) {
                    val okHash = AppUpdateParser.verifyFileSha256(targetFile, release.sha256)
                    if (!okHash) {
                        targetFile.delete()
                        error(
                            if (isArabic) {
                                "فشل التحقق من سلامة ملف التحديث (عدم تطابق البصمة الرقمية SHA-256)."
                            } else {
                                "Update integrity check failed (SHA-256 checksum mismatch)."
                            }
                        )
                    }
                }

                // Verify package identifier matches this installed application before allowing install
                val archiveInfo = runCatching {
                    context.packageManager.getPackageArchiveInfo(targetFile.absolutePath, 0)
                }.getOrNull()
                if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
                    targetFile.delete()
                    error(
                        if (isArabic) {
                            "تعذّر التحقق من هوية حزمة التحديث؛ تم إلغاء التثبيت حفاظًا على أمان التطبيق."
                        } else {
                            "Could not verify APK package identity; installation aborted for safety."
                        }
                    )
                }

                targetFile
            }
        }

        _state.value = result.fold(
            onSuccess = { apkFile -> AppUpdateState.ReadyToInstall(apkFile, release, deferredForActiveTrip = false) },
            onFailure = { err ->
                AppUpdateState.Error(
                    if (isArabic) {
                        "فشل تحميل التحديث: ${err.message ?: "خطأ غير معروف"}"
                    } else {
                        "Download failed: ${err.message ?: "Unknown error"}"
                    }
                )
            }
        )
        return _state.value
    }

    suspend fun copyLocalApkForInstall(uri: Uri, isArabic: Boolean): AppUpdateState {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                val targetFile = File(updatesDir, "rafiq-local-update.apk")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var headerChecked = false
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (!headerChecked) {
                                headerChecked = true
                                if (read < 4 || !AppUpdateParser.hasValidApkMagicHeader(buffer)) {
                                    targetFile.delete()
                                    error(
                                        if (isArabic) "الملف المختار ليس ملف APK صالحاً."
                                        else "Selected file is not a valid APK."
                                    )
                                }
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                } ?: error("Cannot open APK file")

                val archiveInfo = runCatching {
                    context.packageManager.getPackageArchiveInfo(targetFile.absolutePath, 0)
                }.getOrNull()
                if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
                    targetFile.delete()
                    error(
                        if (isArabic) "ملف APK المختار لا يخص تطبيق رفيق المحطة."
                        else "Selected APK does not match this application package."
                    )
                }
                targetFile
            }
        }

        _state.value = result.fold(
            onSuccess = { apkFile ->
                AppUpdateState.ReadyToInstall(
                    apkFile = apkFile,
                    release = AppReleaseInfo(
                        versionCode = BuildConfig.VERSION_CODE + 1,
                        versionName = if (isArabic) "ملف محلي" else "Local APK",
                        apkUrl = uri.toString(),
                        apkSizeBytes = apkFile.length()
                    )
                )
            },
            onFailure = { err ->
                AppUpdateState.Error(err.message ?: if (isArabic) "تعذّر فتح ملف التحديث." else "Failed to open APK.")
            }
        )
        return _state.value
    }

    fun launchApkInstaller(apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (!canRequestPackageInstalls()) {
            openUnknownAppSourcesSettings()
            return false
        }
        return runCatching {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun parseReleaseJson(body: String): AppReleaseInfo? {
        val root = JSONObject(body)

        // Format A: GitHub Releases API (`tag_name`, `assets[].browser_download_url`, `body`)
        if (root.has("tag_name") && root.has("assets")) {
            val tag = root.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            val assets = root.optJSONArray("assets")
            var apkUrl = ""
            var assetSize = -1L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").lowercase()
                    val dl = asset.optString("browser_download_url")
                    if (name.endsWith(".apk") && dl.isNotBlank()) {
                        apkUrl = dl
                        assetSize = asset.optLong("size", -1L)
                        break
                    }
                }
            }
            val notes = root.optString("body").trim()
            return AppReleaseInfo(
                versionCode = if (AppUpdateParser.isNewerSemanticVersion(tag, BuildConfig.VERSION_NAME)) {
                    BuildConfig.VERSION_CODE + 1
                } else {
                    BuildConfig.VERSION_CODE
                },
                versionName = tag.ifBlank { BuildConfig.VERSION_NAME },
                apkUrl = apkUrl,
                changelogAr = notes,
                changelogEn = notes,
                apkSizeBytes = assetSize
            )
        }

        // Format B: Rafiq Al-Mahatta JSON Update Manifest
        val versionCode = root.optInt("versionCode", 0)
        val versionName = root.optString("versionName").trim()
        val apkUrl = root.optString("apkUrl").trim()
            .ifBlank { root.optString("downloadUrl").trim() }
        if (versionCode <= 0 && versionName.isBlank()) return null

        return AppReleaseInfo(
            versionCode = if (versionCode > 0) versionCode else BuildConfig.VERSION_CODE,
            versionName = versionName.ifBlank { "v$versionCode" },
            apkUrl = apkUrl,
            changelogAr = root.optString("changelogAr").trim().ifBlank { root.optString("changelog").trim() },
            changelogEn = root.optString("changelogEn").trim().ifBlank { root.optString("changelog").trim() },
            sha256 = root.optString("sha256").trim(),
            apkSizeBytes = root.optLong("apkSizeBytes", -1L)
        )
    }

    private fun extractDriveConfirmUrl(originalUrl: String, html: String): String? {
        val actionMatch = Regex("""action="([^"]*download[^"]*)"""").find(html)
        val idMatch = Regex("""name="id"\s+value="([^"]+)"""").find(html)
        val uuidMatch = Regex("""name="uuid"\s+value="([^"]+)"""").find(html)
        val confirmMatch = Regex("""name="confirm"\s+value="([^"]+)"""").find(html)
        val id = idMatch?.groupValues?.get(1)
            ?: Regex("""[?&]id=([a-zA-Z0-9_-]+)""").find(originalUrl)?.groupValues?.get(1)
            ?: return null
        val baseAction = actionMatch?.groupValues?.get(1)?.replace("&amp;", "&")
            ?: "https://drive.usercontent.google.com/download"
        val confirm = confirmMatch?.groupValues?.get(1) ?: "t"
        val uuid = uuidMatch?.groupValues?.get(1)
        return buildString {
            append(baseAction)
            append(if (baseAction.contains("?")) "&" else "?")
            append("id=").append(id)
            append("&export=download&confirm=").append(confirm)
            if (!uuid.isNullOrBlank()) {
                append("&uuid=").append(uuid)
            }
        }
    }

    private fun openHttpConnection(urlString: String, readTimeoutMs: Int = 10_000): HttpURLConnection {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RafiqAlMahatta/${BuildConfig.VERSION_NAME} (Android)")
                if (currentUrl.contains("api.github.com", ignoreCase = true)) {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                } else {
                    setRequestProperty("Accept", "application/json, application/vnd.android.package-archive, */*")
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location") ?: return conn
                conn.disconnect()
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
            } else {
                return conn
            }
        }
        return (URL(currentUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = readTimeoutMs
        }
    }
}
