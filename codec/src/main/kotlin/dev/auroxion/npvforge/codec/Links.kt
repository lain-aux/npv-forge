package dev.auroxion.npvforge.codec

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

/**
 * The V2Ray-family share links: `vless://`, `vmess://`, `trojan://`.
 *
 * A link is turned into the NPV Tunnel config object rather than kept as text,
 * because NPV stores the same facts under its own field names (`v2rayProfile`)
 * and imports them through that object.
 */
object Links {

    private val schemes = listOf("vless://", "vmess://", "trojan://")

    fun looksLike(text: String): Boolean {
        val head = text.trim().lowercase()
        return schemes.any { head.startsWith(it) }
    }

    /** Every link inside a block of text, one per line or several per line. */
    fun extract(text: String): List<String> {
        val out = ArrayList<String>()
        for (line in text.lines()) {
            var index = 0
            val lower = line.lowercase()
            while (true) {
                val hits = schemes.map { lower.indexOf(it, index) }.filter { it >= 0 }
                if (hits.isEmpty()) break
                val start = hits.min()
                var end = line.length
                for (scheme in schemes) {
                    val next = lower.indexOf(scheme, start + 1)
                    if (next in 1 until end) end = next
                }
                val link = line.substring(start, end).trim().trimEnd('"', '\'', '`', ')', ']', '}', '>', ',', ';')
                if (link.length > link.indexOf("://") + 3) out.add(link)
                index = end
                if (index >= line.length) break
            }
        }
        return out
    }

    fun parse(link: String): NpvConfig {
        val text = link.trim()
        return when {
            text.lowercase().startsWith("vless://") -> vless(text)
            text.lowercase().startsWith("vmess://") -> vmess(text)
            text.lowercase().startsWith("trojan://") -> trojan(text)
            else -> throw CodecException("Not a VLESS, VMess or Trojan link.")
        }
    }

    // ------------------------------------------------------------------ in

    private fun vless(link: String): NpvConfig {
        val uri = uri(link)
        val query = query(uri)
        val host = uri.host ?: throw CodecException("This VLESS link has no server address.")
        val port = portOf(uri)
        val uuid = decode(uri.userInfo ?: "").ifBlank { throw CodecException("This VLESS link has no user id.") }
        val name = fragment(uri).ifBlank { "$host:$port" }
        val security = query["security"]?.ifBlank { "none" } ?: "none"
        val profile = Json.obj(
            "configType" to Json.Num(5),
            "server" to Json.Str(host),
            "serverPort" to Json.Num(port),
            "password" to Json.Str(uuid),
            "method" to Json.Str(query["encryption"]?.ifBlank { "none" } ?: "none"),
            "network" to Json.Str(query["type"]?.ifBlank { "tcp" } ?: "tcp"),
            "security" to Json.Str(security),
            "sni" to Json.Str(query["sni"] ?: query["host"] ?: ""),
            "fingerPrint" to Json.Str(query["fp"] ?: ""),
            "alpn" to Json.Str(query["alpn"] ?: ""),
            "path" to Json.Str(query["path"] ?: ""),
            "host" to Json.Str(query["host"] ?: ""),
            "serviceName" to Json.Str(query["serviceName"] ?: ""),
            "mode" to Json.Str(query["mode"] ?: ""),
            "flow" to Json.Str(query["flow"] ?: ""),
            "publicKey" to Json.Str(query["pbk"] ?: ""),
            "shortId" to Json.Str(query["sid"] ?: ""),
            "spiderX" to Json.Str(query["spx"] ?: ""),
        )
        return NpvConfig(Json.obj("name" to Json.Str(name), "address" to Json.Str(host), "v2rayProfile" to profile))
    }

    private fun vmess(link: String): NpvConfig {
        val body = link.trim().substring("vmess://".length).trim()
        // v2rayN form: base64 of a JSON object.
        val decoded = Npvt.base64Decode(body)?.toString(Charsets.UTF_8)
        if (decoded != null) {
            val obj = Json.parseOrNull(decoded) as? Json.Obj
            if (obj != null) {
                val host = obj.str("add")
                if (host.isBlank()) throw CodecException("This VMess link has no server address.")
                val port = obj.int("port", 443)
                val name = obj.str("ps").ifBlank { "$host:$port" }
                val profile = Json.obj(
                    "configType" to Json.Num(1),
                    "server" to Json.Str(host),
                    "serverPort" to Json.Num(port),
                    "password" to Json.Str(obj.str("id")),
                    "alterId" to Json.Num(obj.int("aid", 0)),
                    "method" to Json.Str(obj.str("scy").ifBlank { "auto" }),
                    "network" to Json.Str(obj.str("net").ifBlank { "tcp" }),
                    "security" to Json.Str(if (obj.bool("tls")) "tls" else "none"),
                    "sni" to Json.Str(obj.str("sni").ifBlank { obj.str("host") }),
                    "fingerPrint" to Json.Str(obj.str("fp")),
                    "alpn" to Json.Str(obj.str("alpn")),
                    "path" to Json.Str(obj.str("path")),
                    "host" to Json.Str(obj.str("host")),
                    "headerType" to Json.Str(obj.str("type").ifBlank { "none" }),
                )
                return NpvConfig(Json.obj("name" to Json.Str(name), "address" to Json.Str(host), "v2rayProfile" to profile))
            }
        }
        // URI form: vmess://uuid@host:port?...#name
        if (body.contains('@')) {
            val uri = uri(link)
            val query = query(uri)
            val host = uri.host ?: throw CodecException("This VMess link has no server address.")
            val port = portOf(uri)
            val uuid = decode(uri.userInfo ?: "")
            if (uuid.isBlank()) throw CodecException("This VMess link has no user id.")
            val name = fragment(uri).ifBlank { "$host:$port" }
            val profile = Json.obj(
                "configType" to Json.Num(1),
                "server" to Json.Str(host),
                "serverPort" to Json.Num(port),
                "password" to Json.Str(uuid),
                "alterId" to Json.Num(query["aid"]?.toIntOrNull() ?: 0),
                "method" to Json.Str(query["scy"] ?: "auto"),
                "network" to Json.Str(query["type"]?.ifBlank { "tcp" } ?: "tcp"),
                "security" to Json.Str(query["security"]?.ifBlank { "none" } ?: "none"),
                "sni" to Json.Str(query["sni"] ?: query["host"] ?: ""),
                "path" to Json.Str(query["path"] ?: ""),
                "host" to Json.Str(query["host"] ?: ""),
            )
            return NpvConfig(Json.obj("name" to Json.Str(name), "address" to Json.Str(host), "v2rayProfile" to profile))
        }
        throw CodecException("This VMess link is neither base64 JSON nor a vmess:// URI.")
    }

    private fun trojan(link: String): NpvConfig {
        val uri = uri(link)
        val query = query(uri)
        val host = uri.host ?: throw CodecException("This Trojan link has no server address.")
        val port = portOf(uri)
        val password = decode(uri.userInfo ?: "")
        if (password.isBlank()) throw CodecException("This Trojan link has no password.")
        val name = fragment(uri).ifBlank { "$host:$port" }
        val profile = Json.obj(
            "configType" to Json.Num(6),
            "server" to Json.Str(host),
            "serverPort" to Json.Num(port),
            "password" to Json.Str(password),
            "network" to Json.Str(query["type"]?.ifBlank { "tcp" } ?: "tcp"),
            "security" to Json.Str(query["security"]?.ifBlank { "tls" } ?: "tls"),
            "sni" to Json.Str(query["sni"] ?: query["peer"] ?: ""),
            "fingerPrint" to Json.Str(query["fp"] ?: ""),
            "path" to Json.Str(query["path"] ?: ""),
            "host" to Json.Str(query["host"] ?: ""),
        )
        return NpvConfig(Json.obj("name" to Json.Str(name), "address" to Json.Str(host), "v2rayProfile" to profile))
    }

    // ----------------------------------------------------------------- out

    /** The share link a config's V2Ray profile maps back to, or null when it is not one. */
    fun build(config: NpvConfig): String? {
        val profile = config.json.obj("v2rayProfile") ?: return null
        val host = profile.str("server").ifBlank { config.json.str("address") }
        val port = profile.int("serverPort")
        if (host.isBlank() || port <= 0) return null
        return when (profile.int("configType")) {
            5 -> vlessLink(config, profile, host, port)
            1 -> vmessLink(config, profile, host, port)
            6 -> trojanLink(config, profile, host, port)
            else -> null
        }
    }

    private fun vlessLink(config: NpvConfig, profile: Json.Obj, host: String, port: Int): String {
        val params = LinkedHashMap<String, String>()
        params["encryption"] = profile.str("method").ifBlank { "none" }
        params["security"] = profile.str("security").ifBlank { "none" }
        val network = profile.str("network").ifBlank { "tcp" }
        if (network != "tcp") params["type"] = network
        if (profile.str("sni").isNotBlank()) params["sni"] = profile.str("sni")
        if (profile.str("path").isNotBlank()) params["path"] = profile.str("path")
        if (profile.str("host").isNotBlank()) params["host"] = profile.str("host")
        if (profile.str("serviceName").isNotBlank()) params["serviceName"] = profile.str("serviceName")
        if (profile.str("mode").isNotBlank()) params["mode"] = profile.str("mode")
        if (profile.str("flow").isNotBlank()) params["flow"] = profile.str("flow")
        if (profile.str("fingerPrint").isNotBlank()) params["fp"] = profile.str("fingerPrint")
        if (profile.str("alpn").isNotBlank()) params["alpn"] = profile.str("alpn")
        if (profile.str("publicKey").isNotBlank()) params["pbk"] = profile.str("publicKey")
        if (profile.str("shortId").isNotBlank()) params["sid"] = profile.str("shortId")
        if (profile.str("spiderX").isNotBlank()) params["spx"] = profile.str("spiderX")
        return "vless://" + encode(profile.str("password")) + "@" + host + ":" + port +
            "?" + params.entries.joinToString("&") { encode(it.key) + "=" + encode(it.value) } +
            "#" + encode(config.name)
    }

    private fun vmessLink(config: NpvConfig, profile: Json.Obj, host: String, port: Int): String {
        val obj = Json.obj(
            "v" to Json.Str("2"),
            "ps" to Json.Str(config.name),
            "add" to Json.Str(host),
            "port" to Json.Str(port.toString()),
            "id" to Json.Str(profile.str("password")),
            "aid" to Json.Str(profile.int("alterId", 0).toString()),
            "scy" to Json.Str(profile.str("method").ifBlank { "auto" }),
            "net" to Json.Str(profile.str("network").ifBlank { "tcp" }),
            "type" to Json.Str(profile.str("headerType").ifBlank { "none" }),
            "host" to Json.Str(profile.str("host")),
            "path" to Json.Str(profile.str("path")),
            "tls" to Json.Str(if (profile.str("security") == "tls") "tls" else ""),
            "sni" to Json.Str(profile.str("sni")),
            "alpn" to Json.Str(profile.str("alpn")),
            "fp" to Json.Str(profile.str("fingerPrint")),
        )
        return "vmess://" + Base64.getEncoder().encodeToString(obj.stringify().toByteArray(Charsets.UTF_8))
    }

    private fun trojanLink(config: NpvConfig, profile: Json.Obj, host: String, port: Int): String {
        val params = LinkedHashMap<String, String>()
        val network = profile.str("network").ifBlank { "tcp" }
        if (network != "tcp") params["type"] = network
        if (profile.str("sni").isNotBlank()) params["sni"] = profile.str("sni")
        if (profile.str("path").isNotBlank()) params["path"] = profile.str("path")
        if (profile.str("host").isNotBlank()) params["host"] = profile.str("host")
        if (profile.str("fingerPrint").isNotBlank()) params["fp"] = profile.str("fingerPrint")
        val suffix = if (params.isEmpty()) "" else "?" + params.entries.joinToString("&") { encode(it.key) + "=" + encode(it.value) }
        return "trojan://" + encode(profile.str("password")) + "@" + host + ":" + port + suffix + "#" + encode(config.name)
    }

    // --------------------------------------------------------------- helpers

    private fun uri(link: String): URI = try {
        URI(link.trim())
    } catch (e: Exception) {
        throw CodecException("This link is not a valid URI.")
    }

    private fun portOf(uri: URI): Int {
        val port = if (uri.port > 0) uri.port else 443
        if (port > 65535) throw CodecException("This link names port $port, which no connection can use.")
        return port
    }

    private fun fragment(uri: URI): String = decode(uri.rawFragment ?: "")

    private fun query(uri: URI): Map<String, String> {
        val raw = uri.rawQuery ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isBlank()) continue
            val key = decode(pair.substringBefore('='))
            val value = decode(pair.substringAfter('=', ""))
            out[key] = value
        }
        return out
    }

    private fun decode(text: String): String = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (e: Exception) {
        text
    }

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
