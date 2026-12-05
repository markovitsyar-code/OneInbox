package android.util

/** Windows build: the few android.util.Base64 calls used by the shared connectors, on top of java.util.Base64. */
object Base64 {
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE = 8

    @JvmStatic
    fun encodeToString(input: ByteArray, flags: Int): String {
        var enc = when {
            flags and URL_SAFE != 0 -> java.util.Base64.getUrlEncoder()
            flags and NO_WRAP != 0 -> java.util.Base64.getEncoder()
            else -> java.util.Base64.getMimeEncoder(76, "\n".toByteArray())
        }
        if (flags and NO_PADDING != 0) enc = enc.withoutPadding()
        return enc.encodeToString(input)
    }

    @JvmStatic
    fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).toByteArray()

    @JvmStatic
    fun decode(str: String, flags: Int): ByteArray {
        val s = if (flags and URL_SAFE != 0) str.replace('-', '+').replace('_', '/') else str
        return java.util.Base64.getMimeDecoder().decode(s)
    }

    @JvmStatic
    fun decode(input: ByteArray, flags: Int): ByteArray = decode(String(input), flags)
}
