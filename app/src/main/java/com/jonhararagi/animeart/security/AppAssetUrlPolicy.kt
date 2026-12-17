package com.jonhararagi.animeart.security

import java.net.URI
import java.util.Locale

/**
 * Allows only the editor assets packaged inside the Android application.
 *
 * This is a WebView navigation/resource boundary, not an account or licence check.
 * A future licence API must be added as a separate, explicit HTTPS origin after it
 * has been provisioned; do not broaden this policy to arbitrary remote hosts.
 */
internal object AppAssetUrlPolicy {
    private const val TRUSTED_HOST = "appassets.androidplatform.net"
    private const val TRUSTED_PATH_PREFIX = "/assets/web/"

    fun isTrustedUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false

        if (!uri.isAbsolute ||
            !uri.scheme.equals("https", ignoreCase = true) ||
            !uri.host.equals(TRUSTED_HOST, ignoreCase = true) ||
            uri.port != -1 ||
            uri.rawUserInfo != null
        ) {
            return false
        }

        val rawPath = uri.rawPath ?: return false
        val decodedPath = uri.path ?: return false
        if (!rawPath.startsWith(TRUSTED_PATH_PREFIX) ||
            !decodedPath.startsWith(TRUSTED_PATH_PREFIX) ||
            decodedPath.contains('\\')
        ) {
            return false
        }

        // Reject traversal after percent-decoding as well as literal dot segments.
        if (decodedPath.split('/').any { it == "." || it == ".." }) return false
        val lowerRawPath = rawPath.lowercase(Locale.ROOT)
        if ("%2f" in lowerRawPath || "%5c" in lowerRawPath) return false

        return true
    }
}
