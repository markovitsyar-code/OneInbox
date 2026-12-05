package com.oneinbox.app.cloud

import com.oneinbox.app.sync.Http
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Google Drive "app data" space: hidden from the user's Drive, visible only to One Inbox. Shared by Android and Windows. */
class DriveClient(private val http: Http, private val token: suspend () -> String) {
    data class DriveFile(val id: String, val name: String, val modified: String)

    suspend fun list(): List<DriveFile> {
        val r = http.request("GET",
            "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&pageSize=100&fields=files(id,name,modifiedTime)",
            "Bearer ${token()}") ?: return emptyList()
        return r["files"]?.jsonArray?.map {
            val o = it.jsonObject
            DriveFile(o["id"]!!.jsonPrimitive.content, o["name"]!!.jsonPrimitive.content, o["modifiedTime"]?.jsonPrimitive?.content.orEmpty())
        }.orEmpty()
    }

    suspend fun download(id: String): JsonObject =
        http.request("GET", "https://www.googleapis.com/drive/v3/files/$id?alt=media", "Bearer ${token()}") ?: JsonObject(emptyMap())

    suspend fun create(name: String): String {
        val body = buildJsonObject {
            put("name", name)
            put("parents", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("appDataFolder")) })
            put("mimeType", "application/json")
        }
        val r = http.request("POST", "https://www.googleapis.com/drive/v3/files?fields=id", "Bearer ${token()}", body)
        return r!!["id"]!!.jsonPrimitive.content
    }

    suspend fun upload(id: String, content: JsonObject) {
        http.request("PATCH", "https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", "Bearer ${token()}", content)
    }

    /** Removes this device's files (used by "Turn off sync and remove my data"). */
    suspend fun deleteAll(prefix: String = "oneinbox-") {
        list().filter { it.name.startsWith(prefix) }.forEach {
            runCatching { http.request("DELETE", "https://www.googleapis.com/drive/v3/files/${it.id}", "Bearer ${token()}") }
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    }
}

/** AES-256-GCM with a key made from the sync passphrase (PBKDF2). The passphrase never leaves the device. */
object SyncCrypto {
    class WrongPassphrase : Exception("Wrong sync passphrase")

    private const val ROUNDS = 120_000
    private val keys = HashMap<String, SecretKeySpec>()
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    private fun key(pass: String, salt: ByteArray): SecretKeySpec = synchronized(keys) {
        keys.getOrPut(pass.hashCode().toString() + ":" + b64.encodeToString(salt)) {
            val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(f.generateSecret(PBEKeySpec(pass.toCharArray(), salt, ROUNDS, 256)).encoded, "AES")
        }
    }

    /** One salt per run of the app is enough (the IV changes every time); it saves re-deriving the key. */
    private val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun seal(plain: String, pass: String): JsonObject {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pass, salt), GCMParameterSpec(128, iv))
        val data = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return buildJsonObject {
            put("v", 1); put("s", b64.encodeToString(salt)); put("i", b64.encodeToString(iv)); put("d", b64.encodeToString(data))
        }
    }

    fun open(sealed: JsonObject, pass: String): String {
        val salt = unb64.decode(sealed["s"]!!.jsonPrimitive.content)
        val iv = unb64.decode(sealed["i"]!!.jsonPrimitive.content)
        val data = unb64.decode(sealed["d"]!!.jsonPrimitive.content)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(pass, salt), GCMParameterSpec(128, iv))
        return try { String(c.doFinal(data), Charsets.UTF_8) } catch (e: javax.crypto.AEADBadTagException) { throw WrongPassphrase() }
    }
}
