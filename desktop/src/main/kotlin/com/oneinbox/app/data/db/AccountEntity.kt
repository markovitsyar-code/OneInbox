package com.oneinbox.app.data.db

import kotlinx.serialization.Serializable

/** A signed-in account (same fields as the Android app's table). */
@Serializable
data class AccountEntity(
    val id: String,
    val source: String,
    val address: String,
    val displayName: String,
    /** "ok" or "expired" (sign-in needs to be redone). */
    val health: String,
    val lastSync: Long,
    /** Microsoft: tenant + user id, needed for Teams. JSON. */
    val meta: String,
)
