package dev.zonks.intellij.markdown

import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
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
    localImage: (String) -> String? = { null },
): MarkdownPage {
    val flavour = GFMFlavourDescriptor()
    val tree = MarkdownParser(flavour, assertionsEnabled = false, cancellationToken = cancellation).buildMarkdownTreeFromString(source as CharSequence)
    val markup = HtmlGenerator(source, tree, flavour).generateHtml()
    val doc = Cleaner(markdownTags).clean(Jsoup.parseBodyFragment(markup, "https://preview.invalid/"))
    doc.outputSettings().prettyPrint(false)

    val diagrams = mutableMapOf<String, String>()
    val digest = MessageDigest.getInstance("SHA-256")
    for (code in doc.select("pre > code")) {
        val language = code.classNames().firstOrNull { it.startsWith("language-") }?.removePrefix("language-")
        if (!isDiagramLanguage(language)) continue
        val diagram = code.wholeText().removeSuffix("\n")
        val key = HexFormat.of().formatHex(digest.digest(diagram.toByteArray()))
        diagrams[key] = diagram
        code.parent()!!.replaceWith(Element("figure").attr("data-zonks", key).text("Rendering diagram…"))
    }
    for (img in doc.select("img")) {
        cancellation.checkCancelled()
        val data = localImage(img.attr("src"))
        if (data == null) img.removeAttr("src") else img.attr("src", data)
    }
    for (input in doc.select("input")) {
        if (input.attr("type") == "checkbox") input.attr("disabled", "") else input.remove()
    }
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

private val headingPunctuation = Regex("[^\\p{L}\\p{M}\\p{N} _-]")
private val markdownTags = Safelist.relaxed().preserveRelativeLinks(true)
    .addTags("del", "s", "input", "details", "summary", "kbd")
    .addAttributes("code", "class")
    .addAttributes("input", "type", "checked")
    .addAttributes("ol", "start")
    .addAttributes("th", "align").addAttributes("td", "align")

/** Resolve document-relative references within the project (or the document directory for loose files). */
internal class MarkdownFiles(private val directory: Path, projectRoot: Path?) {
    private val root = if (projectRoot != null && directory.startsWith(projectRoot)) projectRoot else directory

    fun resolve(reference: String): Path? = runCatching {
        val uri = URI(reference)
        if (uri.isAbsolute || uri.rawAuthority != null || uri.path.isNullOrEmpty() || uri.path.startsWith('/')) return null
        directory.resolve(uri.path).toRealPath().takeIf { it.startsWith(root.toRealPath()) && Files.isRegularFile(it) }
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
