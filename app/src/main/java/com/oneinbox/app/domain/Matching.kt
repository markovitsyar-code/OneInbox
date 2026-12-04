package com.oneinbox.app.domain

/** A notification [n] and a message [api] from a full connection are the same message. */
fun sameMessage(api: Message, n: Message): Boolean {
    if (api.appId != n.appId || kotlin.math.abs(api.ts - n.ts) > 45 * 60_000L) return false
    val a = api.from.trim(); val b = n.from.trim()
    val sameSender = a.equals(b, true) || (b.isNotEmpty() && a.contains(b, true)) || (a.isNotEmpty() && b.contains(a, true)) ||
        (api.fromAddress.isNotBlank() && b.contains(api.fromAddress, true))
    val nb = n.body.trim().take(40); val ab = api.body.trim()
    return sameSender && (api.subject.equals(n.subject, true) || (nb.isNotEmpty() && ab.startsWith(nb, true)) ||
        (api.subject.isNotBlank() && n.body.startsWith(api.subject, true)) || (nb.isNotEmpty() && ab.contains(nb, true)))
}
