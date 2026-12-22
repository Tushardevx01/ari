package tech.tushardevx01.ari.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Validates and normalizes runtime backend URL overrides.
 * Only well-formed HTTPS URLs with a valid public/FQDN host are accepted.
 */
object BackendUrlValidator {
    fun validateHttps(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        if (parsed.query != null || parsed.fragment != null) return null

        val host = parsed.host
        if (host.isBlank() ||
            !host.contains('.') ||
            host.startsWith('.') ||
            host.endsWith('.') ||
            host.contains("..")
        ) {
            return null
        }

        return parsed.toString().trimEnd('/')
    }
}
