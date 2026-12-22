package dev.zonks.intellij

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.URI

class EngineAssetsTest {
    @Test fun `worker can load the engine and every font of its manifest`() {
        EngineAssets().use { assets ->
            fun get(path: String): ByteArray {
                val connection = URI(assets.page).resolve(path).toURL().openConnection() as HttpURLConnection
                assertEquals(200, connection.responseCode, path)
                return connection.inputStream.use { it.readBytes() }
            }
            for (path in listOf("index.html", "host.js", "worker.js", "zonks_wasm.js")) assertTrue(get(path).isNotEmpty(), path)
            assertEquals("\u0000asm", get("zonks_wasm_bg.wasm").copyOf(4).toString(Charsets.ISO_8859_1))
            val fonts = JsonParser.parseString(get("fonts/fonts.json").decodeToString()).asJsonArray.map { it.asJsonObject["file"].asString }
            assertTrue("NotoSans-Regular.ttf" in fonts)
            for (font in fonts) assertTrue(get("fonts/$font").isNotEmpty(), font)
        }
    }

    @Test fun `licenses named by the engine notices are bundled`() {
        val notices = resource("/licenses/zonks/THIRD_PARTY_NOTICES.md")
        val licenses = Regex("""`(crates/[\w/-]+/[\w-]*LICENSE)`""").findAll(notices).map { it.groupValues[1] }.toSet()
        assertTrue(licenses.isNotEmpty())
        for (license in licenses + "crates/zonks/src/diagrams/graph/measure/rough/ROUGHJS-LICENSE") {
            assertTrue(resource("/licenses/zonks/$license").isNotBlank(), license)
        }
    }

    @Test fun `release notes start with the plugin version`() {
        val version = System.getProperty("zonks.plugin.version")
        val notes = resource("/META-INF/plugin.xml").substringAfter("<change-notes>")
        assertEquals(version, Regex("""<b>([\d.]+)</b>""").find(notes)?.groupValues?.get(1))
        assertTrue(notes.contains("Zonks $version engine"))
    }

    private fun resource(path: String) = checkNotNull(javaClass.getResourceAsStream(path)) { path }.use { it.readBytes().decodeToString() }
}
