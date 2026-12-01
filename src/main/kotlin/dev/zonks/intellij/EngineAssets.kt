package dev.zonks.intellij

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID

/** A private loopback origin lets Chromium resolve module workers and WASM from the plugin JAR. */
internal class EngineAssets : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val prefix = "/${UUID.randomUUID()}/"
    val page = "http://127.0.0.1:${server.address.port}${prefix}index.html"

    init {
        server.createContext(prefix) { exchange -> exchange.use(::serve) }
        server.start()
    }

    private fun serve(exchange: HttpExchange) {
        val path = exchange.requestURI.rawPath.removePrefix(prefix)
        if (exchange.requestMethod != "GET" || !asset.matches(path)) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val input = javaClass.getResourceAsStream("/engine/$path")
        if (input == null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        input.use {
            val headers = exchange.responseHeaders
            headers.set("Content-Type", when (path.substringAfterLast('.')) {
                "html" -> "text/html"
                "js" -> "text/javascript"
                "wasm" -> "application/wasm"
                "json" -> "application/json"
                else -> "application/octet-stream"
            })
            headers.set("Content-Security-Policy", "default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; worker-src 'self'; connect-src 'self'; frame-ancestors 'none'")
            exchange.sendResponseHeaders(200, 0)
            it.copyTo(exchange.responseBody)
        }
    }

    override fun close() = server.stop(0)

    private companion object {
        val asset = Regex("""index\.html|host\.js|worker\.js|zonks_wasm\.js|zonks_wasm_bg\.wasm|fonts/(?:fonts\.json|[\w-]+\.(?:ttf|otf))""")
    }
}
