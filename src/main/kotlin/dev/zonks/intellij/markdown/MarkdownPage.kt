package dev.zonks.intellij.markdown

import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.accept
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.html.GeneratingProvider
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.LinkMap
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat

internal data class MarkdownPage(val html: String, val diagrams: Map<String, String>)

internal fun markdownPage(
    source: String,
    cancellation: CancellationToken = CancellationToken {},
    /** Highlighted HTML for a fence's code, given its language; null leaves the code plain. */
    highlight: (String, String) -> String? = { _, _ -> null },
    localImage: (String) -> String? = { null },
): MarkdownPage {
    val header = frontMatterBlock.find(source)
    // Blanked rather than cut, so source offsets stay those of the document.
    val text = if (header == null) source else source.substring(0, header.range.last + 1).replace(notNewline, " ") + source.substring(header.range.last + 1)
    val parser = MarkdownParser(flavour, assertionsEnabled = false, cancellationToken = cancellation)
    val tree = parser.buildMarkdownTreeFromString(text as CharSequence)
    val footnotes = Footnotes(tree, text)
    val markup = html(text, tree, footnotes, sourcePositions = true) +
        footnotes.section { body -> html(body, parser.buildMarkdownTreeFromString(body as CharSequence), null, sourcePositions = false) }
    val doc = Cleaner(markdownTags).clean(Jsoup.parseBodyFragment(markup, "https://preview.invalid/"))
    doc.outputSettings().prettyPrint(false)

    val diagrams = mutableMapOf<String, String>()
    val digest = MessageDigest.getInstance("SHA-256")
    for (code in doc.select("pre > code")) {
        val language = code.classNames().firstOrNull { it.startsWith("language-") }?.removePrefix("language-")
        if (!isDiagramLanguage(language)) {
            cancellation.checkCancelled()
            // Inserted after cleaning: the highlighter escapes the code and adds only its own styled spans.
            if (language != null) highlight(language, code.wholeText())?.let(code::html)
            continue
        }
        val diagram = code.wholeText().removeSuffix("\n")
        val key = HexFormat.of().formatHex(digest.digest(diagram.toByteArray()))
        diagrams[key] = diagram
        code.parent()!!.replaceWith(Element("figure").attr("data-zonks", key).attr("md-src-pos", code.attr("md-src-pos")).text("Rendering diagram…"))
    }
    for (img in doc.select("img")) {
        cancellation.checkCancelled()
        val data = localImage(img.attr("src"))
        // The cleaner already limited absolute sources to http(s); only https leaves the machine.
        if (data != null) img.attr("src", data) else if (!img.attr("src").startsWith("https://")) img.removeAttr("src")
    }
    for (input in doc.select("input")) {
        if (input.attr("type") == "checkbox") input.attr("disabled", "") else input.remove()
    }
    header?.let { frontMatterTable(it.groupValues[1]) }?.let { doc.body().prependChild(it.attr("md-src-pos", "0..${header.range.last + 1}")) }
    val ids = mutableSetOf<String>()
    for (heading in doc.select("h1,h2,h3,h4,h5,h6")) {
        val slug = heading.text().lowercase().replace(headingPunctuation, "").replace(' ', '-')
        var id = slug
        var suffix = 0
        while (!ids.add(id)) id = "$slug-${++suffix}"
        heading.attr("id", id)
    }
    return MarkdownPage(doc.body().html(), diagrams)
}

/** The source offset of the element the preview gives this id, such as a heading's anchor. */
internal fun anchorOffset(source: String, id: String): Int? =
    Jsoup.parse(markdownPage(source).html).getElementById(id)?.attr("md-src-pos")?.substringBefore("..")?.toIntOrNull()

private val flavour = GFMFlavourDescriptor()

/** With [sourcePositions], elements carry `md-src-pos="start..end"`, their source offsets, for scrolling with the editor. */
private fun html(text: String, tree: ASTNode, footnotes: Footnotes?, sourcePositions: Boolean): String {
    val providers = flavour.createHtmlGeneratingProviders(LinkMap.buildLinkMap(tree, text), null).toMutableMap()
    providers += mapOf(GFMElementTypes.INLINE_MATH to SourceAsCode, GFMElementTypes.BLOCK_MATH to SourceAsCode, GFMElementTypes.ALERT to Alert)
    if (footnotes != null) {
        for (type in listOf(MarkdownElementTypes.PARAGRAPH, MarkdownElementTypes.LINK_DEFINITION)) providers[type] = footnotes.hiding(providers.getValue(type))
        providers[MarkdownElementTypes.SHORT_REFERENCE_LINK] = footnotes.referencing(providers.getValue(MarkdownElementTypes.SHORT_REFERENCE_LINK))
    }
    return HtmlGenerator(text, tree, providers, sourcePositions).generateHtml()
}

/**
 * GitHub footnotes: top-level `[^label]: text` definitions leave the flow, `[^label]` references become numbered links,
 * and the referenced notes follow the document in order of first reference.
 */
private class Footnotes(root: ASTNode, private val text: String) {
    private val bodies = mutableMapOf<String, String>()
    private val definitions = mutableSetOf<ASTNode>()
    private val numbers = linkedMapOf<String, Int>()

    init {
        for (node in root.children) {
            val label = when (node.type) {
                MarkdownElementTypes.LINK_DEFINITION -> node.findChildOfType(MarkdownElementTypes.LINK_LABEL)
                // A definition the parser did not take as a link definition: `[^n]: two words`.
                MarkdownElementTypes.PARAGRAPH -> node.children.firstOrNull()
                    ?.takeIf { it.type == MarkdownElementTypes.SHORT_REFERENCE_LINK && node.children.getOrNull(1)?.type == MarkdownTokenTypes.COLON }
                    ?.findChildOfType(MarkdownElementTypes.LINK_LABEL)
                else -> null
            } ?: continue
            val name = name(label) ?: continue
            definitions += node
            bodies.putIfAbsent(name, text.substring(label.endOffset, node.endOffset).replaceFirst(leadingColon, "").trim())
        }
    }

    private fun name(label: ASTNode): String? {
        val raw = label.getTextInNode(text)
        return if (raw.startsWith("[^") && raw.length > 3) raw.substring(2, raw.length - 1).lowercase() else null
    }

    fun hiding(fallback: GeneratingProvider) = object : GeneratingProvider {
        override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
            if (node !in definitions) fallback.processNode(visitor, text, node)
        }
    }

    fun referencing(fallback: GeneratingProvider) = object : GeneratingProvider {
        override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
            val name = node.findChildOfType(MarkdownElementTypes.LINK_LABEL)?.let(::name)?.takeIf { it in bodies }
            if (name == null) return fallback.processNode(visitor, text, node)
            val number = numbers.getOrPut(name) { numbers.size + 1 }
            visitor.consumeHtml("<sup><a href=\"#fn-$number\" id=\"fnref-$number\">$number</a></sup>")
        }
    }

    fun section(render: (String) -> String) = if (numbers.isEmpty()) "" else buildString {
        append("<hr><ol>")
        for ((name, number) in numbers) {
            append("<li id=\"fn-$number\">").append(render(bodies.getValue(name)).removePrefix("<body>").removeSuffix("</body>"))
            append("<a href=\"#fnref-$number\" aria-label=\"Back to reference $number\">↩</a></li>")
        }
        append("</ol>")
    }

    private companion object {
        val leadingColon = Regex("""^\s*:""")
    }
}

private val frontMatterBlock = Regex("""\A---\r?\n(.*?)\r?\n(?:---|\.\.\.)[ \t]*(?:\r?\n|\z)""", RegexOption.DOT_MATCHES_ALL)
private val notNewline = Regex("[^\n]")
private val frontMatterKey = Regex("""^([^\s#-][^:]*):[ \t]*(.*)$""")

/** Front matter as one row of keys over one row of values, like GitHub; a value's indented lines stay its text. */
private fun frontMatterTable(yaml: String): Element? {
    // shortcut: top-level keys only, nested YAML stays raw text; use a YAML parser if documents need more.
    val entries = mutableListOf<Pair<String, StringBuilder>>()
    for (line in yaml.lines()) {
        val key = frontMatterKey.find(line)
        when {
            key != null -> entries += key.groupValues[1].trim() to StringBuilder(key.groupValues[2])
            line.isBlank() || line.trimStart().startsWith('#') -> Unit
            else -> entries.lastOrNull()?.second?.let { if (it.isEmpty()) it.append(line.trim()) else it.append('\n').append(line.trim()) }
        }
    }
    if (entries.isEmpty()) return null
    val table = Element("table").addClass("front-matter")
    val keys = table.appendElement("thead").appendElement("tr")
    val values = table.appendElement("tbody").appendElement("tr")
    for ((key, value) in entries) {
        keys.appendElement("th").text(key)
        values.appendElement("td").text(value.toString())
    }
    return table
}

/** GitHub's `> [!NOTE]` callouts: a blockquote with the kind as its class and title. */
private object Alert : GeneratingProvider {
    private val kinds = setOf("note", "tip", "important", "warning", "caution")

    override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
        val title = node.findChildOfType(GFMTokenTypes.ALERT_TITLE)
        val kind = title?.getTextInNode(text)?.removePrefix("[!")?.removeSuffix("]")?.toString()?.lowercase()?.takeIf { it in kinds } ?: "note"
        visitor.consumeTagOpen(node, "blockquote", "class=\"alert alert-$kind\"")
        visitor.consumeHtml("<p>${kind.replaceFirstChar(Char::uppercase)}</p>")
        for (child in node.children) if (child !== title) child.accept(visitor)
        visitor.consumeTagClose("blockquote")
    }
}

/** Math stays its source text with the dollar signs, as code: the preview does not typeset it. */
private object SourceAsCode : GeneratingProvider {
    override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
        visitor.consumeTagOpen(node, "code")
        visitor.consumeHtml(Entities.escape(node.getTextInNode(text).toString()))
        visitor.consumeTagClose("code")
    }
}

private val headingPunctuation = Regex("[^\\p{L}\\p{M}\\p{N} _-]")
private val markdownTags = Safelist.relaxed().preserveRelativeLinks(true)
    .addTags("del", "s", "input", "details", "summary", "kbd", "mark")
    .addAttributes(":all", "id", "md-src-pos")
    .addAttributes("blockquote", "class")
    .addAttributes("a", "name")
    .addAttributes("p", "align").addAttributes("div", "align").addAttributes("img", "align")
    .addAttributes("h1", "align").addAttributes("h2", "align").addAttributes("h3", "align")
    .addAttributes("h4", "align").addAttributes("h5", "align").addAttributes("h6", "align")
    .addAttributes("code", "class")
    .addAttributes("input", "type", "checked")
    .addAttributes("ol", "start")
    .addAttributes("th", "align").addAttributes("td", "align")

/** Resolve document-relative and root-relative ("/docs/a.png") references within the project (or the document directory for loose files). */
internal class MarkdownFiles(private val directory: Path, projectRoot: Path?) {
    private val root = if (projectRoot != null && directory.startsWith(projectRoot)) projectRoot else directory

    fun resolve(reference: String): Path? = runCatching {
        val uri = URI(reference)
        if (uri.isAbsolute || uri.rawAuthority != null || uri.path.isNullOrEmpty()) return null
        val base = if (uri.path.startsWith('/')) root else directory
        base.resolve(uri.path.trimStart('/')).toRealPath().takeIf { it.startsWith(root.toRealPath()) && Files.isRegularFile(it) }
    }.getOrNull()

    fun image(reference: String): String? {
        val path = resolve(reference) ?: return null
        val mime = when (path.fileName.toString().substringAfterLast('.').lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            else -> return null
        }
        return runCatching {
            if (Files.size(path) > 8 * 1024 * 1024) return null
            "data:$mime;base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(path))
        }.getOrNull()
    }
}
