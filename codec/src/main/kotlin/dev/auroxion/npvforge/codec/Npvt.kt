package dev.auroxion.npvforge.codec

import java.security.SecureRandom
import java.util.Base64

/**
 * One NPV Tunnel configuration entry: the object the app stores per profile.
 *
 * The JSON is kept whole, so a config that came out of a real `.npvt` keeps
 * every field it arrived with — including the ones this app has no opinion
 * about — and only the fields a conversion actually changes are rewritten.
 */
class NpvConfig(val json: Json.Obj) {

    enum class Kind(val label: String) {
        SSH("SSH + payload"),
        VMESS("VMess"),
        VLESS("VLESS"),
        TROJAN("Trojan"),
        SHADOWSOCKS("Shadowsocks"),
        SOCKS("SOCKS proxy"),
        HTTP("HTTP proxy"),
        UNKNOWN("Unknown"),
    }

    val name: String
        get() = json.str("name").ifBlank { json.str("address") }.ifBlank { "Untitled config" }

    val kind: Kind
        get() = when {
            json.obj("sshConfig") != null -> Kind.SSH
            json.obj("socksConfig") != null -> Kind.SOCKS
            json.obj("httpConfig") != null -> Kind.HTTP
            else -> {
                val profile = json.obj("v2rayProfile")
                when (profile?.int("configType", 0) ?: 0) {
                    1 -> Kind.VMESS
                    5 -> Kind.VLESS
                    6 -> Kind.TROJAN
                    3 -> Kind.SHADOWSOCKS
                    else -> if (profile != null) Kind.UNKNOWN else Kind.UNKNOWN
                }
            }
        }

    /** `host:port` as the config names it, for the list row. */
    val endpoint: String
        get() {
            json.obj("sshConfig")?.let { ssh ->
                val host = ssh.str("sshHost")
                if (host.isNotBlank()) return "$host:${ssh.int("sshPort")}"
            }
            json.obj("v2rayProfile")?.let { p ->
                val host = p.str("server").ifBlank { json.str("address") }
                if (host.isNotBlank()) return "$host:${p.int("serverPort")}"
            }
            for (key in listOf("socksConfig", "httpConfig")) {
                json.obj(key)?.let { p ->
                    val host = p.str("server")
                    if (host.isNotBlank()) return "$host:${p.int("serverPort")}"
                }
            }
            return json.str("address")
        }

    /** The one-line description under the name: "VLESS · ws + tls". */
    val detail: String
        get() {
            val profile = json.obj("v2rayProfile")
            if (profile != null) {
                val network = profile.str("network").ifBlank { "tcp" }
                val security = profile.str("security").ifBlank { "none" }
                val parts = buildList {
                    add(network)
                    if (security != "none") add(security)
                    val flow = profile.str("flow")
                    if (flow.isNotBlank()) add(flow)
                }
                return kind.label + " · " + parts.joinToString(" + ")
            }
            if (kind == Kind.SSH) {
                val ssh = json.obj("sshConfig")
                val payload = ssh?.str("payload").orEmpty()
                val user = ssh?.str("sshUsername").orEmpty()
                val parts = buildList {
                    if (user.isNotBlank()) add(user)
                    add(if (payload.isNotBlank()) "payload ${payload.length} B" else "no payload")
                }
                return kind.label + " · " + parts.joinToString(" · ")
            }
            return kind.label
        }

    /** A copy whose name is [value]. */
    fun renamed(value: String): NpvConfig {
        val copy = LinkedHashMap(json.entries)
        copy["name"] = Json.Str(value)
        return NpvConfig(Json.Obj(copy))
    }

    fun toJsonString(): String = json.stringify()

    companion object {
        fun fromJson(text: String): NpvConfig = NpvConfig(Json.parse(text) as Json.Obj)
    }
}

/**
 * Reads and writes the `.npvt` container.
 *
 * Layout, as the client and tunnelcodec both read it: the header `NPVT1` (or
 * `NPVTSUB1`), then three comma-separated base64 parts, each a 16-byte nonce
 * followed by white-box counter-mode ciphertext. Part one is the format version,
 * part two the JSON list of configs, part three the author's lock settings.
 */
object Npvt {

    private const val HEADER = "NPVT1"
    private const val SUB_HEADER = "NPVTSUB1"
    private val random = SecureRandom()

    fun looksLike(text: String): Boolean {
        val head = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return head.startsWith(HEADER) || head.startsWith(SUB_HEADER)
    }

    /** True for a link that carries a whole config: `npvt://` and `npvt-ssh://`. */
    fun looksLikeLink(text: String): Boolean {
        val head = text.trim().lowercase()
        return head.startsWith("npvt://") || head.startsWith("npvt-ssh://")
    }

    /** Decodes a container into its configs. Throws [CodecException] when it cannot. */
    fun decode(text: String): List<NpvConfig> {
        var body = text.trim().trimStart('\uFEFF')
        body = when {
            body.startsWith(SUB_HEADER, ignoreCase = true) -> body.substring(SUB_HEADER.length)
            body.startsWith(HEADER, ignoreCase = true) -> body.substring(HEADER.length)
            else -> throw CodecException("Not an NPV Tunnel file: it does not start with NPVT1.")
        }.trim()

        val parts = body.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) {
            throw CodecException("This .npvt has ${parts.size} part(s); an NPV Tunnel file carries three.")
        }
        val tables = NpvtTables.get()
        // Every part is a nonce and its ciphertext. Which one holds the configs is
        // read from the plaintext rather than from its position: the version part
        // and the lock part come before and after it, and a file that omits one of
        // them must still open.
        var version: Int? = null
        var configs: List<NpvConfig>? = null
        for (part in parts) {
            val bytes = base64Decode(part) ?: throw CodecException("An .npvt part is not base64.")
            val plain = String(tables.ctr(bytes), Charsets.UTF_8).trim()
            if (plain.isEmpty()) continue
            if (configs == null) {
                val parsed = Json.parseOrNull(plain)
                if (parsed is Json.Arr) {
                    val found = parsed.items.mapNotNull { it as? Json.Obj }.map { NpvConfig(it) }
                    if (found.isNotEmpty()) {
                        configs = found
                        continue
                    }
                } else if (parsed is Json.Obj && (parsed["v2rayProfile"] != null || parsed["sshConfig"] != null)) {
                    configs = listOf(NpvConfig(parsed))
                    continue
                }
            }
            if (version == null) version = plain.toIntOrNull()
        }
        if (configs == null) {
            throw CodecException("The .npvt decrypted, but none of its parts held a config list.")
        }
        if (version != null && version > 1) {
            throw CodecException("This .npvt needs a newer NPV Tunnel format (version $version).")
        }
        return configs
    }

    /** Builds a container the client can import. */
    fun encode(configs: List<NpvConfig>): String {
        if (configs.isEmpty()) throw CodecException("There is nothing to write.")
        val tables = NpvtTables.get()
        val servers = Json.Arr(configs.map { it.json as Json }.toMutableList()).stringify()
        // The header is followed by a newline, not a comma: a comma would leave an
        // empty first field, and a reader that splits on commas without dropping
        // empties (tunnelcodec does not) would take the version part for the configs.
        return HEADER + "\n" +
            part(tables, "1") + "," +
            part(tables, servers) + "," +
            part(tables, "{}")
    }

    private fun part(tables: NpvtTables, plaintext: String): String {
        val nonce = ByteArray(16).also { random.nextBytes(it) }
        val data = plaintext.toByteArray(Charsets.UTF_8)
        val sealed = tables.ctr(nonce + data)
        return Base64.getEncoder().encodeToString(nonce + sealed)
    }

    /** `npvt://` with the base64 JSON object the client exports a single profile as. */
    fun toLink(config: NpvConfig): String {
        val json = config.json.stringify().toByteArray(Charsets.UTF_8)
        return "npvt://" + Base64.getEncoder().encodeToString(json)
    }

    /**
     * Decodes an `npvt://` / `npvt-ssh://` link.
     *
     * Two shapes exist in the wild: the base64 JSON object the client exports,
     * and base64 of a whole `NPVT1` document. Both are accepted here, because
     * guessing wrong on the user's behalf is worse than trying the other one.
     */
    fun decodeLink(text: String): List<NpvConfig> {
        val trimmed = text.trim()
        val scheme = if (trimmed.lowercase().startsWith("npvt-ssh://")) "npvt-ssh://" else "npvt://"
        val body = trimmed.substring(scheme.length).trim()
        val decoded = base64Decode(body)?.toString(Charsets.UTF_8)?.trim()
            ?: throw CodecException("This $scheme link is not base64.")
        if (looksLike(decoded)) return decode(decoded)
        val parsed = Json.parseOrNull(decoded)
            ?: throw CodecException("This $scheme link does not hold a config.")
        val list = when (parsed) {
            is Json.Obj -> if (parsed["configs"] is Json.Arr) (parsed["configs"] as Json.Arr).items else listOf(parsed)
            is Json.Arr -> parsed.items
            else -> throw CodecException("This $scheme link does not hold a config.")
        }
        val configs = list.mapNotNull { it as? Json.Obj }.map { NpvConfig(it) }
        if (configs.isEmpty()) throw CodecException("This $scheme link holds no config.")
        return configs
    }

    fun base64Decode(text: String): ByteArray? {
        val clean = text.filterNot { it.isWhitespace() }
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        return runCatching { Base64.getDecoder().decode(padded) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull()
    }
}

/** A conversion that cannot be done, with a sentence the UI can show as it is. */
class CodecException(message: String) : Exception(message)
