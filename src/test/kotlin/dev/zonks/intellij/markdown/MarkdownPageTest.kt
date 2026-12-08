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

    @Test fun `Markdown cannot add scripts and loads remote images only over https`() {
        val page = markdownPage("""<script>alert(1)</script>

<img src="https://example.com/image.jpg" onerror="alert(1)">

<img src="http://example.com/plain.jpg">

![png](https://example.com/b.png 'title')

<a href="javascript:alert(1)">link</a>

<figure data-zonks="bogus">text</figure>""")
        val doc = Jsoup.parse(page.html)
        assertTrue(doc.select("script, [onerror], a[href], [data-zonks]").isEmpty())
        assertEquals(listOf("https://example.com/image.jpg", "https://example.com/b.png"), doc.select("img[src]").eachAttr("src"))
    }

    @Test fun `README HTML keeps anchors, alignment and highlights`() {
        val doc = Jsoup.parse(markdownPage("""<p align="center"><a name="top"></a><span id="x">x</span> <mark>m</mark></p>

<h1 align="center" onclick="alert(1)">T</h1>""").html)
        assertEquals("center", doc.select("p").attr("align"))
        assertEquals("top", doc.select("a").attr("name"))
        assertEquals("x", doc.select("span").attr("id"))
        assertEquals("m", doc.select("mark").text())
        assertEquals("center", doc.select("h1").attr("align"))
        assertTrue(doc.select("[onclick]").isEmpty())
    }

    @Test fun `front matter becomes a table and keeps source offsets`() {
        val page = markdownPage("---\ntitle: <b>x</b>\ntags:\n  - a\n  - b\n# note\n---\n# H\n\n~~~mermaid\nflowchart\n~~~")
        val doc = Jsoup.parse(page.html)
        assertEquals(listOf("title", "tags"), doc.select("table.front-matter th").eachText())
        assertEquals(listOf("<b>x</b>", "- a\n- b"), doc.select("table.front-matter td").map { it.wholeText() })
        assertEquals("H", doc.select("h1").text())
        assertEquals(listOf("flowchart"), page.diagrams.values.toList())
        assertTrue(Jsoup.parse(markdownPage("---\nno closing\n").html).select("table").isEmpty())
    }

    @Test fun `GitHub alerts keep their quote, kind and title`() {
        val doc = Jsoup.parse(markdownPage("> [!WARNING]\n> careful\n> **now**\n\nafter").html)
        val alert = doc.selectFirst("blockquote.alert.alert-warning")!!
        assertEquals(listOf("Warning", "careful now"), alert.select("p").eachText())
        assertEquals("now", alert.select("strong").text())
        assertEquals("after", doc.select("body > p").text())
    }

    @Test fun `footnotes become numbered links to notes after the document`() {
        val doc = Jsoup.parse(markdownPage("a[^b] c[^one] d[^b] e[^missing]\n\n[^one]: note\n[^b]: two *words*\n\n`[^b]`").html)
        assertEquals(listOf("#fn-1", "#fn-2", "#fn-1"), doc.select("sup a").eachAttr("href"))
        assertEquals("[^missing]", Regex("""\[\^missing]""").find(doc.text())?.value)
        assertEquals(listOf("fn-1", "fn-2"), doc.select("ol li").eachAttr("id"))
        assertEquals("words", doc.select("#fn-1 em").text())
        assertEquals("note", doc.select("#fn-2 p").text())
        assertEquals("#fnref-2", doc.select("#fn-2 a").attr("href"))
        assertEquals("[^b]", doc.select("code").text())
        assertTrue(doc.select("a[href=note]").isEmpty())
    }

    @Test fun `blocks carry their source offsets for scrolling with the editor`() {
        val source = "---\na: b\n---\n# Head\n\n~~~mermaid\nflowchart\n~~~\n\ntext[^1]\n\n[^1]: note"
        val doc = Jsoup.parse(markdownPage(source).html)
        fun at(css: String) = doc.selectFirst(css)!!.attr("md-src-pos").split("..").map(String::toInt).let { (from, to) -> source.substring(from, to) }
        assertEquals("---\na: b\n---\n", at("table"))
        assertEquals("# Head", at("h1"))
        assertEquals("~~~mermaid\nflowchart\n~~~", at("figure"))
        assertEquals("text[^1]", at("p"))
        assertTrue(doc.select("ol [md-src-pos]").isEmpty())
    }

    @Test fun `anchors resolve to the offset of their heading`() {
        val source = "# A\n\n## Foo Bar\n\n## Foo Bar"
        assertEquals(5, anchorOffset(source, "foo-bar"))
        assertEquals(17, anchorOffset(source, "foo-bar-1"))
        assertNull(anchorOffset(source, "missing"))
    }

    @Test fun `fenced code takes the highlighter's markup but diagrams stay diagrams`() {
        val seen = mutableListOf<Pair<String, String>>()
        val page = markdownPage("~~~kotlin\nval x = 1\n~~~\n\n~~~\nplain\n~~~\n\n~~~mermaid\nflowchart\n~~~", highlight = { language, code ->
            seen += language to code
            "<span style=\"color:#ff0000\">${code.trim()}</span>"
        })
        assertEquals(listOf("kotlin" to "val x = 1\n"), seen)
        val doc = Jsoup.parse(page.html)
        assertEquals("color:#ff0000", doc.select("code.language-kotlin span").attr("style"))
        assertEquals(1, page.diagrams.size)
    }

    @Test fun `math keeps its source as code`() {
        val doc = Jsoup.parse(markdownPage("a \$x^2 < y\$ b\n\n\$\$\nz\n\$\$").html)
        assertEquals(listOf("\$x^2 < y\$", "\$\$\nz\n\$\$"), doc.select("code").map { it.wholeText() })
    }

    @Test fun `relative image paths stay inside the project including through symlinks`(@TempDir temp: Path) {
        val root = Files.createDirectory(temp.resolve("project"))
        val docs = Files.createDirectory(root.resolve("docs"))
        Files.write(root.resolve("a b.png"), byteArrayOf(1, 2, 3))
        val outside = Files.write(temp.resolve("private.png"), byteArrayOf(4))
        Files.createSymbolicLink(docs.resolve("link.png"), outside)
        val files = MarkdownFiles(docs, root)
        assertEquals("data:image/png;base64,AQID", files.image("../a%20b.png"))
        assertEquals("data:image/png;base64,AQID", files.image("/a%20b.png"))
        assertNull(MarkdownFiles(docs, null).image("/a%20b.png"))
        for (reference in listOf("link.png", "../../private.png", "/../private.png", "https://example.com/a.png", "//example.com/a.png")) {
            assertNull(files.image(reference))
        }
    }
}
