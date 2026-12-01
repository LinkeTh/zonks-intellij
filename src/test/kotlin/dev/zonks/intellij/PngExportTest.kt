package dev.zonks.intellij

import com.intellij.openapi.progress.ProcessCanceledException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class PngExportTest {
    @Test fun `cancelled replacement preserves original and removes partial file`(@TempDir directory: Path) {
        val destination = Files.writeString(directory.resolve("diagram.png"), "original")

        assertThrows(ProcessCanceledException::class.java) {
            PngExport.writePng(destination, byteArrayOf(1, 2)) { throw ProcessCanceledException() }
        }
        assertEquals("original", Files.readString(destination))
        assertEquals(listOf(destination), Files.list(directory).use { it.toList() })
    }
}
