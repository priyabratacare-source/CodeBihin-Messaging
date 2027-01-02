package `in`.codebihin.messaging.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Handles individual user Google Drive operations using the narrow `drive.file` scope.
 * - Profile pictures are uploaded ONLY to the authenticated user's own Drive.
 * - Chat backups are encrypted on-device with AES-256-GCM using the user's passphrase
 *   BEFORE uploading to the user's own Drive.
 * - Access tokens are NEVER written to Firestore or exposed publicly.
 */
object GoogleDriveHelper {
    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"

    data class DriveUploadResult(
        val fileId: String,
        val sizeBytes: Long,
        val sha256Checksum: String
    )

    suspend fun uploadBytesToDrive(
        accessToken: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        appTag: String = "codebihin"
    ): DriveUploadResult = withContext(Dispatchers.IO) {
        val boundary = "codebihin_boundary_${System.currentTimeMillis()}"
        val metadataJson = JSONObject().apply {
            put("name", fileName)
            put("mimeType", mimeType)
            put("appProperties", JSONObject().put("source", appTag))
        }.toString()

        val bodyOut = ByteArrayOutputStream()
        bodyOut.write("--$boundary\r\n".toByteArray())
        bodyOut.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray())
        bodyOut.write(metadataJson.toByteArray(Charsets.UTF_8))
        bodyOut.write("\r\n--$boundary\r\n".toByteArray())
        bodyOut.write("Content-Type: $mimeType\r\n\r\n".toByteArray())
        bodyOut.write(bytes)
        bodyOut.write("\r\n--$boundary--\r\n".toByteArray())
        val payload = bodyOut.toByteArray()

        val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,size")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        }

        try {
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                throw IllegalStateException("Google Drive upload failed (HTTP $code): $responseText")
            }
            val json = JSONObject(responseText)
            val fileId = json.getString("id")
            val sha = sha256Hex(bytes)
            DriveUploadResult(fileId = fileId, sizeBytes = bytes.size.toLong(), sha256Checksum = sha)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadFileFromDrive(accessToken: String, fileId: String): ByteArray =
        withContext(Dispatchers.IO) {
            val url = URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw IllegalStateException("Google Drive download failed (HTTP $code): $err")
                }
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
        }

    fun encryptBackupPayload(plaintextJson: String, passphrase: String): ByteArray {
        require(passphrase.length >= 6) { "Backup passphrase must be at least 6 characters." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))

        val envelope = JSONObject().apply {
            put("v", 1)
            put("alg", "AES-256-GCM-PBKDF2")
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("data", Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
        }
        return envelope.toString().toByteArray(Charsets.UTF_8)
    }

    fun decryptBackupPayload(encryptedBytes: ByteArray, passphrase: String): String {
        val envelope = JSONObject(String(encryptedBytes, Charsets.UTF_8))
        val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        val data = Base64.decode(envelope.getString("data"), Base64.NO_WRAP)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(data)
        return String(plain, Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 100_000, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun cacheProfileImageLocally(context: Context, key: String, bytes: ByteArray) {
        val file = java.io.File(context.cacheDir, "avatar_${key}.jpg")
        file.writeBytes(bytes)
    }

    fun getCachedProfileImage(context: Context, key: String): java.io.File? {
        val file = java.io.File(context.cacheDir, "avatar_${key}.jpg")
        return if (file.exists() && file.length() > 0L) file else null
    }
}
