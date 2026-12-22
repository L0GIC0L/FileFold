package io.github.l0gic0l.filefold.remote

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Turns saved network drives into one string for settings storage and back. One drive per line,
 * fields as url-encoded key=value pairs, so any character in a name or password is safe and new
 * fields can be added later without breaking old saves. The password and SSH key go through [seal]
 * and [open], so they are never stored as plain text.
 */
object ServerCodec {

    fun encode(servers: List<RemoteServer>, seal: (String) -> String): String = servers.joinToString("\n") { s ->
        listOf(
            "id" to s.id,
            "name" to s.name,
            "protocol" to s.protocol.name,
            "host" to s.host,
            "port" to s.port.toString(),
            "share" to s.share,
            "user" to s.user,
            "domain" to s.domain,
            "start" to s.startPath,
            "fp" to s.fingerprint,
            "pw" to seal(s.password),
            "key" to seal(s.privateKey),
            "kpw" to seal(s.passphrase),
        ).joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
    }

    /** Lines that cannot be read (a damaged save, an unknown protocol) are skipped rather than failing everything. */
    fun decode(text: String, open: (String) -> String): List<RemoteServer> = text.lines().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val fields = line.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null else pair.substring(0, eq) to URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
        }.toMap()
        val protocol = Protocol.entries.firstOrNull { it.name == fields["protocol"] } ?: return@mapNotNull null
        val id = fields["id"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val host = fields["host"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        RemoteServer(
            id = id,
            name = fields["name"].orEmpty(),
            protocol = protocol,
            host = host,
            port = fields["port"]?.toIntOrNull() ?: protocol.defaultPort,
            share = fields["share"].orEmpty(),
            user = fields["user"].orEmpty(),
            password = fields["pw"]?.let(open).orEmpty(),
            domain = fields["domain"].orEmpty(),
            startPath = fields["start"].orEmpty(),
            fingerprint = fields["fp"].orEmpty(),
            privateKey = fields["key"]?.let(open).orEmpty(),
            passphrase = fields["kpw"]?.let(open).orEmpty(),
        )
    }
}
