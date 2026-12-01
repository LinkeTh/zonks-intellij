package dev.zonks.intellij.markdown

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiagramFenceTest {
    @Test fun `preview and export recognize only diagram fences`() {
        for (language in listOf("mermaid", "zonks", " MERMAID ", "Zonks")) {
            assertTrue(isDiagramLanguage(language))
        }
        for (language in listOf(null, "", "text", "zonkscript", "not-mermaid")) {
            assertFalse(isDiagramLanguage(language))
        }
    }
}
