package dev.zonks.intellij.markdown

import com.intellij.lang.Language
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import org.jsoup.nodes.Entities
import java.awt.Font

/**
 * Colours fenced code like the editor: the IDE's lexer for the fence language and the editor colour scheme, as inline styles.
 * A lexer from a third-party language plugin that fails leaves its block plain instead of failing the preview.
 */
internal fun highlightFence(language: String, code: String): String? = runCatching {
    val lang = Language.getRegisteredLanguages().firstOrNull { it.id.equals(language, true) || it.displayName.equals(language, true) }
        ?: (FileTypeManager.getInstance().getFileTypeByExtension(language) as? LanguageFileType)?.language
        ?: return null
    val highlighter = SyntaxHighlighterFactory.getSyntaxHighlighter(lang, null, null)
    val scheme = EditorColorsManager.getInstance().globalScheme
    val lexer = highlighter.highlightingLexer
    val html = StringBuilder()
    lexer.start(code)
    while (true) {
        val type = lexer.tokenType ?: break
        val token = Entities.escape(code.substring(lexer.tokenStart, lexer.tokenEnd))
        val attributes = highlighter.getTokenHighlights(type).fold(TextAttributes()) { under, key -> TextAttributes.merge(under, scheme.getAttributes(key)) }
        val style = buildString {
            attributes.foregroundColor?.let { append("color:#%06x;".format(it.rgb and 0xffffff)) }
            if (attributes.fontType and Font.BOLD != 0) append("font-weight:bold;")
            if (attributes.fontType and Font.ITALIC != 0) append("font-style:italic;")
        }
        if (style.isEmpty()) html.append(token) else html.append("<span style=\"").append(style).append("\">").append(token).append("</span>")
        lexer.advance()
    }
    html.toString()
}.getOrNull()
