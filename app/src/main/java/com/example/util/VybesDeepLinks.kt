package com.example.util

import java.net.URI

/**
 * Type-safe VYBES deep-link parser & builder.
 *
 * NOTE: No verified production domain is invented here.
 * Custom scheme (`vybes://`) works immediately inside Android.
 * HTTPS App Links use the configurable host resource (`vybes_app_link_host`)
 * and remain `autoVerify="false"` until a real domain and Play App Signing
 * SHA-256 fingerprint are configured in Digital Asset Links (`assetlinks.json`).
 */
sealed interface VybesDeepLink {
    data class Profile(val identifier: String) : VybesDeepLink
    data class PostDetail(val postId: String) : VybesDeepLink
    data class ReelDetail(val reelId: String) : VybesDeepLink
    data class ChannelDetail(val channelId: String) : VybesDeepLink
}

object VybesDeepLinks {
    const val SCHEME = "vybes"
    const val DEFAULT_PLACEHOLDER_HOST = "vybes.example.invalid"

    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9._\\-]{1,160}$")

    fun buildProfileUri(usernameOrUid: String): String {
        val clean = usernameOrUid.trim().removePrefix("@")
        return "$SCHEME://profile/${clean}"
    }

    fun buildPostUri(postId: String): String = "$SCHEME://post/${postId.trim()}"

    fun buildReelUri(reelId: String): String = "$SCHEME://reel/${reelId.trim()}"

    fun buildChannelUri(channelId: String): String = "$SCHEME://channel/${channelId.trim()}"

    fun buildShareableProfileUrl(usernameOrUid: String, configuredHost: String): String {
        val clean = usernameOrUid.trim().removePrefix("@")
        val host = configuredHost.trim().lowercase()
        return if (host.isNotBlank() && !host.endsWith(".invalid")) {
            "https://$host/u/$clean"
        } else {
            buildProfileUri(clean)
        }
    }

    fun parse(rawInput: String?, allowedHosts: Set<String> = emptySet()): VybesDeepLink? {
        val raw = rawInput?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > 512) return null

        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val segments = uri.path.orEmpty()
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return when (scheme) {
            SCHEME -> {
                val id = segments.firstOrNull()?.takeIf { SAFE_ID_REGEX.matches(it) } ?: return null
                when (host) {
                    "profile", "u", "user" -> VybesDeepLink.Profile(id)
                    "post", "p" -> VybesDeepLink.PostDetail(id)
                    "reel", "r" -> VybesDeepLink.ReelDetail(id)
                    "channel", "c" -> VybesDeepLink.ChannelDetail(id)
                    else -> null
                }
            }
            "https", "http" -> {
                if (allowedHosts.isNotEmpty() && host !in allowedHosts.map { it.lowercase() }) {
                    return null
                }
                if (segments.size < 2) return null
                val id = segments[1].takeIf { SAFE_ID_REGEX.matches(it) } ?: return null
                when (segments[0].lowercase()) {
                    "u", "profile", "user" -> VybesDeepLink.Profile(id)
                    "p", "post" -> VybesDeepLink.PostDetail(id)
                    "r", "reel" -> VybesDeepLink.ReelDetail(id)
                    "c", "channel" -> VybesDeepLink.ChannelDetail(id)
                    else -> null
                }
            }
            else -> null
        }
    }
}
