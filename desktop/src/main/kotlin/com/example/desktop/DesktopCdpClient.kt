package com.example.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JDK 21 Chromium DevTools Protocol (CDP) client for live Electron, Chromium,
 * and WebView2 inspection via `--remote-debugging-port`.
 *
 * Requires zero extra dependencies. Falls back honestly with clear error messages
 * when no CDP endpoint is reachable.
 */
class DesktopCdpClient {

    @Serializable
    data class CdpTarget(
        val id: String = "",
        val title: String = "",
        val url: String = "",
        val type: String = "",
        val webSocketDebuggerUrl: String = ""
    )

    data class CdpEvent(
        val method: String,
        val summary: String,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<String>>()
    private var webSocket: WebSocket? = null

    val isConnected: Boolean
        get() = webSocket != null

    /**
     * Queries `http://<host>:<port>/json/list` to discover attachable DevTools targets.
     */
    fun listTargets(host: String = "127.0.0.1", port: Int = 9222): Result<List<CdpTarget>> {
        return runCatching {
            val uri = URI.create("http://$host:$port/json/list")
            val req = java.net.http.HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(4))
                .GET()
                .build()
            val resp = httpClient.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
            if (resp.statusCode() !in 200..299) {
                error("CDP endpoint returned HTTP ${resp.statusCode()} at $uri")
            }
            val arr = json.parseToJsonElement(resp.body()).jsonArray
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val ws = obj["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (ws.isBlank()) return@mapNotNull null
                CdpTarget(
                    id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "(untitled target)" },
                    url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    type = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    webSocketDebuggerUrl = ws
                )
            }
        }
    }

    /**
     * Opens a live WebSocket CDP session and enables Runtime, DOM, Network, and Page domains.
     */
    fun connect(
        wsUrl: String,
        onEvent: (CdpEvent) -> Unit,
        onClosed: (String) -> Unit
    ): Result<Unit> {
        disconnect()
        return runCatching {
            val messageBuffer = StringBuilder()
            val ws = httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .buildAsync(URI.create(wsUrl), object : WebSocket.Listener {
                    override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                        messageBuffer.append(data)
                        if (last) {
                            val full = messageBuffer.toString()
                            messageBuffer.setLength(0)
                            handleIncoming(full, onEvent)
                        }
                        webSocket.request(1)
                        return null
                    }

                    override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
                        this@DesktopCdpClient.webSocket = null
                        onClosed("CDP closed ($statusCode): ${reason.ifBlank { "disconnected" }}")
                        return null
                    }

                    override fun onError(webSocket: WebSocket, error: Throwable) {
                        this@DesktopCdpClient.webSocket = null
                        onClosed("CDP error: ${error.message ?: error::class.simpleName}")
                    }
                })
                .get(5, TimeUnit.SECONDS)

            webSocket = ws
            sendCommand("Runtime.enable")
            sendCommand("Page.enable")
            sendCommand("DOM.enable")
            sendCommand("Network.enable")
        }
    }

    fun evaluateExpression(expression: String): Result<String> {
        val params = buildJsonObject {
            put("expression", expression)
            put("returnByValue", true)
            put("awaitPromise", true)
        }
        return sendCommand("Runtime.evaluate", params).map { raw ->
            runCatching {
                val root = json.parseToJsonElement(raw).jsonObject
                val res = root["result"]?.jsonObject?.get("result")?.jsonObject
                val exc = root["result"]?.jsonObject?.get("exceptionDetails")?.jsonObject
                if (exc != null) {
                    val text = exc["text"]?.jsonPrimitive?.contentOrNull ?: "Evaluation error"
                    return@runCatching "ERROR: $text"
                }
                res?.get("value")?.toString()
                    ?: res?.get("description")?.jsonPrimitive?.contentOrNull
                    ?: res?.get("type")?.jsonPrimitive?.contentOrNull
                    ?: raw
            }.getOrDefault(raw)
        }
    }

    fun fetchDomOutline(depth: Int = 5): Result<String> {
        val params = buildJsonObject { put("depth", depth) }
        return sendCommand("DOM.getDocument", params)
    }

    fun sendCommand(method: String, params: JsonObject? = null): Result<String> {
        val ws = webSocket ?: return Result.failure(IllegalStateException("Not connected to a CDP target."))
        val id = nextId.getAndIncrement()
        val payload = buildJsonObject {
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }.toString()
        val fut = CompletableFuture<String>()
        pending[id] = fut
        return runCatching {
            ws.sendText(payload, true).get(5, TimeUnit.SECONDS)
            fut.get(8, TimeUnit.SECONDS)
        }.also {
            pending.remove(id)
        }
    }

    fun disconnect() {
        val ws = webSocket
        webSocket = null
        pending.values.forEach { it.cancel(true) }
        pending.clear()
        runCatching { ws?.sendClose(WebSocket.NORMAL_CLOSURE, "disconnect") }
    }

    private fun handleIncoming(raw: String, onEvent: (CdpEvent) -> Unit) {
        runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            val id = obj["id"]?.jsonPrimitive?.intOrNull
            if (id != null) {
                pending.remove(id)?.complete(raw)
                return
            }
            val method = obj["method"]?.jsonPrimitive?.contentOrNull ?: return
            val params = obj["params"] as? JsonObject
            val summary = when (method) {
                "Runtime.consoleAPICalled" -> {
                    val type = params?.get("type")?.jsonPrimitive?.contentOrNull ?: "log"
                    val args = (params?.get("args") as? JsonArray)?.joinToString(" ") { arg ->
                        val a = arg as? JsonObject
                        a?.get("value")?.jsonPrimitive?.contentOrNull
                            ?: a?.get("description")?.jsonPrimitive?.contentOrNull
                            ?: a?.get("type")?.jsonPrimitive?.contentOrNull
                            ?: ""
                    }.orEmpty()
                    "[$type] $args"
                }
                "Network.requestWillBeSent" -> {
                    val req = params?.get("request") as? JsonObject
                    val verb = req?.get("method")?.jsonPrimitive?.contentOrNull ?: "GET"
                    val url = req?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
                    "REQ $verb $url"
                }
                "Network.responseReceived" -> {
                    val resp = params?.get("response") as? JsonObject
                    val status = resp?.get("status")?.jsonPrimitive?.intOrNull ?: 0
                    val url = resp?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
                    "RES $status $url"
                }
                "Page.frameNavigated" -> {
                    val frame = params?.get("frame") as? JsonObject
                    "NAV ${frame?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()}"
                }
                else -> method
            }
            onEvent(CdpEvent(method = method, summary = summary))
        }
    }
}
