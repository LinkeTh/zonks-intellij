package dev.zonks.intellij

import com.google.gson.Gson
import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.components.JBLabel
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.util.Alarm
import java.awt.BorderLayout
import java.beans.PropertyChangeListener
import java.util.Base64
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingConstants
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter

/**
 * The preview half of the Zonks editor: renders the document with Zonks after
 * each pause in typing and shows the SVG in the IDE's embedded browser (JCEF), which
 * draws HTML labels exactly. A failed render keeps the last diagram, shows the error
 * over it and underlines the failing position in the editor.
 */
/** Coalesces the events of one edit (paste, auto-indent, multi-caret); renders are fast, so no longer wait. */
internal const val RENDER_DEBOUNCE_MS = 30

internal class ZonksPreview(
    private val file: VirtualFile,
    private val editor: Editor,
) : UserDataHolderBase(), FileEditor {
    private val browser: JBCefBrowser? = if (JBCefApp.isSupported()) JBCefBrowser.createBuilder().build() else null
    private val component: JComponent = browser?.let {
        val export = object : DumbAwareAction("Export PNG…", "Save the complete diagram as PNG", AllIcons.General.Export) {
            override fun actionPerformed(e: AnActionEvent) {
                val project = editor.project ?: return
                PngExport.save(project, file, file.nameWithoutExtension, editor.document.text)
            }
        }
        val toolbar = ActionManager.getInstance().createActionToolbar("ZonksPreview", DefaultActionGroup(export), true)
        JPanel(BorderLayout()).apply {
            toolbar.targetComponent = this
            add(toolbar.component, BorderLayout.NORTH)
            add(it.component, BorderLayout.CENTER)
        }
    } ?: JBLabel("The embedded browser (JCEF) is not available in this IDE.", SwingConstants.CENTER)
    private val alarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)
    private val renderQueue = Alarm(Alarm.ThreadToUse.POOLED_THREAD, this)
    private val gson = Gson()
    private var pageLoaded = false
    private var pendingScript: String? = null
    private var errorHighlighter: RangeHighlighter? = null
    @Volatile private var revision = 0L
    private var lastRendered: Pair<String, RenderOptions>? = null
    @Volatile
    private var disposed = false

    init {
        browser?.let {
            Disposer.register(this, it)
            it.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(cefBrowser: CefBrowser?, frame: CefFrame?, httpStatusCode: Int) {
                    if (frame?.isMain != true) return
                    ApplicationManager.getApplication().invokeLater {
                        if (disposed) return@invokeLater
                        pageLoaded = true
                        updateColors()
                        pendingScript?.let(::runScript)
                        pendingScript = null
                    }
                }
            }, it.cefBrowser)
            it.loadURL(PAGE_URL)
        }
        ApplicationManager.getApplication().messageBus.connect(this).subscribe(PreviewSettingsListener.TOPIC, PreviewSettingsListener {
            if (pageLoaded) updateColors()
            scheduleRender(0)
        })
        editor.document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) = scheduleRender(RENDER_DEBOUNCE_MS)
        }, this)
        scheduleRender(0)
    }

    private fun scheduleRender(delayMs: Int) {
        if (browser == null) return
        revision++
        alarm.cancelAllRequests()
        renderQueue.cancelAllRequests()
        alarm.addRequest({ render() }, delayMs)
    }

    private fun render() {
        val source = editor.document.text
        val options = ZonksSettings.getInstance().options()
        val key = source to options
        if (lastRendered == key) return
        val request = revision
        val app = ApplicationManager.getApplication()
        renderQueue.addRequest({
            if (disposed || request != revision) return@addRequest
            val result = if (source.isBlank()) null else ZonksRenderer.getInstance().render(source, options)
            app.invokeLater({
                if (request != revision) return@invokeLater
                lastRendered = if (result is RenderResult.Failure && result.transient) null else key
                show(result)
            }, { disposed })
        }, 0)
    }

    private fun show(result: RenderResult?) {
        clearErrorHighlight()
        when (result) {
            null -> runScript("show('', null)")
            is RenderResult.Svg -> runScript("show(${gson.toJson(result.svg)}, null)")
            is RenderResult.Failure -> {
                runScript("show(null, ${gson.toJson(result.displayMessage)})")
                result.location?.let { highlightError(it, result.message) }
            }
        }
    }

    private fun updateColors() = runScript("setColors(${gson.toJson(PreviewColors.current())})")

    private fun runScript(script: String) {
        val browser = browser ?: return
        if (!pageLoaded) {
            // Only the latest state matters until the page has loaded.
            pendingScript = script
            return
        }
        browser.cefBrowser.executeJavaScript(script, browser.cefBrowser.url, 0)
    }

    /** Zonks counts columns in characters; the document in UTF-16 units. */
    private fun highlightError(location: Location, message: String) {
        val document = editor.document
        val line = location.line - 1
        if (line !in 0 until document.lineCount) return
        val start = document.getLineStartOffset(line)
        val end = document.getLineEndOffset(line)
        val text = document.charsSequence.subSequence(start, end).toString()
        val column = runCatching { text.offsetByCodePoints(0, location.column - 1) }.getOrDefault(text.length)
        val pos = (start + column).coerceIn(start, end)
        if (document.textLength == 0) return
        val chars = document.charsSequence
        val from = if (pos == document.textLength) Character.offsetByCodePoints(chars, pos, -1) else pos
        val to = Character.offsetByCodePoints(chars, from, 1)
        errorHighlighter = editor.markupModel.addRangeHighlighter(
            CodeInsightColors.ERRORS_ATTRIBUTES,
            from,
            to,
            HighlighterLayer.ERROR,
            HighlighterTargetArea.EXACT_RANGE,
        ).apply { errorStripeTooltip = message }
    }

    private fun clearErrorHighlight() {
        errorHighlighter?.let { editor.markupModel.removeHighlighter(it) }
        errorHighlighter = null
    }

    override fun getComponent(): JComponent = component
    override fun getPreferredFocusedComponent(): JComponent = component
    override fun getName() = "zonks Mermaid"
    override fun getFile() = file
    override fun setState(state: FileEditorState) = Unit
    override fun isModified() = false
    override fun isValid() = file.isValid
    override fun addPropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun removePropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun dispose() {
        disposed = true
        clearErrorHighlight()
    }

    private companion object {
        /** The preview page: the SVG with wheel zoom, drag to pan, double-click to fit. */
        val PAGE_URL: String = "data:text/html;base64," + Base64.getEncoder().encodeToString(
            ZonksPreview::class.java.getResource("/preview.html")!!.readBytes()
        )
    }
}
