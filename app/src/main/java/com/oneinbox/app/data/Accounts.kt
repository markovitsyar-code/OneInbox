package com.oneinbox.app.data

import com.oneinbox.app.data.db.AccountEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val metaJson = Json { ignoreUnknownKeys = true }

/** Reads one value from an account's JSON settings. */
fun AccountEntity.metaValue(key: String): String? =
    runCatching { metaJson.parseToJsonElement(meta).jsonObject[key]?.jsonPrimitive?.content }.getOrNull()

/** Which app an account's messages belong to (Gmail, Outlook, Teams, Yahoo, iCloud…). */
val AccountEntity.appId: String
    get() = when (source) {
        "GMAIL" -> "gmail"
        "OUTLOOK" -> "outlook"
        "TEAMS" -> "teams"
        "JIRA" -> "jira"
        "CONFLUENCE" -> "confluence"
        "SLACK" -> "slack"
        "ZOHO" -> "zoho"
        else -> metaValue("appId") ?: "imap"
    }
