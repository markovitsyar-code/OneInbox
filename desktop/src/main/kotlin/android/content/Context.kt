package android.content

import android.net.Uri
import java.io.File
import java.io.InputStream

/** Windows build: the shared connectors only use the context to read attachment files. */
open class Context {
    val contentResolver = ContentResolver()
}

class ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = runCatching {
        val s = uri.toString()
        (if (s.startsWith("file:")) File(java.net.URI(s)) else File(s)).inputStream()
    }.getOrNull()
}
