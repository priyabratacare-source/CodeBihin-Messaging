package `in`.codebihin.messaging.data

import android.content.Context
import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

data class DeltaPatchInfo(
    val baseVersionCode: Int,
    val baseVersionLabel: String,
    val baseSha256: String,
    val patchUrl: String,
    val patchSizeBytes: Long,
    val savedPct: Double
)

data class UpdateProgress(
    val active: Boolean = false,
    val stage: String = "",
    val percent: Int = 0,
    val detail: String = "",
    val error: String = ""
)

/**
 * Pure-Kotlin Streaming CBPD1 Binary Delta APK Updater (zero external dependencies, low RAM).
 *
 * When a matching delta patch exists for the user's currently installed APK (same versionCode
 * AND exact base SHA-256), this updater:
 *   1. Downloads ONLY the changed-file delta (.cbpd.gz — typically ~2.7 MB vs ~12 MB full APK)
 *   2. Copies all unchanged bytes (.so libs, resources, assets) directly from sourceDir
 *   3. Reconstructs the EXACT signed target APK and verifies SHA-256 bit-for-bit
 *   4. Preserves v1+v2+v3 APK signatures so Android installs it in-place with zero data loss
 */
object DeltaApkUpdater {
    private const val PREFS = "codebihin_delta_updater"
    private val MAGIC = byteArrayOf('C'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte())

    private val _progressFlow = MutableStateFlow(UpdateProgress())
    val progressFlow: StateFlow<UpdateProgress> = _progressFlow

    fun resetProgress() {
        _progressFlow.value = UpdateProgress()
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        bytes > 0L -> "$bytes B"
        else -> "0 KB"
    }

    suspend fun getInstalledApkSha256(context: Context): String = withContext(Dispatchers.IO) {
        val apkPath = context.applicationInfo.sourceDir ?: return@withContext ""
        val file = File(apkPath)
        if (!file.exists()) return@withContext ""
        val stamp = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString("cached_stamp", "") == stamp) {
            val cached = prefs.getString("cached_sha256", "").orEmpty()
            if (cached.length == 64) return@withContext cached
        }
        val sha = sha256File(file)
        prefs.edit().putString("cached_stamp", stamp).putString("cached_sha256", sha).apply()
        sha
    }

    suspend fun findMatchingPatch(context: Context, release: AppReleaseInfo): DeltaPatchInfo? {
        if (release.patches.isEmpty() || release.sha256.length != 64) return null
        val localSha = getInstalledApkSha256(context)
        if (localSha.length != 64) return null
        return release.patches.firstOrNull {
            it.patchUrl.startsWith("https://") &&
                it.baseVersionCode == BuildConfig.VERSION_CODE &&
                it.baseSha256.equals(localSha, ignoreCase = true)
        }
    }

    /**
     * Downloads the CBPD1 gzip delta patch, merges unchanged bytes from the installed APK,
     * verifies the resulting APK SHA-256 bit-for-bit, and returns the ready-to-install File.
     * Throws on any error so caller can fall back seamlessly to full APK DownloadManager.
     */
    suspend fun downloadAndApplyDelta(
        context: Context,
        release: AppReleaseInfo,
        patch: DeltaPatchInfo
    ): File = withContext(Dispatchers.IO) {
        val downloadsDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            ?: context.cacheDir
        val safeVer = release.versionLabel.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "latest" }
        val patchFile = File(context.cacheDir, "cb_patch_${release.apkVersionCode}.cbpd.gz")
        val outApk = File(downloadsDir, "CodeBihin-$safeVer.apk")
        val tempApk = File(downloadsDir, "CodeBihin-$safeVer.apk.tmp")

        try {
            if (patchFile.exists()) patchFile.delete()
            if (tempApk.exists()) tempApk.delete()

            _progressFlow.value = UpdateProgress(
                active = true,
                stage = "Downloading changed files…",
                percent = 0,
                detail = "Patch ${formatBytes(patch.patchSizeBytes)} (keeping unchanged files from phone)"
            )

            // Step 1: Download .cbpd.gz patch with progress
            val conn = (URL(patch.patchUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15000
                readTimeout = 30000
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Patch download HTTP $code")
                }
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: patch.patchSizeBytes.coerceAtLeast(1L)
                var received = 0L
                val buf = ByteArray(16 * 1024)
                BufferedInputStream(conn.inputStream).use { input ->
                    BufferedOutputStream(FileOutputStream(patchFile)).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            received += n
                            val pct = ((received * 65L) / total).toInt().coerceIn(0, 65)
                            _progressFlow.value = UpdateProgress(
                                active = true,
                                stage = "Downloading changed files…",
                                percent = pct,
                                detail = "${formatBytes(received)} / ${formatBytes(total)}"
                            )
                        }
                        output.flush()
                    }
                }
            } finally {
                conn.disconnect()
            }

            // Step 2: Stream CBPD1 ops from gzip directly into reconstructed signed APK
            _progressFlow.value = UpdateProgress(
                active = true,
                stage = "Merging with installed app files…",
                percent = 70,
                detail = "Reusing ${release.unchangedEntriesCount.coerceAtLeast(1)} unchanged files locally"
            )

            val baseApk = File(context.applicationInfo.sourceDir)
            val digest = MessageDigest.getInstance("SHA-256")
            val copyBuf = ByteArray(32 * 1024)

            RandomAccessFile(baseApk, "r").use { raf ->
                DataInputStream(BufferedInputStream(GZIPInputStream(FileInputStream(patchFile)))).use { dis ->
                    val magic = ByteArray(5)
                    dis.readFully(magic)
                    if (!magic.contentEquals(MAGIC)) {
                        throw IllegalStateException("Invalid CBPD1 patch header")
                    }
                    val baseLen = dis.readInt().toLong() and 0xFFFFFFFFL
                    val newLen = dis.readInt().toLong() and 0xFFFFFFFFL
                    if (raf.length() != baseLen) {
                        throw IllegalStateException("Installed APK size mismatch ($baseLen vs ${raf.length()})")
                    }

                    BufferedOutputStream(FileOutputStream(tempApk)).use { out ->
                        var written = 0L
                        while (written < newLen) {
                            val op = dis.readUnsignedByte()
                            when (op) {
                                1 -> { // COPY off, len from installed APK
                                    val off = dis.readInt().toLong() and 0xFFFFFFFFL
                                    var rem = dis.readInt().toLong() and 0xFFFFFFFFL
                                    raf.seek(off)
                                    while (rem > 0L) {
                                        val take = minOf(rem, copyBuf.size.toLong()).toInt()
                                        raf.readFully(copyBuf, 0, take)
                                        out.write(copyBuf, 0, take)
                                        digest.update(copyBuf, 0, take)
                                        rem -= take
                                        written += take
                                    }
                                }
                                2 -> { // DATA literal changed bytes from patch stream
                                    var rem = dis.readInt().toLong() and 0xFFFFFFFFL
                                    while (rem > 0L) {
                                        val take = minOf(rem, copyBuf.size.toLong()).toInt()
                                        dis.readFully(copyBuf, 0, take)
                                        out.write(copyBuf, 0, take)
                                        digest.update(copyBuf, 0, take)
                                        rem -= take
                                        written += take
                                    }
                                }
                                else -> throw IllegalStateException("Unknown patch opcode: $op")
                            }
                            val pct = 70 + ((written * 25L) / newLen.coerceAtLeast(1L)).toInt().coerceIn(0, 25)
                            _progressFlow.value = UpdateProgress(
                                active = true,
                                stage = "Merging with installed app files…",
                                percent = pct,
                                detail = "${formatBytes(written)} / ${formatBytes(newLen)}"
                            )
                        }
                        out.flush()
                    }
                }
            }

            // Step 3: Strict SHA-256 bit-exact check (guarantees v1+v2+v3 signatures match!)
            _progressFlow.value = UpdateProgress(
                active = true,
                stage = "Verifying signature & SHA-256…",
                percent = 97,
                detail = "Checking bit-exact integrity"
            )
            val gotSha = sha256File(tempApk)
            if (!gotSha.equals(release.sha256, ignoreCase = true)) {
                tempApk.delete()
                throw IllegalStateException("Patch SHA-256 mismatch — falling back to full APK")
            }

            if (outApk.exists()) outApk.delete()
            if (!tempApk.renameTo(outApk)) {
                tempApk.copyTo(outApk, overwrite = true)
                tempApk.delete()
            }
            patchFile.delete()
            _progressFlow.value = UpdateProgress(
                active = false,
                stage = "Verified! Opening installer…",
                percent = 100,
                detail = "Saved ${String.format("%.0f", patch.savedPct)}% data"
            )
            outApk
        } catch (err: Exception) {
            runCatching { patchFile.delete() }
            runCatching { tempApk.delete() }
            _progressFlow.value = UpdateProgress(
                active = false,
                stage = "",
                percent = 0,
                error = err.localizedMessage ?: "Patch failed"
            )
            throw err
        }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
