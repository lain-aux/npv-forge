package dev.auroxion.npvforge.codec

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The codec's own tests. The white-box vector below was produced by the Python
 * tunnelcodec this app's cipher is translated from, so a pass here means the two
 * implementations agree byte for byte — not just that the Kotlin one is
 * self-consistent.
 */
class CodecTest {

    private val pythonVector = "NPVT1\n" +
        "AAAAAAAAAAAAAAAAAAAAAG0=," +
        "AAECAwQFBgcICQoLDA0ODwPEDKWxP5zvjlIep8SJgyaM9wzn8jOdDsYVQrGVwIFE940A+P5m21CWAxyq9CXNE3DYDPGrcIq53DjkscNXmVdzkRzl43zNwJhSkbHfY8wHjJ0U+eJ+28HHGHqx0lfNFDzaDPHyIJaWwFLP4MSnyyW0zF28vyCdQY5SK6PExYFZXs9Psrw9mC+WSsSF8iKDWmr3ep+AfcgwhSs7sNvS/j1rzFrx8AmRCscEaZnUFs8TZ+RNubw0pF/JDXE=" +
        "," +
        "CQkJCQkJCQkJCQkJCQkJCTLD"

    @Test
    fun decodesAContainerWrittenByPython() {
        val configs = Npvt.decode(pythonVector)
        assertEquals(1, configs.size)
        assertEquals("Test SSH", configs[0].name)
        assertEquals(NpvConfig.Kind.SSH, configs[0].kind)
        assertEquals("1.2.3.4:22", configs[0].endpoint)
    }

    @Test
    fun roundTripsThroughTheContainer() {
        val original = Links.parse(
            "vless://11111111-2222-3333-4444-555555555555@sg1.example.net:443" +
                "?encryption=none&security=tls&type=ws&path=%2Fws&host=sg1.example.net&sni=sg1.example.net#SG%20premium"
        )
        val file = Converter.toNpvtFile(listOf(original))
        assertTrue(file.startsWith("NPVT1"))
        val back = Npvt.decode(file)
        assertEquals(1, back.size)
        assertEquals("SG premium", back[0].name)
        assertEquals(NpvConfig.Kind.VLESS, back[0].kind)
        assertEquals("sg1.example.net:443", back[0].endpoint)
    }

    @Test
    fun readsVlessLinksAndWritesThemBack() {
        val parsed = Converter.parse(
            "vless://11111111-2222-3333-4444-555555555555@sg1.example.net:443?encryption=none&security=tls&type=ws&path=%2Fws&sni=sg1.example.net#SG"
        )
        assertEquals(1, parsed.configs.size)
        val config = parsed.configs[0]
        val profile = assertNotNull(config.json.obj("v2rayProfile"))
        assertEquals(5, profile.int("configType"))
        assertEquals("sg1.example.net", profile.str("server"))
        assertEquals(443, profile.int("serverPort"))
        assertEquals("11111111-2222-3333-4444-555555555555", profile.str("password"))
        assertEquals("ws", profile.str("network"))
        assertEquals("tls", profile.str("security"))
        assertEquals("/ws", profile.str("path"))

        val link = assertNotNull(Converter.toShareLink(config))
        assertTrue(link.startsWith("vless://11111111-2222-3333-4444-555555555555@sg1.example.net:443?"))
        assertTrue(link.contains("type=ws"))
        assertTrue(link.endsWith("#SG"))
    }

    @Test
    fun readsVmessLinksAndWritesThemBack() {
        val link = Links.build(
            Links.parse(
                "vmess://eyJ2IjoiMiIsInBzIjoiSlAgbm9kZSIsImFkZCI6ImpwLmV4YW1wbGUubmV0IiwicG9ydCI6IjQ0MyIsImlkIjoiYWJjZC0xMjM0IiwibmV0Ijoid3MiLCJob3N0IjoianAuZXhhbXBsZS5uZXQiLCJwYXRoIjoiL3ZtZXNzIiwidGxzIjoidGxzIiwic25pIjoianAuZXhhbXBsZS5uZXQifQ=="
            )
        )
        assertNotNull(link)
        val reparsed = Links.parse(link)
        assertEquals(NpvConfig.Kind.VMESS, reparsed.kind)
        assertEquals("jp.example.net:443", reparsed.endpoint)
    }

    @Test
    fun writesAnOpenExportTheDecoderReadsBack() {
        val configs = Converter.parse(
            "vless://aaaa@a.example.net:443?security=tls&type=grpc&serviceName=gsvc#A\n" +
                "trojan://secret@b.example.net:8443?sni=b.example.net#B"
        ).configs
        assertEquals(2, configs.size)
        val export = Converter.toOpenExport(configs)
        assertTrue(export.startsWith("NPVO1\n"))
        val back = NpvsOpen.decode(export)
        assertEquals(listOf("A", "B"), back.map { it.name })
    }

    @Test
    fun readsTheNpvtLinkTheClientExports() {
        val config = Links.parse("vless://uuid-1@host.example:443?security=tls#Node")
        val link = Converter.toNpvtLink(config)
        val back = Npvt.decodeLink(link)
        assertEquals(1, back.size)
        assertEquals("Node", back[0].name)
    }

    @Test
    fun saysWhatItCannotReadInsteadOfGuessing() {
        val error = runCatching { Converter.parse("hello world") }.exceptionOrNull()
        assertTrue(error is CodecException)
        assertTrue(error.message!!.contains("npvt"))
    }
}
