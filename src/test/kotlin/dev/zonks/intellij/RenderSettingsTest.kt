package dev.zonks.intellij

import com.intellij.util.xmlb.XmlSerializer
import org.jdom.Element
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class RenderSettingsTest {
    @Test fun `legacy settings with retired Markdown and look options still load`() {
        val legacy = Element("state").addContent(Element("option").setAttribute("name", "markdownBlocks").setAttribute("value", "false"))
        legacy.addContent(Element("option").setAttribute("name", "handDrawn").setAttribute("value", "true"))
        legacy.addContent(Element("option").setAttribute("name", "background").setAttribute("value", "#123456"))
        val settings = XmlSerializer.deserialize(legacy, ZonksSettings.Data::class.java)
        assertEquals(ZonksSettings.Data(background = "#123456"), settings)
        assertEquals("zonks", settings.options(false).theme)
        assertEquals("zonks-dark", settings.options(true).theme)
        assertEquals("default", settings.options(false).look)
        assertTrue(settings.liftLimits)
        assertEquals(5, settings.timeoutSeconds)
    }

    @Test fun `fixed preset and custom options survive persistence and appearance changes`() {
        val settings = ZonksSettings.Data(theme = "neo", look = "comic", background = "#123456",
            layoutWidth = 800, timeoutSeconds = 12, liftLimits = false)
        val restored = XmlSerializer.deserialize(XmlSerializer.serialize(settings), ZonksSettings.Data::class.java)
        val expected = RenderOptions("neo", "comic", "#123456", 800, 12, false)
        assertEquals(expected, restored.options(false))
        assertEquals(expected, restored.options(true))
    }

    @Test fun `source byte limits include the boundary in both modes`() {
        for (lift in listOf(false, true)) {
            val options = ZonksSettings.Data(liftLimits = lift).options(false)
            val limit = if (lift) 1_048_576 else 256_000
            val unicode = "😀".repeat(limit / 4)
            assertTrue(options.accepts(unicode))
            assertFalse(options.accepts(unicode + "a"))
            assertFalse(options.accepts("a".repeat(limit + 1)))
        }
    }
}
