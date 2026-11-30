package io.github.chinmay28.todomatrix.core

import java.net.URI
import java.util.Locale

/**
 * Where a self-hosted To Do Matrix is (scripts/serve.mjs, as quickstart.sh
 * installs it): a scheme, a host and a port, and nothing else. The server
 * mode's web view loads only this origin, and the page bridge answers only
 * it. Ported from SAND Vault's `Origin`.
 */
data class ServerOrigin(val scheme: String, val host: String, val port: Int) {
    init {
        require(scheme == "http" || scheme == "https") { "scheme must be http or https" }
        require(host.isNotEmpty()) { "host must not be empty" }
        require(port in 1..65535) { "port out of range" }
    }

    val secure: Boolean get() = scheme == "https"

    private val urlHost: String get() = if (host.contains(':')) "[$host]" else host

    /** "https://todo.example.com" or "http://192.168.1.20:8688", with no trailing slash. */
    override fun toString(): String {
        val defaultPort = if (secure) 443 else 80
        return if (port == defaultPort) "$scheme://$urlHost" else "$scheme://$urlHost:$port"
    }

    /** What the mode badge shows: the host, and the port when it is not the scheme's own. */
    val label: String
        get() = toString().substringAfter("://")

    /** The page to open: the matrix, or the add sheet a [launch] asks for (the page's #add hash). */
    fun start(launch: Launch? = null): String = "$this/" + (launch?.let { "#" + it.fragment() } ?: "")

    fun contains(url: String): Boolean = of(url) == this

    companion object {
        /** The port scripts/serve.mjs listens on unless told otherwise. */
        const val DEFAULT_PORT = 8688

        /**
         * Reads what somebody typed into "server address". No scheme means
         * http, and a bare host means serve.mjs's own port — "pi.local" is
         * "http://pi.local:8688". A path, query or fragment is dropped;
         * credentials are refused.
         */
        fun parse(input: String): Result<ServerOrigin> {
            val text = input.trim()
            if (text.isEmpty()) return Result.failure(IllegalArgumentException("Enter the server's address."))
            val hasScheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(text)
            val withScheme = if (hasScheme) text else "http://$text"
            val uri = try {
                URI(withScheme)
            } catch (_: Exception) {
                return Result.failure(IllegalArgumentException("That is not an address: $text"))
            }
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme != "http" && scheme != "https") {
                return Result.failure(IllegalArgumentException("The address must start with http:// or https://."))
            }
            if (uri.rawUserInfo != null) {
                return Result.failure(IllegalArgumentException("Leave the user name and password out of the address."))
            }
            val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            if (host.isNullOrEmpty()) return Result.failure(IllegalArgumentException("That address has no host: $text"))
            val port = when {
                uri.port > 0 -> uri.port
                scheme == "https" -> 443
                !hasScheme -> DEFAULT_PORT
                else -> 80
            }
            return runCatching { ServerOrigin(scheme, host, port) }
        }

        /** The origin of a full URL, or null when it is not http(s). */
        fun of(url: String): ServerOrigin? = try {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            val host = uri.host?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.ROOT)
            if ((scheme != "http" && scheme != "https") || host.isNullOrEmpty() || uri.rawUserInfo != null) {
                null
            } else {
                ServerOrigin(scheme, host, if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80)
            }
        } catch (_: Exception) {
            null
        }
    }
}
