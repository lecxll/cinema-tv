package pt.cinema.remote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Atalhos enviados a partir do telemóvel (guardados para os poder remover depois). */
class Shortcuts(context: Context) {

    data class Sent(val remoteId: String, val label: String, val cat: String, val url: String?, val appId: String?)

    private val prefs = context.getSharedPreferences("cinema_shortcuts", Context.MODE_PRIVATE)

    val categories = listOf(
        "streaming" to "Streaming",
        "tv" to "TV Portuguesa",
        "rtp" to "Diretos RTP",
        "sictvi" to "Diretos SIC · TVI",
        "gratis" to "Grátis",
        "sistema" to "Sistema",
    )

    fun all(): List<Sent> {
        val arr = JSONArray(prefs.getString("sent", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Sent(o.getString("remoteId"), o.getString("label"), o.optString("cat"),
                o.optString("url").ifEmpty { null }, o.optString("appId").ifEmpty { null })
        }
    }

    private fun store(list: List<Sent>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("remoteId", it.remoteId).put("label", it.label).put("cat", it.cat)
                .put("url", it.url ?: "").put("appId", it.appId ?: ""))
        }
        prefs.edit().putString("sent", arr.toString()).apply()
    }

    /** Cria o pedido "add" e guarda-o localmente. Devolve as operações a enviar. */
    fun add(label: String, cat: String, url: String?, appId: String?): JSONArray {
        val s = Sent("phone-" + UUID.randomUUID().toString().take(8), label, cat, url, appId)
        store(all() + s)
        val item = JSONObject().put("label", label).put("cat", cat).put("remoteId", s.remoteId)
        if (url != null) item.put("url", url)
        if (appId != null) item.put("appId", appId)
        return JSONArray().put(JSONObject().put("op", "add").put("item", item))
    }

    fun remove(remoteId: String): JSONArray {
        store(all().filter { it.remoteId != remoteId })
        return JSONArray().put(JSONObject().put("op", "remove").put("remoteId", remoteId))
    }

    companion object {
        /** Normaliza um endereço escrito à pressa ("filmin.pt" → "https://filmin.pt"). */
        fun normalizeUrl(raw: String): String? {
            var u = raw.trim()
            if (u.isEmpty()) return null
            if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "https://$u"
            val host = u.substringAfter("://").substringBefore('/').substringBefore('?')
            return if (host.contains('.') && !host.contains(' ')) u else null
        }

        /** Nome sugerido a partir do endereço ("www.filmin.pt" → "Filmin"). */
        fun suggestName(url: String): String {
            val host = url.substringAfter("://").substringBefore('/').removePrefix("www.")
            val skip = setOf("pt", "com", "tv", "net", "org", "play", "watch")
            val base = host.split('.').firstOrNull { it !in skip } ?: host
            return base.replaceFirstChar { it.uppercase() }
        }
    }
}
