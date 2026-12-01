package dev.zonks.intellij.markdown

import org.jsoup.Jsoup
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class MarkdownPageTest {
    @Test fun `whole document preserves GFM and finds fenced diagrams in nested blocks`() {
        val page = markdownPage("""
            # Notes
            ## Notes

            > ~~~MERMAID
            > flowchart LR
            >   A["<&>"] --> B
            > ~~~

            ~~~zonks
            sequenceDiagram
            ~~~

            ~~~text
            mermaid
            ~~~

            - [x] checked

            | name |
            | ---- |
            | text |

            [See notes](#notes)
        """.trimIndent())
        val doc = Jsoup.parse(page.html)
        assertEquals(listOf("flowchart LR\n  A[\"<&>\"] --> B", "sequenceDiagram"), page.diagrams.values.toList())
        assertEquals(page.diagrams.keys.toList(), doc.select("figure").eachAttr("data-zonks"))
        assertEquals("mermaid", doc.select("pre code").text())
        assertEquals("notes-1", doc.select("h2").attr("id"))
        assertEquals("#notes", doc.select("a").attr("href"))
        assertTrue(doc.select("input[checked][disabled]").isNotEmpty())
        assertEquals("text", doc.select("tbody td").text())
    }

    @Test fun `duplicate diagrams share a result and ordinary Markdown needs no renderer`() {
        val block = "~~~mermaid\nflowchart TD\n~~~"
        val page = markdownPage("$block\n\n$block")
        assertEquals(1, page.diagrams.size)
        assertEquals(2, Jsoup.parse(page.html).select("figure").size)
        val plain = markdownPage("**Hello** and `~~~mermaid`")
        assertTrue(plain.diagrams.isEmpty())
        assertEquals("Hello", Jsoup.parse(plain.html).select("strong").text())
    }

    @Test fun `Markdown cannot add scripts or request remote images`() {
        val page = markdownPage("""<script>alert(1)</script>

<img src="https://example.com/image.jpg" onerror="alert(1)">

<a href="javascript:alert(1)">link</a>

<figure data-zonks="bogus">text</figure>""")
        val doc = Jsoup.parse(page.html)
        assertTrue(doc.select("script, [onerror], img[src], a[href], [data-zonks]").isEmpty())
    }

    @Test fun `relative image paths stay inside the project including through symlinks`(@TempDir temp: Path) {
        val root = Files.createDirectory(temp.resolve("project"))
        val docs = Files.createDirectory(root.resolve("docs"))
        Files.write(root.resolve("a b.png"), byteArrayOf(1, 2, 3))
        val outside = Files.write(temp.resolve("private.png"), byteArrayOf(4))
        Files.createSymbolicLink(docs.resolve("link.png"), outside)
        val files = MarkdownFiles(docs, root)
        assertEquals("data:image/png;base64,AQID", files.image("../a%20b.png"))
        for (reference in listOf("link.png", "../../private.png", "https://example.com/a.png", "//example.com/a.png")) {
            assertNull(files.image(reference))
        }
    }
}
