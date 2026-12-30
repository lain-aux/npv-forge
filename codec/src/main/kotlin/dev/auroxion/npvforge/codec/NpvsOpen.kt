package dev.auroxion.npvforge.codec

/**
 * The open (`NPVO1`) NPV Tunnel export: a marker line and a plain JSON document
 * holding a `configs` list. Nothing in it is encrypted, which is what makes it
 * the safest thing this app can hand back to the client — no key, no passphrase,
 * no lock, just the same config objects a `.npvt` carries.
 */
object NpvsOpen {

    private const val MARKER = "NPVO1"

    fun looksLike(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith(MARKER)

    fun decode(text: String): List<NpvConfig> {
        var body = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (body.startsWith(MARKER)) body = body.substring(MARKER.length).trimStart('\r', '\n')
        val parsed = Json.parseOrNull(body) ?: throw CodecException("The NPVO1 payload is not JSON.")
        val configs = (parsed as? Json.Obj)?.arr("configs")
            ?: throw CodecException("This NPVO1 export has no 'configs' list.")
        val out = configs.items.mapNotNull { it as? Json.Obj }.map { NpvConfig(unwrap(it)) }
        if (out.isEmpty()) throw CodecException("This NPVO1 export lists no configs.")
        return out
    }

    /** Writes an export the client can import, one entry per config. */
    fun encode(configs: List<NpvConfig>): String {
        if (configs.isEmpty()) throw CodecException("There is nothing to write.")
        val root = Json.obj("configs" to Json.Arr(configs.map { it.json as Json }.toMutableList()))
        return MARKER + "\n" + root.stringify()
    }

    /**
     * The open export wraps each value in an `npvs1:` sentinel holding base64url.
     * A file written here uses plain JSON — the client reads both — but a file
     * that came from the app is unwrapped on the way in.
     */
    private fun unwrap(obj: Json.Obj): Json.Obj {
        val out = LinkedHashMap<String, Json>()
        for ((key, value) in obj.entries) out[key] = unwrapValue(value)
        return Json.Obj(out)
    }

    private fun unwrapValue(value: Json): Json = when (value) {
        is Json.Str -> {
            val text = value.value
            if (text.startsWith("npvs1:")) {
                val decoded = Npvt.base64Decode(text.removePrefix("npvs1:"))?.toString(Charsets.UTF_8)
                if (decoded != null) Json.Str(decoded) else value
            } else value
        }
        is Json.Obj -> unwrap(value)
        is Json.Arr -> Json.Arr(value.items.map { unwrapValue(it) }.toMutableList())
        else -> value
    }
}
