package dev.zonks.intellij

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.FileSaverDescriptor
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.progress.util.ProgressIndicatorUtils
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.jcef.JBCefBrowser
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

internal object PngExport {
    private val gson = Gson()
    private val prepareCapture = javaClass.getResource("/capture.js")!!.readText()
    private val page = "data:text/html;base64," + Base64.getEncoder().encodeToString("""
        <!doctype html><meta charset="utf-8">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; font-src data:; img-src data:; base-uri 'none'">
        <title>PNG export</title>
    """.trimIndent().toByteArray())

    fun save(project: Project, file: VirtualFile, basename: String, source: String) {
        val options = ZonksSettings.getInstance().options()
        val surface = PreviewColors.current().surface
        val dialog = FileChooserFactory.getInstance().createSaveFileDialog(
            FileSaverDescriptor("Export PNG", "Save the complete Mermaid diagram", "png"), project)
        val destination = dialog.save(file.parent, "$basename.png")?.file?.toPath() ?: return
        object : Task.Backgroundable(project, "Exporting Mermaid diagram", true) {
            override fun run(indicator: ProgressIndicator) {
                val result = ZonksRenderer.getInstance().render(source, options)
                indicator.checkCanceled()
                when (result) {
                    is RenderResult.Failure -> error(result.displayMessage)
                    is RenderResult.Svg -> {
                        val png = capture(result.svg, surface, indicator)
                        writePng(destination, png, indicator::checkCanceled)
                    }
                }
                LocalFileSystem.getInstance().refreshNioFiles(listOf(destination), true, false, null)
            }

            override fun onThrowable(error: Throwable) {
                Messages.showErrorDialog(project, error.message ?: "PNG export failed", "Export PNG")
            }
        }.queue()
    }

    internal fun writePng(destination: Path, png: ByteArray, checkCanceled: () -> Unit) {
        val partial = Files.createTempFile(destination.parent, ".zonks-", ".png")
        try {
            Files.write(partial, png)
            checkCanceled()
            Files.move(partial, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    internal fun capture(svg: String, surface: String, indicator: ProgressIndicator): ByteArray {
        val loaded = CompletableFuture<Unit>()
        lateinit var view: JBCefBrowser
        ApplicationManager.getApplication().invokeAndWait {
            view = JBCefBrowser.createBuilder().setOffScreenRendering(true).build()
        }
        try {
            ApplicationManager.getApplication().invokeAndWait {
                view.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
                    override fun onLoadEnd(browser: CefBrowser, frame: CefFrame, status: Int) {
                        if (frame.isMain && frame.url == page) loaded.complete(Unit)
                    }
                }, view.cefBrowser)
                view.loadURL(page)
                view.createImmediately()
            }
            await(loaded, indicator)
            view.cefBrowser.devToolsClient.use { client ->
                val expression = "($prepareCapture)(${gson.toJson(svg)},${gson.toJson(surface)})"
                val params = gson.toJson(mapOf("expression" to expression, "awaitPromise" to true, "returnByValue" to true))
                val result = await(client.executeDevToolsMethod("Runtime.evaluate", params), indicator)
                val reply = JsonParser.parseString(result).asJsonObject
                check(!reply.has("exceptionDetails")) {
                    reply["result"].asJsonObject["description"]?.asString ?: "Could not lay out the diagram"
                }
                val png = reply["result"].asJsonObject["value"].asString
                check(png.isNotEmpty()) { "PNG encoding failed" }
                return Base64.getDecoder().decode(png)
            }
        } finally {
            SwingUtilities.invokeLater { Disposer.dispose(view) }
        }
    }

    private fun <T> await(future: CompletableFuture<T>, indicator: ProgressIndicator): T =
        ProgressIndicatorUtils.awaitWithCheckCanceled(future.orTimeout(30, TimeUnit.SECONDS), indicator)
}
