package dev.zonks.intellij

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Disposer
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLoadHandlerAdapter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.swing.SwingUtilities

/** One-based source position. Zonks counts Unicode code points. */
data class Location(val line: Int, val column: Int)

sealed interface RenderResult {
    data class Svg(val svg: String) : RenderResult
    data class Failure(val message: String, val location: Location? = null, val transient: Boolean = false) : RenderResult {
        val displayMessage: String
            get() {
                val where = location?.let { "line ${it.line}, column ${it.column}" } ?: return message
                return if (message.contains(where)) message else "$message ($where)"
            }
    }
}

/** The names `config.theme` and `config.look` accept, as the engine reports them. */
internal data class Catalog(val themes: List<String>, val looks: List<String>)

/** Serializes background editor and Markdown requests on one WASM instance. */
@Service(Service.Level.APP)
class ZonksRenderer : Disposable {
    private var session: EngineSession? = null
    private var nextId = 0L
    private var disposed = false
    private val renderLock = Any()

    internal fun render(source: String, options: RenderOptions): RenderResult {
        if (!options.accepts(source)) return RenderResult.Failure("Diagram input exceeds the ${options.sourceLimit}-byte limit")
        if (SwingUtilities.isEventDispatchThread()) {
            return RenderResult.Failure("A diagram render requires a background thread", transient = true)
        }
        synchronized(renderLock) {
            val engine = engine() ?: return RenderResult.Failure("Renderer closed", transient = true)
            return try {
                engine.render(++nextId, source, options)
            } catch (e: Exception) {
                engine.close()
                synchronized(this) { session = null }
                if (e is InterruptedException) Thread.currentThread().interrupt()
                val cause = if (e is ExecutionException) e.cause ?: e else e
                RenderResult.Failure(cause.message ?: cause.javaClass.simpleName, transient = true)
            }
        }
    }

    /** Blocks until the engine is up; null when it cannot start. Call off the EDT. */
    internal fun catalog(): Catalog? = try {
        engine()?.catalog()
    } catch (_: Exception) {
        null
    }

    private fun engine() = synchronized(this) { if (disposed) null else session ?: EngineSession().also { session = it } }

    override fun dispose() {
        synchronized(this) {
            disposed = true
            session?.close()
            session = null
        }
    }

    companion object {
        fun getInstance(): ZonksRenderer = service()
    }
}

private class EngineSession {
    private val ready = CompletableFuture<JBCefBrowser>()
    private val gson = Gson()
    private var browser: JBCefBrowser? = null
    private var assets: EngineAssets? = null
    @Volatile private var closed = false
    @Volatile private var pending: Request? = null
    @Volatile private var fault: String? = null
    @Volatile private var catalog: Catalog? = null

    private data class Request(val id: Long, val reply: CompletableFuture<RenderResult>)

    init {
        SwingUtilities.invokeLater {
            if (closed) return@invokeLater
            try {
                check(JBCefApp.isSupported()) { "The embedded browser (JCEF) is unavailable" }
                val origin = EngineAssets().also { assets = it }
                val host = JBCefBrowser.createBuilder().setOffScreenRendering(true).build().also { browser = it }
                val bridge = JBCefJSQuery.create(host as JBCefBrowserBase)
                Disposer.register(host, bridge)
                bridge.addHandler { json ->
                    try {
                        receive(json, host)
                    } catch (e: Exception) {
                        fail("Invalid renderer reply: ${e.message}")
                    }
                    null
                }
                host.jbCefClient.addLoadHandler(object : CefLoadHandlerAdapter() {
                    override fun onLoadEnd(browser: CefBrowser, frame: CefFrame, status: Int) {
                        if (frame.isMain && frame.url == origin.page) {
                            val script = "startRenderer(message => { ${bridge.inject("message")} })"
                            browser.executeJavaScript(script, origin.page, 0)
                        }
                    }
                }, host.cefBrowser)
                host.loadURL(origin.page)
                host.createImmediately()
            } catch (e: Exception) {
                ready.completeExceptionally(e)
            }
        }
    }

    private fun host() = try {
        ready.get(30, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
        error("Zonks renderer initialization timed out")
    }

    fun catalog(): Catalog = host().let { catalog!! }

    fun render(id: Long, source: String, options: RenderOptions): RenderResult {
        val host = host()
        val request = Request(id, CompletableFuture())
        pending = request
        try {
            fault?.let { error(it) }
            host.cefBrowser.executeJavaScript("renderDiagram($id,${gson.toJson(source)},${gson.toJson(options)})", host.cefBrowser.url, 0)
            return try {
                request.reply.get(options.timeoutSeconds.toLong(), TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                error("Render deadline exceeded (${options.timeoutSeconds} s)")
            }
        } finally {
            pending = null
        }
    }

    private fun receive(json: String, host: JBCefBrowser) {
        val data = JsonParser.parseString(json).asJsonObject
        when (data["type"].asString) {
            "ready" -> {
                fun names(key: String) = data[key].asJsonArray.map { it.asString }
                catalog = Catalog(names("themes"), names("looks"))
                ready.complete(host)
            }
            "crash" -> fail(data["message"].asString)
            "failed", "svg" -> {
                val request = pending ?: return
                if (request.id != data["id"].asLong) return
                val result = if (data.has("svg")) RenderResult.Svg(data["svg"].asString) else {
                    val location = data["location"]?.takeIf { it.isJsonObject }?.asJsonObject?.let {
                        Location(it["line"].asInt, it["column"].asInt)
                    }
                    RenderResult.Failure(data["message"].asString, location)
                }
                request.reply.complete(result)
            }
            else -> fail("Unknown renderer reply")
        }
    }

    private fun fail(message: String) {
        fault = message
        val error = IllegalStateException(message)
        ready.completeExceptionally(error)
        pending?.reply?.completeExceptionally(error)
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        fail("Renderer closed")
        SwingUtilities.invokeLater {
            browser?.let { Disposer.dispose(it) }
            assets?.close()
        }
    }
}
