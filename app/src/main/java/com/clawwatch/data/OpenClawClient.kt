package com.clawwatch.data

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.*
import okhttp3.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.min

private const val TAG = "OpenClawClient"

enum class ConnectionState { DISCONNECTED, CONNECTING, HANDSHAKING, CONNECTED }

class OpenClawClient {

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val client = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _chatResponse = MutableSharedFlow<ChatResponseEvent>(extraBufferCapacity = 64)
    val chatResponse: SharedFlow<ChatResponseEvent> = _chatResponse

    private var webSocket: WebSocket? = null
    private val pendingRpc = mutableMapOf<String, CompletableDeferred<InboundFrame>>()

    private var gatewayUrl: String = ""
    private var authToken: String = ""
    private var activeRunId: String? = null

    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null
    private var shouldReconnect = false

    fun connect(url: String, token: String) {
        Log.d(TAG, "connect() called")
        disconnect()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        gatewayUrl = url.trimEnd('/')
        authToken = token
        shouldReconnect = true
        reconnectAttempt = 0
        doConnect()
    }

    fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "Client disconnect")
        webSocket = null
        scope.cancel()
        _connectionState.value = ConnectionState.DISCONNECTED
        pendingRpc.values.forEach { it.cancel() }
        pendingRpc.clear()
    }

    /**
     * Send a chat message. Returns the runId on success.
     * The actual response text arrives via [chatResponse] as streaming events.
     */
    suspend fun sendChat(message: String): Result<String> = runCatching {
        val id = UUID.randomUUID().toString()
        val params = json.encodeToJsonElement(
            ChatSendParams.serializer(),
            ChatSendParams(
                sessionKey = "agent:main:main",
                message = message,
                idempotencyKey = UUID.randomUUID().toString(),
            )
        ).jsonObject

        activeRunId = null
        val response = sendRpc(id, Methods.CHAT_SEND, params)
        if (response.ok == true) {
            val runId = response.payload?.jsonObject?.get("runId")?.jsonPrimitive?.content ?: ""
            activeRunId = runId
            runId
        } else {
            throw Exception(response.error?.message ?: "Unknown RPC error")
        }
    }

    private fun doConnect() {
        _connectionState.value = ConnectionState.CONNECTING

        val normalized = gatewayUrl.trim()
        val wsUrl = when {
            normalized.startsWith("ws://", ignoreCase = true) -> "ws://" + normalized.substring(5)
            normalized.startsWith("wss://", ignoreCase = true) -> "wss://" + normalized.substring(6)
            normalized.startsWith("http://", ignoreCase = true) -> "ws://" + normalized.substring(7)
            normalized.startsWith("https://", ignoreCase = true) -> "wss://" + normalized.substring(8)
            else -> "ws://$normalized"
        }

        val request = Request.Builder()
            .url(wsUrl)
            .build()

        Log.d(TAG, "doConnect() opening WebSocket")

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "onOpen() WebSocket connected")
                _connectionState.value = ConnectionState.HANDSHAKING
                reconnectAttempt = 0
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                Log.d(TAG, "onMessage() received ${text.length} chars")
                handleMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "onClosing() code=$code reason=$reason")
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "onClosed() code=$code reason=$reason")
                handleDisconnect()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "onFailure() ${t.message}", t)
                handleDisconnect()
            }
        })
    }

    private fun handleMessage(text: String) {
        val frame = try {
            json.decodeFromString<InboundFrame>(text)
        } catch (_: Exception) {
            return
        }

        when (frame.type) {
            "event" -> handleEvent(frame)
            "res" -> handleResponse(frame)
        }
    }

    private fun handleEvent(frame: InboundFrame) {
        when (frame.event) {
            Events.CONNECT_CHALLENGE -> handleChallenge()
            Events.CHAT -> handleChatEvent(frame)
        }
    }

    private fun handleChallenge() {
        Log.d(TAG, "handleChallenge() sending connect request")
        val connectId = UUID.randomUUID().toString()
        val connectParams = json.encodeToJsonElement(
            ConnectParams.serializer(),
            ConnectParams(
                client = ClientInfo(),
                auth = if (authToken.isNotBlank()) AuthInfo(token = authToken) else null,
            )
        ).jsonObject

        val request = RequestFrame(id = connectId, method = Methods.CONNECT, params = connectParams)
        val requestJson = json.encodeToString(RequestFrame.serializer(), request)

        // Track the connect request to handle the hello-ok response
        val deferred = CompletableDeferred<InboundFrame>()
        pendingRpc[connectId] = deferred
        webSocket?.send(requestJson)

        scope.launch {
            try {
                val response = withTimeout(15_000) { deferred.await() }
                if (response.ok == true) {
                    Log.d(TAG, "handleChallenge() hello-ok received, CONNECTED")
                    _connectionState.value = ConnectionState.CONNECTED
                } else {
                    Log.e(TAG, "handleChallenge() connect rejected: ${response.error?.message}")
                    _connectionState.value = ConnectionState.DISCONNECTED
                }
            } catch (e: Exception) {
                Log.e(TAG, "handleChallenge() timeout/error: ${e.message}")
                _connectionState.value = ConnectionState.DISCONNECTED
            }
        }
    }

    private fun handleChatEvent(frame: InboundFrame) {
        val payload = frame.payload ?: return
        val chatPayload = try {
            json.decodeFromJsonElement(ChatEventPayload.serializer(), payload)
        } catch (_: Exception) {
            return
        }

        val runId = chatPayload.runId ?: return
        if (activeRunId != null && runId != activeRunId) return

        when (chatPayload.state) {
            "delta" -> {
                val text = chatPayload.message?.content?.firstOrNull()?.text ?: return
                scope.launch { _chatResponse.emit(ChatResponseEvent.Delta(runId, text)) }
            }
            "final" -> {
                val text = chatPayload.message?.content?.firstOrNull()?.text ?: ""
                scope.launch { _chatResponse.emit(ChatResponseEvent.Final(runId, text)) }
                activeRunId = null
            }
        }
    }

    private fun handleResponse(frame: InboundFrame) {
        val id = frame.id ?: return
        pendingRpc.remove(id)?.complete(frame)
    }

    private suspend fun sendRpc(id: String, method: String, params: JsonObject): InboundFrame {
        if (_connectionState.value != ConnectionState.CONNECTED) {
            throw Exception("Not connected")
        }
        val request = RequestFrame(id = id, method = method, params = params)
        val deferred = CompletableDeferred<InboundFrame>()
        pendingRpc[id] = deferred

        val text = json.encodeToString(RequestFrame.serializer(), request)
        webSocket?.send(text) ?: throw Exception("WebSocket unavailable")

        return withTimeout(30_000) { deferred.await() }
    }

    private fun handleDisconnect() {
        _connectionState.value = ConnectionState.DISCONNECTED
        webSocket = null
        pendingRpc.values.forEach { it.cancel() }
        pendingRpc.clear()
        activeRunId = null

        if (shouldReconnect) {
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val delayMs = min(1000L * (1L shl reconnectAttempt.coerceAtMost(20)), 30_000L)
            reconnectAttempt++
            delay(delayMs)
            if (shouldReconnect) {
                doConnect()
            }
        }
    }
}

sealed class ChatResponseEvent {
    data class Delta(val runId: String, val fullText: String) : ChatResponseEvent()
    data class Final(val runId: String, val fullText: String) : ChatResponseEvent()
}
