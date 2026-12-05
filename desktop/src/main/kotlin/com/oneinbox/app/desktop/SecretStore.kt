package com.oneinbox.app.desktop

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passwords, API tokens and sign-ins, encrypted with Windows DPAPI: only this Windows user on this PC can read them.
 * Kept in the app's data folder, so upgrades keep them (they're removed only when the app is uninstalled).
 */
class SecretStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val values: MutableMap<String, String> = load()

    @Synchronized fun get(key: String): String? = values[key]
    @Synchronized fun put(key: String, value: String) { values[key] = value; save() }
    @Synchronized fun remove(key: String) { if (values.remove(key) != null) save() }

    private fun load(): MutableMap<String, String> = runCatching {
        if (!file.exists()) return@runCatching mutableMapOf()
        json.decodeFromString<Map<String, String>>(String(unprotect(file.readBytes()), Charsets.UTF_8)).toMutableMap()
    }.getOrElse { mutableMapOf() }

    private fun save() {
        file.parentFile.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(protect(json.encodeToString(values.toMap()).toByteArray(Charsets.UTF_8)))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private val windows = System.getProperty("os.name").lowercase().contains("win")

    private fun protect(b: ByteArray): ByteArray =
        if (windows) com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(b) else devCipher(Cipher.ENCRYPT_MODE, b)

    private fun unprotect(b: ByteArray): ByteArray =
        if (windows) com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(b) else devCipher(Cipher.DECRYPT_MODE, b)

    /** Only for running the app on Linux/macOS during development. */
    private fun devCipher(mode: Int, b: ByteArray): ByteArray {
        val keyFile = File(file.parentFile, "dev.key")
        if (!keyFile.exists()) { file.parentFile.mkdirs(); keyFile.writeBytes(ByteArray(32).also { SecureRandom().nextBytes(it) }) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        return if (mode == Cipher.ENCRYPT_MODE) {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            c.init(mode, SecretKeySpec(keyFile.readBytes(), "AES"), GCMParameterSpec(128, iv)); iv + c.doFinal(b)
        } else {
            c.init(mode, SecretKeySpec(keyFile.readBytes(), "AES"), GCMParameterSpec(128, b.copyOfRange(0, 12))); c.doFinal(b.copyOfRange(12, b.size))
        }
    }
}

/** Where One Inbox keeps its files: %LOCALAPPDATA%\OneInbox (inside the app's package storage when installed). */
object AppDirs {
    val data: File by lazy {
        val base = System.getenv("LOCALAPPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"), ".local/share")
        File(base, "OneInbox").also { it.mkdirs() }
    }
}
