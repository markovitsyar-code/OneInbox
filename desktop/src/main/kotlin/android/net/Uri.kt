package android.net

/** Windows build: attachments are plain file URIs. */
class Uri private constructor(private val value: String) {
    override fun toString() = value
    companion object {
        @JvmStatic fun parse(s: String) = Uri(s)
        @JvmStatic fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}
