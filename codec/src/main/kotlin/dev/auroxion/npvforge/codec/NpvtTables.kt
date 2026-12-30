package dev.auroxion.npvforge.codec

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * The white-box lookup tables NPV Tunnel uses instead of a key.
 *
 * They are protocol constants of the client, not user secrets, and ship inside
 * the APK as `npvt_tables.json.gz` — the same file tunnelcodec carries. The JSON
 * holds four tables: `p2` (96 x 16 x 16 nibble boxes), `p3` and `p5` (16 x 256
 * 32-bit boxes) and `p4` (16 x 256 byte boxes).
 */
internal class NpvtTables private constructor(
    private val xorTable: IntArray,   // 96 * 16 * 16
    private val tyTable: IntArray,    // 16 * 256
    private val mbTable: IntArray,    // 16 * 256
    private val lastTable: IntArray,  // 16 * 256
) {
    private fun x(i: Int, a: Int, b: Int): Int = xorTable[(i * 16 + (a and 15)) * 16 + (b and 15)]
    private fun tBox(i: Int, v: Int): Int = tyTable[i * 256 + (v and 0xFF)]
    private fun mBox(i: Int, v: Int): Int = mbTable[i * 256 + (v and 0xFF)]

    /** The permutation applied at the start of every round. */
    private val permutation = intArrayOf(0, 5, 10, 15, 4, 9, 14, 3, 8, 13, 2, 7, 12, 1, 6, 11)

    /** One 16-byte keystream block, the same substitution-permutation network as the client. */
    fun encryptBlock(block: ByteArray): ByteArray {
        var state = IntArray(16) { block[it].toInt() and 0xFF }
        // Round 0: shift, then the T-box / mixing layer, then the same again.
        state = IntArray(16) { state[permutation[it]] }
        var mid = IntArray(16)
        for (col in 0 until 4) {
            val t = IntArray(4) { tBox(col * 4 + it, state[col * 4 + it]) }
            for (row in 0 until 4) {
                val idx = col * 24 + row * 6
                val shHi = 28 - row * 8
                val shLo = 24 - row * 8
                val x1Hi = x(idx, t[0] ushr shHi, t[1] ushr shHi)
                val x2Hi = x(idx + 1, t[2] ushr shHi, t[3] ushr shHi)
                val hi = x(idx + 4, x1Hi, x2Hi)
                val x1Lo = x(idx + 2, t[0] ushr shLo, t[1] ushr shLo)
                val x2Lo = x(idx + 3, t[2] ushr shLo, t[3] ushr shLo)
                val lo = x(idx + 5, x1Lo, x2Lo)
                mid[col * 4 + row] = ((hi shl 4) or lo) and 0xFF
            }
        }
        val next = IntArray(16)
        for (col in 0 until 4) {
            val t = IntArray(4) { mBox(col * 4 + it, mid[col * 4 + it]) }
            for (row in 0 until 4) {
                val idx = col * 24 + row * 6
                val shHi = 28 - row * 8
                val shLo = 24 - row * 8
                val x1Hi = x(idx, t[0] ushr shHi, t[1] ushr shHi)
                val x2Hi = x(idx + 1, t[2] ushr shHi, t[3] ushr shHi)
                val hi = x(idx + 4, x1Hi, x2Hi)
                val x1Lo = x(idx + 2, t[0] ushr shLo, t[1] ushr shLo)
                val x2Lo = x(idx + 3, t[2] ushr shLo, t[3] ushr shLo)
                val lo = x(idx + 5, x1Lo, x2Lo)
                next[col * 4 + row] = ((hi shl 4) or lo) and 0xFF
            }
        }
        // Last round: the shift and the final boxes, no mixing layer.
        val shifted = IntArray(16) { next[permutation[it]] }
        return ByteArray(16) { lastTable[it * 256 + shifted[it]].toByte() }
    }

    /**
     * Counter mode over `nonce(16) || data`. Encryption and decryption are the
     * same call, as with any stream cipher.
     */
    fun ctr(nonceAndData: ByteArray): ByteArray {
        require(nonceAndData.size >= 16) { "npvt part is shorter than its 16-byte nonce" }
        val counter = ByteArray(16) { nonceAndData[it] }
        val body = nonceAndData.size - 16
        val out = ByteArray(body)
        var stream = ByteArray(16)
        for (i in 0 until body) {
            if (i and 15 == 0) {
                stream = encryptBlock(counter)
                for (k in 15 downTo 0) {
                    counter[k] = ((counter[k].toInt() + 1) and 0xFF).toByte()
                    if (counter[k].toInt() != 0) break
                }
            }
            out[i] = (stream[i and 15].toInt() xor (nonceAndData[16 + i].toInt() and 0xFF)).toByte()
        }
        return out
    }

    companion object {
        @Volatile
        private var cached: NpvtTables? = null

        fun get(): NpvtTables = cached ?: synchronized(this) {
            cached ?: load().also { cached = it }
        }

        private fun load(): NpvtTables {
            val stream = NpvtTables::class.java.getResourceAsStream("/npvt_tables.json.gz")
                ?: throw IllegalStateException("npvt_tables.json.gz is missing from the build")
            val text = stream.use { raw -> GZIPInputStream(ByteArrayInputStream(raw.readBytes())).use { String(it.readBytes(), Charsets.UTF_8) } }
            val root = Json.parse(text) as Json.Obj

            val p2 = root["p2"] as Json.Arr
            val round = p2[0] as Json.Arr
            val xor = IntArray(round.size() * 256)
            for (i in 0 until round.size()) {
                val a = round[i] as Json.Arr
                for (j in 0 until 16) {
                    val b = a[j] as Json.Arr
                    for (k in 0 until 16) xor[i * 256 + j * 16 + k] = (b[k] as Json.Num).raw.toInt()
                }
            }
            fun box(node: Json?, nestedByRound: Boolean): IntArray {
                val outer = node as Json.Arr
                // p3 and p5 carry one list per round; p4 is a flat 16 x 256 table.
                val rows = if (nestedByRound) outer[0] as Json.Arr else outer
                val out = IntArray(16 * 256)
                for (i in 0 until 16) {
                    val row = rows[i] as Json.Arr
                    for (v in 0 until 256) {
                        out[i * 256 + v] = (row[v] as Json.Num).raw.toLong().toInt()
                    }
                }
                return out
            }
            return NpvtTables(xor, box(root["p3"], true), box(root["p5"], true), box(root["p4"], false))
        }
    }
}
