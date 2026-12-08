package dev.zonks.intellij.markdown

import com.google.gson.Gson
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.components.JBLabel
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import com.intellij.util.Alarm
import dev.zonks.intellij.PreviewColors
import dev.zonks.intellij.PreviewSettingsListener
import dev.zonks.intellij.RENDER_DEBOUNCE_MS
import dev.zonks.intellij.RenderOptions
import dev.zonks.intellij.RenderResult
import dev.zonks.intellij.ZonksRenderer
import dev.zonks.intellij.ZonksSettings
import org.intellij.plugins.markdown.lang.MarkdownFileType
import java.awt.BorderLayout
import java.awt.event.HierarchyEvent
import java.beans.PropertyChangeListener
import java.net.URI
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.CancellationException
import javax.swing.JPanel
import javax.swing.SwingConstants
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter

internal class MarkdownPreview(private val project: Project, private val file: VirtualFile, private val editor: Editor) :
    UserDataHolderBase(), FileEditor {
    private val document = editor.document
    private val panel = JPanel(BorderLayout())
    private var browser: JBCefBrowser? = null
    private val queue = Alarm(Alarm.ThreadToUse.POOLED_THREAD, this)
    private val app = ApplicationManager.getApplication()
    private val files = if (file.isInLocalFileSystem) file.parent?.let {
        MarkdownFiles(Path.of(it.path), project.basePath?.let(Path::of))
    } else null
    private val rendered = mutableSetOf<String>()
    private var options: RenderOptions? = null
    @Volatile private var disposed = false
    private var ready = false
    @Volatile private var revision = 0L

    init {
        // The IDE creates alternate editors even for files opened in the ordinary Markdown tab.
        panel.addHierarchyListener {
            if (it.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) {
                // Added inside the panel's addNotify, the browser component would get a second addNotify and leak its first timer.
                if (panel.isShowing && browser == null) app.invokeLater({ if (browser == null && panel.isShowing) openBrowser() }, { disposed })
                schedule(0)
            }
        }
        document.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) = schedule(RENDER_DEBOUNCE_MS)
        }, this)
        editor.scrollingModel.addVisibleAreaListener({ followEditor() }, this)
        app.messageBus.connect(this).subscribe(PreviewSettingsListener.TOPIC, PreviewSettingsListener { schedule(0) })
    }

    private fun openBrowser() {
        if (!JBCefApp.isSupported()) {
            if (panel.componentCount == 0) panel.add(JBLabel("The embedded browser (JCEF) is unavailable.", SwingConstants.CENTER))
            return
        }
        val host = JBCefBrowser.createBuilder().build()
        browser = host
        Disposer.register(this, host)
        val links = JBCefJSQuery.create(host as JBCefBrowserBase)
        Disposer.register(host, links)
        links.addHandler { reference ->
            openLink(reference)
            null
        }
        host.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadEnd(cefBrowser: CefBrowser, frame: CefFrame, httpStatusCode: Int) {
                if (frame.isMain && frame.url == PAGE_URL) app.invokeLater({
                    script("window.openMarkdownLink = href => { ${links.inject("href")} }")
                    ready = true
                    rendered.clear()
                    schedule(0)
                }, { disposed })
            }
        }, host.cefBrowser)
        panel.add(host.component, BorderLayout.CENTER)
        panel.revalidate()
        host.loadURL(PAGE_URL)
    }

    private fun openLink(reference: String) {
        val uri = runCatching { URI(reference) }.getOrNull() ?: return
        if (uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrEmpty()) {
            app.invokeLater({ BrowserUtil.browse(uri) }, project.disposed)
        } else {
            val path = files?.resolve(reference) ?: return
            val target = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path) ?: return
            app.invokeLater({
                val text = uri.fragment?.takeIf { target.fileType === MarkdownFileType.INSTANCE }?.let { FileDocumentManager.getInstance().getDocument(target)?.text }
                val offset = text?.let { anchorOffset(it, uri.fragment) }
                (if (offset == null) OpenFileDescriptor(project, target) else OpenFileDescriptor(project, target, offset)).navigate(true)
            }, project.disposed)
        }
    }

    private fun schedule(delay: Int) {
        if (!app.isDispatchThread) {
            app.invokeLater({ schedule(delay) }, { disposed })
            return
        }
        val request = ++revision
        queue.cancelAllRequests()
        if (!ready || !panel.isShowing) return
        val source = document.immutableCharSequence
        val settings = ZonksSettings.getInstance().options()
        val colors = PreviewColors.current()
        val reset = settings != options
        val known = if (reset) emptySet() else rendered.toSet()
        queue.addRequest({
            val page = try {
                markdownPage(source.toString(), { if (request != revision) throw CancellationException() }, ::highlightFence) { files?.image(it) }
            } catch (_: CancellationException) {
                return@addRequest
            }
            later(request) {
                options = settings
                if (reset) rendered.clear()
                rendered.retainAll(page.diagrams.keys)
                script("showDocument(${gson.toJson(page.html)}, ${gson.toJson(colors)}, $reset)")
                if (reset) followEditor()
            }
            for ((key, diagram) in page.diagrams) {
                if (request != revision) break
                if (key in known) continue
                val result = ZonksRenderer.getInstance().render(diagram, settings)
                val display = when (result) {
                    is RenderResult.Svg -> "showDiagram('$key', ${gson.toJson(result.svg)}, null)"
                    is RenderResult.Failure -> "showDiagram('$key', null, ${gson.toJson(result.displayMessage)})"
                }
                later(request) {
                    if (result !is RenderResult.Failure || !result.transient) rendered.add(key)
                    script(display)
                }
            }
        }, delay)
    }

    /** Scrolls the preview to the source at the editor's top visible line. */
    private fun followEditor() {
        if (!ready) return
        script("scrollToSource(${editor.logicalPositionToOffset(editor.xyToLogicalPosition(editor.scrollingModel.visibleArea.location))})")
    }

    private fun later(request: Long, action: () -> Unit) =
        app.invokeLater({ if (request == revision) action() }, { disposed })

    private fun script(code: String) {
        browser?.cefBrowser?.executeJavaScript(code, PAGE_URL, 0)
    }

    override fun getComponent() = panel
    override fun getPreferredFocusedComponent() = panel
    override fun getName() = "Zonks Markdown Preview"
    override fun getFile() = file
    override fun setState(state: FileEditorState) = Unit
    override fun isModified() = false
    override fun isValid() = file.isValid
    override fun addPropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun removePropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun dispose() {
        disposed = true
        revision++
    }

    private companion object {
        val gson = Gson()
        val PAGE_URL = "data:text/html;base64," + Base64.getEncoder().encodeToString(
            MarkdownPreview::class.java.getResource("/markdown.html")!!.readBytes()
        )
    }
}
