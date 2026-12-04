package com.oneinbox.app.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, val body: String) : IOException("HTTP $code: ${body.take(300)}")

/** Thin JSON-over-HTTPS helper shared by the Gmail and Microsoft Graph clients. */
class Http {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun getJson(url: String, token: String, headers: Map<String, String> = emptyMap()): JsonObject =
        call("GET", url, token, null, headers) ?: JsonObject(emptyMap())

    /** Sends [body] as JSON. Returns the parsed response, or null for empty responses (202/204). */
    suspend fun call(method: String, url: String, token: String, body: JsonElement?, headers: Map<String, String> = emptyMap()): JsonObject? =
        withContext(Dispatchers.IO) {
            val b = Request.Builder().url(url).header("Authorization", "Bearer $token")
            headers.forEach { (k, v) -> b.header(k, v) }
            val rb = body?.let { json.encodeToString(JsonElement.serializer(), it).toRequestBody(jsonType) }
                ?: if (method == "GET" || method == "DELETE") null else "".toRequestBody(jsonType)
            b.method(method, rb)
            client.newCall(b.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw HttpException(resp.code, text)
                if (text.isBlank()) null else json.parseToJsonElement(text).jsonObject
            }
        }

    /**
     * Any request with a ready-made Authorization value ("Bearer …", "Basic …", "Zoho-oauthtoken …" or none),
     * a JSON body or a form body. Returns the parsed JSON, or null for an empty response.
     */
    suspend fun request(
        method: String, url: String, authorization: String?, body: JsonElement? = null,
        form: Map<String, String>? = null, headers: Map<String, String> = emptyMap(),
    ): JsonObject? = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
        authorization?.let { b.header("Authorization", it) }
        b.header("Accept", "application/json")
        headers.forEach { (k, v) -> b.header(k, v) }
        val rb = when {
            form != null -> okhttp3.FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
            body != null -> json.encodeToString(JsonElement.serializer(), body).toRequestBody(jsonType)
            method == "GET" || method == "DELETE" -> null
            else -> "".toRequestBody(jsonType)
        }
        b.method(method, rb)
        client.newCall(b.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpException(resp.code, text)
            if (text.isBlank()) null else json.parseToJsonElement(text) as? JsonObject
        }
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}

/** Plain text from simple HTML (Teams messages, HTML-only emails). */
fun htmlToText(html: String): String = html
    .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&#39;", "'")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()

fun escapeHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

fun textToHtml(text: String): String = escapeHtml(text).replace("\n", "<br>")
