package pt.cinema.remote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Os atalhos do Cinema (os mesmos da TV) e as cores da roda complementar. */
object Atalhos {

    data class Categoria(val id: String, val titulo: String)

    data class Item(
        val id: String,
        val label: String,
        val cat: String,
        val appId: String?,
        val match: List<String>,
        val url: String?,
        val fav: Boolean,
        val hidden: Boolean,
        val hueShift: Int,
    )

    class Lista(val categorias: List<Categoria>, val itens: List<Item>, val favOrder: List<String> = emptyList())

    /** As tuas estrelas e a tua ordem (guardadas no telemóvel e enviadas para a TV). */
    class Arrumacao(var favs: MutableList<String>?, val ordem: MutableMap<String, MutableList<String>>, val lixo: MutableList<String> = mutableListOf(), val cats: MutableMap<String, String> = mutableMapOf())

    /** Versão publicada no GitHub: muda quando o config.json do repositório muda. */
    const val REMOTE_URL = "https://raw.githubusercontent.com/lecxll/cinema-tv/main/tv-app/config.json"

    fun parse(json: String): Lista {
        val o = JSONObject(json)
        val cats = o.getJSONArray("categories")
        val items = o.getJSONArray("items")
        val c = (0 until cats.length()).map { cats.getJSONObject(it).let { x -> Categoria(x.getString("id"), x.getString("title")) } }
        val i = (0 until items.length()).map {
            val x = items.getJSONObject(it)
            val m = x.optJSONArray("match")
            Item(
                id = x.optString("id"),
                label = x.getString("label"),
                cat = x.optString("cat"),
                appId = x.optString("appId").ifEmpty { null },
                match = if (m == null) emptyList() else (0 until m.length()).map { k -> m.getString(k) },
                url = x.optString("url").ifEmpty { null },
                fav = x.optBoolean("fav", false),
                hidden = x.optBoolean("hidden", false),
                hueShift = x.optInt("hueShift", 0),
            )
        }
        val fo = o.optJSONArray("favOrder")
        return Lista(c, i, if (fo == null) emptyList() else (0 until fo.length()).map { fo.getString(it) })
    }

    fun carregarArrumacao(context: Context): Arrumacao {
        val s = context.getSharedPreferences("atalhos", Context.MODE_PRIVATE).getString("arrumacao", null)
        val a = Arrumacao(null, mutableMapOf())
        if (s != null) try {
            val o = JSONObject(s)
            o.optJSONArray("favs")?.let { f -> a.favs = (0 until f.length()).map { f.getString(it) }.toMutableList() }
            o.optJSONObject("cats")?.let { c -> for (k in c.keys()) a.cats[k] = c.getString(k) }
            o.optJSONArray("lixo")?.let { f -> for (k in 0 until f.length()) a.lixo.add(f.getString(k)) }
            val ord = o.optJSONObject("ordem")
            if (ord != null) for (k in ord.keys()) {
                val arr = ord.getJSONArray(k)
                a.ordem[k] = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            }
        } catch (_: Exception) {}
        return a
    }

    fun paraJson(a: Arrumacao, lista: Lista): JSONObject {
        val ord = JSONObject()
        for ((k, v) in a.ordem) ord.put(k, JSONArray(v))
        return JSONObject().put("favs", JSONArray(favoritos(lista, a).map { it.id })).put("ordem", ord).put("lixo", JSONArray(a.lixo)).put("cats", JSONObject(a.cats as Map<*, *>))
    }

    fun guardarArrumacao(context: Context, a: Arrumacao, lista: Lista) {
        context.getSharedPreferences("atalhos", Context.MODE_PRIVATE).edit()
            .putString("arrumacao", paraJson(a, lista).toString()).putBoolean("arrumacaoPorEnviar", true).apply()
    }

    /** Ids dos favoritos: os teus, ou (1.ª vez) os da lista de origem. */
    fun idsFavoritos(lista: Lista, a: Arrumacao): MutableList<String> {
        a.favs?.let { return it }
        val base = (lista.favOrder + lista.itens.filter { it.fav }.map { it.id }).distinct().toMutableList()
        a.favs = base
        return base
    }

    /** Categoria do cartão: a que escolheste ao arrastar, ou a de origem. */
    fun catDe(item: Item, a: Arrumacao): String = a.cats[item.id] ?: item.cat

    fun favoritos(lista: Lista, a: Arrumacao): List<Item> {
        val porId = lista.itens.associateBy { it.id }
        return idsFavoritos(lista, a).mapNotNull { porId[it] }.filter { !it.hidden && it.id !in a.lixo }
    }

    /** Cartões de uma categoria pela tua ordem; os novos vão para o fim. */
    fun daCategoria(lista: Lista, a: Arrumacao, cat: String): List<Item> {
        if (cat == "__fav") return favoritos(lista, a)
        if (cat == "__lixo") { val porId = lista.itens.associateBy { it.id }; return a.lixo.mapNotNull { porId[it] } }
        val todos = lista.itens.filter { catDe(it, a) == cat && !it.hidden && it.id !in a.lixo }
        val ordem = a.ordem[cat] ?: return todos
        return todos.sortedBy { val k = ordem.indexOf(it.id); if (k < 0) 100000 + todos.indexOf(it) else k }
    }

    /** Lista guardada (ou a que vem dentro da app). */
    fun carregar(context: Context): Lista {
        val prefs = context.getSharedPreferences("atalhos", Context.MODE_PRIVATE)
        val cached = prefs.getString("config", null)
        if (cached != null) try { return parse(cached) } catch (_: Exception) {}
        return parse(context.assets.open("config.json").bufferedReader().use { it.readText() })
    }

    /** Vai buscar a versão do GitHub; devolve null se não houver rede. */
    fun atualizar(context: Context): Lista? = try {
        val conn = URL(REMOTE_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 4000
        conn.readTimeout = 5000
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val lista = parse(text)
        context.getSharedPreferences("atalhos", Context.MODE_PRIVATE).edit().putString("config", text).apply()
        lista
    } catch (_: Exception) { null }

    /** App instalada na TV que corresponde ao atalho (pelo ID ou pelo nome), como na TV. */
    fun resolverApp(item: Item, instaladas: List<LgTv.AppInfo>?): String? {
        val app = item.appId
        if (app != null && (app.startsWith("com.webos.") || app.startsWith("com.palm."))) return app
        if (instaladas == null) return app
        if (app != null && instaladas.any { it.id == app }) return app
        for (nome in item.match.map { it.lowercase().trim() }) {
            val exato = instaladas.firstOrNull { it.title.lowercase().trim() == nome }
            if (exato != null) return exato.id
            if (nome.length > 2) {
                val prefixo = instaladas.firstOrNull { it.title.lowercase().trim().startsWith(nome) }
                if (prefixo != null) return prefixo.id
            }
        }
        return null
    }

    fun iniciais(label: String): String {
        val words = label.replace(Regex("[^\\p{L}\\p{N}+ ]"), " ").trim().split(Regex("\\s+"))
        if (words.size > 1) return (words[0].take(1) + words[1].take(1)).uppercase()
        val w = words.firstOrNull().orEmpty().ifEmpty { "?" }
        val tail = if (w.last().isDigit() && w.length > 1) w.takeLast(1) else ""
        return (w.take(1) + tail).uppercase()
    }

    // ---------------- Cores (iguais à TV) ----------------

    val GRID_ORDER = intArrayOf(0, 180, 30, 210, 120, 300, 150, 330, 240, 60, 270, 90)
    val CAT_ORDER = intArrayOf(45, 225, 0, 180, 120, 300, 90, 270, 30, 210, 150, 330)

    fun wrap(h: Int) = ((h % 360) + 360) % 360
    fun tileHue(index: Int) = wrap(GRID_ORDER[index % 12] + (index / 12) * 15)
    fun catHue(index: Int) = wrap(CAT_ORDER[index % 12] + (index / 12) * 15)

    /** HSL (0–360, 0–100, 0–100) → cor ARGB. */
    fun hsl(h: Int, s: Int, l: Int): Int {
        val rgb = hslToRgb(h.toDouble(), s / 100.0, l / 100.0)
        return (0xFF shl 24) or ((rgb[0] * 255).toInt() shl 16) or ((rgb[1] * 255).toInt() shl 8) or (rgb[2] * 255).toInt()
    }

    private fun hslToRgb(h: Double, s: Double, l: Double): DoubleArray {
        val a = s * min(l, 1 - l)
        fun f(n: Int): Double {
            val k = (n + h / 30) % 12
            return l - a * max(-1.0, min(k - 3, min(9 - k, 1.0)))
        }
        return doubleArrayOf(f(0), f(8), f(4))
    }

    fun luminance(h: Int, s: Int, l: Int): Double {
        val c = hslToRgb(h.toDouble(), s / 100.0, l / 100.0).map { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]
    }

    private const val DARK = 0xFF14121C.toInt()
    private val DARK_L = 0.0063

    /** Branco ou escuro: o que se lê melhor sobre o meio do gradiente. */
    fun tinta(h: Int): Int {
        val lum = luminance(wrap(h), 85, 42)
        val branco = 1.05 / (lum + 0.05)
        val escuro = (lum + 0.05) / (DARK_L + 0.05)
        return if (branco >= escuro) 0xFFFFFFFF.toInt() else DARK
    }

    fun gradiente(h: Int) = intArrayOf(hsl(wrap(h), 85, 52), hsl(wrap(h + 25), 80, 30))

    @Suppress("unused")
    fun distancia(a: Int, b: Int): Int { val d = abs(a - b) % 360; return min(d, 360 - d) }
}
