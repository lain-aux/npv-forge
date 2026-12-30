package dev.auroxion.npvforge.codec

/**
 * One door in: whatever was pasted or opened is identified, decoded and handed
 * back as NPV Tunnel config objects; and one door out: those objects as a
 * `.npvt` file, an `NPVO1` export, an `npvt://` link or a V2Ray share link.
 */
object Converter {

    /** What one input turned out to be. */
    data class Parsed(
        val configs: List<NpvConfig>,
        val source: String,
        val notes: List<String> = emptyList(),
    )

    /**
     * Reads [raw] as any supported input.
     *
     * @param filename the name the text arrived under, if it came from a file;
     *   it only breaks ties and gives the UI something to show.
     */
    fun parse(raw: String, filename: String? = null): Parsed {
        val text = raw.trim().trimStart('\uFEFF')
        if (text.isEmpty()) throw CodecException("Nothing to convert: the input is empty.")

        if (Npvt.looksLikeLink(text)) {
            val scheme = if (text.lowercase().startsWith("npvt-ssh://")) "npvt-ssh://" else "npvt://"
            return Parsed(Npvt.decodeLink(text), "$scheme link")
        }
        if (Npvt.looksLike(text)) {
            return Parsed(Npvt.decode(text), filename ?: ".npvt file")
        }
        if (NpvsOpen.looksLike(text)) {
            return Parsed(NpvsOpen.decode(text), filename ?: "NPVO1 export")
        }
        if (text.startsWith("{") || text.startsWith("[")) {
            return parseJson(text, filename)
        }
        if (Links.looksLike(text) || text.lineSequence().any { Links.looksLike(it) }) {
            val links = Links.extract(text)
            if (links.isEmpty()) throw CodecException("No VLESS, VMess or Trojan link was found in this text.")
            val configs = ArrayList<NpvConfig>()
            val failed = ArrayList<String>()
            for (link in links) {
                try {
                    configs.add(Links.parse(link))
                } catch (e: CodecException) {
                    failed.add(e.message ?: "a link could not be read")
                }
            }
            if (configs.isEmpty()) throw CodecException(failed.firstOrNull() ?: "No link could be read.")
            val notes = if (failed.isEmpty()) emptyList() else listOf("${failed.size} link(s) skipped: ${failed.first()}")
            return Parsed(configs, if (links.size == 1) "share link" else "${links.size} share links", notes)
        }
        throw CodecException(
            "This is not something the app reads. It takes .npvt and .npvs files, npvt:// links, " +
                "and VLESS, VMess or Trojan share links."
        )
    }

    private fun parseJson(text: String, filename: String?): Parsed {
        val parsed = Json.parseOrNull(text)
            ?: throw CodecException("This looks like JSON but does not parse.")
        // A whole v2ray/xray client config: use its proxy outbound.
        if (parsed is Json.Obj) {
            val configs = parsed.arr("configs")
            if (configs != null) {
                return Parsed(configs.items.mapNotNull { it as? Json.Obj }.map { NpvConfig(it) }, filename ?: "NPV export")
            }
            val outbounds = parsed.arr("outbounds")
            if (outbounds != null) {
                val proxy = outbounds.items.filterIsInstance<Json.Obj>().firstOrNull {
                    it.str("protocol") in setOf("vmess", "vless", "trojan")
                } ?: throw CodecException("This JSON config has no VMess, VLESS or Trojan outbound.")
                return Parsed(listOf(outboundToConfig(proxy)), filename ?: "V2Ray JSON")
            }
            if (parsed.obj("v2rayProfile") != null || parsed.obj("sshConfig") != null || parsed["address"] != null) {
                return Parsed(listOf(NpvConfig(parsed)), filename ?: "NPV config JSON")
            }
        }
        if (parsed is Json.Arr) {
            val configs = parsed.items.mapNotNull { it as? Json.Obj }.map { NpvConfig(it) }
            if (configs.isNotEmpty()) return Parsed(configs, filename ?: "JSON list")
        }
        throw CodecException("This JSON does not hold a tunnel config.")
    }

    private fun outboundToConfig(outbound: Json.Obj): NpvConfig {
        val protocol = outbound.str("protocol")
        val stream = outbound.obj("streamSettings")
        val settings = outbound.obj("settings")
        val server = settings?.arr("vnext")?.get(0) as? Json.Obj
            ?: settings?.arr("servers")?.get(0) as? Json.Obj
            ?: throw CodecException("This outbound names no server.")
        val user = server.arr("users")?.get(0) as? Json.Obj
        val host = server.str("address")
        val port = server.int("port", 443)
        val type = when (protocol) {
            "vmess" -> 1
            "vless" -> 5
            "trojan" -> 6
            else -> throw CodecException("$protocol is not a protocol NPV Tunnel imports.")
        }
        val network = stream?.str("network")?.ifBlank { "tcp" } ?: "tcp"
        val security = stream?.str("security")?.ifBlank { "none" } ?: "none"
        val tls = stream?.obj("tlsSettings")
        val ws = stream?.obj("wsSettings")
        val grpc = stream?.obj("grpcSettings")
        val profile = Json.obj(
            "configType" to Json.Num(type),
            "server" to Json.Str(host),
            "serverPort" to Json.Num(port),
            "password" to Json.Str(user?.str("id").orEmpty().ifBlank { server.str("password") }),
            "alterId" to Json.Num(user?.int("alterId", 0) ?: 0),
            "method" to Json.Str(user?.str("encryption")?.ifBlank { user.str("security") } ?: "auto"),
            "network" to Json.Str(network),
            "security" to Json.Str(security),
            "sni" to Json.Str(tls?.str("serverName").orEmpty()),
            "fingerPrint" to Json.Str(tls?.str("fingerprint").orEmpty()),
            "path" to Json.Str(ws?.str("path")?.ifBlank { grpc?.str("serviceName") }.orEmpty()),
            "host" to Json.Str((ws?.obj("headers"))?.str("Host").orEmpty()),
            "serviceName" to Json.Str(grpc?.str("serviceName").orEmpty()),
        )
        val name = host.ifBlank { "Imported config" }
        return NpvConfig(Json.obj("name" to Json.Str(name), "address" to Json.Str(host), "v2rayProfile" to profile))
    }

    // ----------------------------------------------------------------- out

    /** A `.npvt` file the client imports, carrying every config. */
    fun toNpvtFile(configs: List<NpvConfig>): String = Npvt.encode(configs)

    /** An `npvt://` link for one config. */
    fun toNpvtLink(config: NpvConfig): String = Npvt.toLink(config)

    /** An `NPVO1` open export carrying every config. */
    fun toOpenExport(configs: List<NpvConfig>): String = NpvsOpen.encode(configs)

    /** The V2Ray share link for a config, when it has a V2Ray profile. */
    fun toShareLink(config: NpvConfig): String? = Links.build(config)

    /** A readable JSON view, for the details panel. */
    fun toPrettyJson(config: NpvConfig): String = Pretty.print(config.json)
}

/** Indented JSON, for the details panel only. */
internal object Pretty {
    fun print(value: Json, indent: Int = 0): String {
        val pad = "  ".repeat(indent)
        val inner = "  ".repeat(indent + 1)
        return when (value) {
            is Json.Obj -> if (value.entries.isEmpty()) "{}" else value.entries.entries.joinToString(",\n", "{\n", "\n$pad}") {
                inner + Json.Str(it.key).stringify() + ": " + print(it.value, indent + 1)
            }
            is Json.Arr -> if (value.items.isEmpty()) "[]" else value.items.joinToString(",\n", "[\n", "\n$pad]") {
                inner + print(it, indent + 1)
            }
            else -> value.stringify()
        }
    }
}
