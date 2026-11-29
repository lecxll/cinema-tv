package pt.cinema.remote

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Cliente do protocolo SSAP (o mesmo que a app LG ThinQ usa) para TVs LG webOS.
 * Liga por wss://IP:3001 (TVs recentes) e, se falhar, por ws://IP:3000.
 */
class LgTv(private val context: Context, private val listener: Listener) {

    enum class State { DISCONNECTED, CONNECTING, PROMPT, CONNECTED, ERROR }

    companion object { const val CINEMA_APP_ID = "pt.cinema.home" }

    data class AppInfo(val id: String, val title: String, val icon: String?)

    interface Listener {
        fun onState(state: State, message: String)
        fun onApps(apps: List<AppInfo>)
        fun onVolume(volume: Int, muted: Boolean)
        fun onMac(mac: String)
        /** Um campo de texto na TV ganhou (true) ou perdeu (false) o foco. */
        fun onTextField(focused: Boolean) {}
    }

    private val prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE)

    // A TV usa um certificado próprio (auto-assinado). Só aceitamos isto porque
    // a ligação é feita para um endereço da rede de casa escolhido por ti.
    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }
    private val client: OkHttpClient = run {
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, arrayOf(trustAll), SecureRandom())
        OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }

    private var ws: WebSocket? = null
    private var pointer: WebSocket? = null
    private var pointerOpening = false
    private val pendingPointer = mutableListOf<String>()
    private val ids = AtomicInteger(1)
    private val callbacks = ConcurrentHashMap<String, (JSONObject?, String?) -> Unit>()
    private var triedInsecure = false
    private var generation = 0

    var state: State = State.DISCONNECTED
        private set
    var ip: String = prefs.getString("ip", "") ?: ""
        private set
    var muted = false
        private set

    val mac: String get() = prefs.getString("mac", "") ?: ""

    private fun setState(s: State, msg: String) {
        state = s
        listener.onState(s, msg)
    }

    // ---------------- Ligação ----------------

    fun connect(address: String) {
        val target = address.trim()
        if (target.isEmpty()) return
        disconnect()
        ip = target
        prefs.edit().putString("ip", target).apply()
        triedInsecure = false
        open("wss://$target:3001")
    }

    private fun open(url: String) {
        val gen = ++generation
        setState(State.CONNECTING, "A ligar a $ip…")
        val req = Request.Builder().url(url).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != generation) return
                register(signed = true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != generation) return
                handle(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != generation) return
                if (!triedInsecure && state != State.CONNECTED) {
                    triedInsecure = true
                    open("ws://$ip:3000")
                    return
                }
                closePointer()
                setState(State.ERROR, "Sem ligação à TV (${t.message ?: "erro"})")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen != generation) return
                closePointer()
                setState(State.DISCONNECTED, "Desligado")
            }
        })
    }

    fun disconnect() {
        generation++
        closePointer()
        ws?.close(1000, "bye")
        ws = null
        callbacks.clear()
        if (state != State.DISCONNECTED) setState(State.DISCONNECTED, "Desligado")
    }

    private fun register(signed: Boolean) {
        val pairing = JSONObject(context.assets.open("pairing.json").bufferedReader().use { it.readText() })
        if (!signed) {
            val manifest = pairing.getJSONObject("manifest")
            manifest.remove("signed")
            manifest.put("appVersion", "1.0")
            val perms = manifest.getJSONArray("permissions")
            perms.put("CONTROL_INPUT_TEXT")
            perms.put("CONTROL_MOUSE_AND_KEYBOARD")
        }
        val key = prefs.getString("client-key", null)
        if (!key.isNullOrEmpty()) pairing.put("client-key", key)
        val id = "register_" + ids.getAndIncrement()
        callbacks[id] = { payload, error ->
            if (error != null) {
                if (signed && error.contains("blacklisted", ignoreCase = true)) {
                    register(signed = false)
                } else {
                    setState(State.ERROR, "A TV recusou a ligação: $error")
                }
            } else if (payload != null && payload.optString("client-key").isNotEmpty()) {
                callbacks.remove(id)
                prefs.edit().putString("client-key", payload.getString("client-key")).apply()
                onRegistered()
            } else if (payload?.optString("pairingType") == "PROMPT") {
                setState(State.PROMPT, "Aceita o pedido que apareceu na TV")
            }
        }
        val msg = JSONObject().put("id", id).put("type", "register").put("payload", pairing)
        ws?.send(msg.toString())
    }

    private fun onRegistered() {
        setState(State.CONNECTED, "Ligado à TV")
        refreshApps()
        refreshVolume()
        request("ssap://com.webos.service.connectionmanager/getinfo") { p, _ ->
            val m = p?.optJSONObject("wiredInfo")?.optString("macAddress").orEmpty()
                .ifEmpty { p?.optJSONObject("wifiInfo")?.optString("macAddress").orEmpty() }
            if (m.isNotEmpty()) {
                prefs.edit().putString("mac", m).apply()
                listener.onMac(m)
            }
        }
        openPointer()
        registerKeyboard()
    }

    /**
     * Regista o telemóvel como teclado remoto. As TVs recentes só aceitam texto
     * (insertText) de quem está registado, e avisam quando um campo ganha o foco.
     */
    private fun registerKeyboard() {
        subscribe("ssap://com.webos.service.ime/registerRemoteKeyboard") { p, _ ->
            val w = p?.optJSONObject("currentWidget") ?: return@subscribe
            listener.onTextField(w.optBoolean("focus", false))
        }
    }

    fun subscribe(uri: String, payload: JSONObject = JSONObject(), cb: (JSONObject?, String?) -> Unit) {
        val socket = ws ?: return
        val id = "sub_" + ids.getAndIncrement()
        callbacks[id] = cb
        val msg = JSONObject().put("id", id).put("type", "subscribe").put("uri", uri).put("payload", payload)
        socket.send(msg.toString())
    }

    private fun handle(text: String) {
        val msg = try { JSONObject(text) } catch (e: Exception) { return }
        val id = msg.optString("id")
        val cb = callbacks[id] ?: return
        when (msg.optString("type")) {
            "error" -> {
                if (!id.startsWith("register_")) callbacks.remove(id)
                cb(null, msg.optString("error", "erro"))
            }
            "registered" -> cb(msg.optJSONObject("payload"), null)
            else -> {
                if (!id.startsWith("register_") && !id.startsWith("sub_")) callbacks.remove(id)
                cb(msg.optJSONObject("payload"), null)
            }
        }
    }

    fun request(uri: String, payload: JSONObject = JSONObject(), cb: ((JSONObject?, String?) -> Unit)? = null) {
        val socket = ws ?: return
        val id = "req_" + ids.getAndIncrement()
        if (cb != null) callbacks[id] = cb
        val msg = JSONObject().put("id", id).put("type", "request").put("uri", uri).put("payload", payload)
        socket.send(msg.toString())
    }

    // ---------------- Socket de rato/teclas ----------------

    private fun openPointer() {
        if (pointer != null || pointerOpening) return
        pointerOpening = true
        request("ssap://com.webos.service.networkinput/getPointerInputSocket") { p, err ->
            val path = p?.optString("socketPath").orEmpty()
            if (err != null || path.isEmpty()) { pointerOpening = false; return@request }
            pointer = client.newWebSocket(Request.Builder().url(path).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    pointerOpening = false
                    synchronized(pendingPointer) {
                        pendingPointer.forEach { webSocket.send(it) }
                        pendingPointer.clear()
                    }
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    pointerOpening = false
                    if (pointer === webSocket) pointer = null
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (pointer === webSocket) pointer = null
                }
            })
        }
    }

    private fun closePointer() {
        pointer?.close(1000, "bye")
        pointer = null
        pointerOpening = false
        synchronized(pendingPointer) { pendingPointer.clear() }
    }

    private fun sendPointer(fields: List<Pair<String, String>>) {
        val text = fields.joinToString("\n") { "${it.first}:${it.second}" } + "\n\n"
        val p = pointer
        if (p != null && p.send(text)) return
        synchronized(pendingPointer) { if (pendingPointer.size < 20) pendingPointer.add(text) }
        if (state == State.CONNECTED) openPointer()
    }

    /** Teclas: UP, DOWN, LEFT, RIGHT, ENTER, BACK, HOME, EXIT, MENU, INFO, RED, GREEN, YELLOW, BLUE, PLAY, PAUSE, ... */
    fun button(name: String) = sendPointer(listOf("type" to "button", "name" to name))

    fun move(dx: Int, dy: Int) = sendPointer(listOf("type" to "move", "dx" to dx.toString(), "dy" to dy.toString(), "down" to "0"))

    fun click() = sendPointer(listOf("type" to "click"))

    fun scroll(dy: Int) = sendPointer(listOf("type" to "scroll", "dx" to "0", "dy" to dy.toString()))

    // ---------------- Comandos ----------------

    fun volumeUp() = request("ssap://audio/volumeUp") { _, _ -> refreshVolume() }
    fun volumeDown() = request("ssap://audio/volumeDown") { _, _ -> refreshVolume() }
    fun toggleMute() = request("ssap://audio/setMute", JSONObject().put("mute", !muted)) { _, _ -> refreshVolume() }
    fun channelUp() = request("ssap://tv/channelUp")
    fun channelDown() = request("ssap://tv/channelDown")
    fun turnOff() = request("ssap://system/turnOff")
    fun launch(appId: String) = request("ssap://system.launcher/launch", JSONObject().put("id", appId))
    /** Abre um endereço no browser da TV. */
    fun openUrl(url: String) = request("ssap://system.launcher/open", JSONObject().put("target", url))

    /** App que está a dar na TV neste momento. */
    fun foregroundApp(cb: (String?) -> Unit) =
        request("ssap://com.webos.applicationManager/getForegroundAppInfo") { p, _ -> cb(p?.optString("appId")?.ifEmpty { null }) }

    fun insertText(text: String, cb: ((String?) -> Unit)? = null) =
        request("ssap://com.webos.service.ime/insertText", JSONObject().put("text", text).put("replace", false)) { _, err -> cb?.invoke(err) }
    fun deleteChars(count: Int) = request("ssap://com.webos.service.ime/deleteCharacters", JSONObject().put("count", count))
    fun sendEnter(cb: ((String?) -> Unit)? = null) =
        request("ssap://com.webos.service.ime/sendEnterKey") { _, err -> cb?.invoke(err) }
    /** Envia alterações de atalhos para a app Cinema na TV (abre-a, com os pedidos como parâmetros). */
    fun sendCinemaOps(ops: JSONArray, cb: ((Boolean, String?) -> Unit)? = null) {
        val payload = JSONObject()
            .put("id", CINEMA_APP_ID)
            .put("params", JSONObject().put("cinema", JSONObject().put("ops", ops)))
        request("ssap://system.launcher/launch", payload) { _, err -> cb?.invoke(err == null, err) }
    }

    fun toast(message: String) = request("ssap://system.notifications/createToast", JSONObject().put("message", message))

    fun refreshVolume() {
        request("ssap://audio/getVolume") { p, _ ->
            if (p == null) return@request
            val status = p.optJSONObject("volumeStatus")
            val vol = status?.optInt("volume", -1) ?: p.optInt("volume", -1)
            muted = status?.optBoolean("muteStatus", false) ?: p.optBoolean("muted", false)
            if (vol >= 0) listener.onVolume(vol, muted)
        }
    }

    fun refreshApps() {
        request("ssap://com.webos.applicationManager/listLaunchPoints") { p, _ ->
            val arr: JSONArray = p?.optJSONArray("launchPoints") ?: return@request
            val list = ArrayList<AppInfo>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val icon = o.optString("largeIcon").ifEmpty { o.optString("icon") }
                list.add(AppInfo(o.optString("id"), o.optString("title"), icon.ifEmpty { null }))
            }
            listener.onApps(list)
        }
    }
}
