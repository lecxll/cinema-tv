package pt.cinema.remote

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.content.ClipData
import android.view.DragEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Cinema Remote: um só ecrã com os atalhos da TV (as mesmas categorias e cores)
 * e, em baixo, o volume e o botão sem som.
 */
class MainActivity : Activity(), LgTv.Listener {

    companion object {
        const val BROWSER = "com.webos.app.browser"
        const val TILE_H = 76
        const val ATALHOS = 0; const val RATO = 1; const val TECLADO = 2; const val AMBOS = 3
    }

    private lateinit var tv: LgTv
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(3)

    private var lista: Atalhos.Lista? = null
    private var instaladas: List<LgTv.AppInfo>? = null
    private var catAtual = "__fav"
    private lateinit var arrumacao: Atalhos.Arrumacao

    // Arrastar cartões: id do cartão em movimento e a ordem enquanto se arrasta
    private var dragId: String? = null
    private var lixoAlvo: String? = null   // cartão que mostra o caixote (depois de 4 s premido)
    private var dragOrdem: MutableList<String>? = null
    private var bordaDir = 0
    private val virarPagina = object : Runnable {
        override fun run() {
            val id = dragId ?: return
            val ordem = dragOrdem ?: return
            val nova = page + bordaDir
            if (nova < 0 || nova >= paginas()) return
            // o cartão passa para o início (ou fim) da página seguinte (ou anterior)
            val alvo = (if (bordaDir > 0) nova * perPage else nova * perPage + perPage - 1).coerceIn(0, ordem.size - 1)
            ordem.remove(id); ordem.add(alvo, id)
            page = nova
            renderGrid()
            grid.translationX = bordaDir * dp(60).toFloat(); grid.animate().translationX(0f).setDuration(180).start()
            haptic(grid)
            main.postDelayed(this, 900) // continua a virar se ficar encostado à borda
        }
    }

    private lateinit var root: FrameLayout
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var chips: LinearLayout
    private lateinit var grid: GridLayout
    private lateinit var pager: SwipeFrame
    private lateinit var dots: LinearLayout
    private var page = 0
    private var perPage = 8
    private lateinit var connectPanel: LinearLayout
    private lateinit var ipField: EditText
    private lateinit var volText: TextView
    private lateinit var muteBtn: View
    private var wakingUntil = 0L
    private var nowAppId: String? = null

    // Modos: atalhos, rato, teclado, rato + teclado (botões sempre visíveis no topo)
    private lateinit var topRow: View
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var mousePanel: LinearLayout
    private lateinit var touchpad: Touchpad
    private lateinit var kbRow: LinearLayout
    private lateinit var kbField: EditText
    private lateinit var kbHint: View
    private lateinit var kbTip: View
    private lateinit var dock: View
    private val modeButtons = arrayOfNulls<ImageView>(4)
    private var mode = ATALHOS
    private val keyboardOpen get() = mode == TECLADO || mode == AMBOS
    private var forcedShortcuts = false
    private var lastTyped = ""
    private var suppressWatcher = false
    private var started = false
    private var fieldFocused = false
    private var sendLabel: TextView? = null
    private var lastTextError = 0L
    private val poller = object : Runnable {
        override fun run() {
            if (started && tv.state == LgTv.State.CONNECTED) refreshNow()
            main.postDelayed(this, 3000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0B0D22.toInt()
        window.navigationBarColor = 0xFF0D0B1E.toInt()
        tv = LgTv(this, this)
        setContentView(buildUi())
        ipField.setText(tv.ip)
        lista = Atalhos.carregar(this)
        arrumacao = Atalhos.carregarArrumacao(this)
        renderChips(); renderGrid()
        showConnect(true)
        io.execute {
            val nova = Atalhos.atualizar(this)
            if (nova != null) main.post { lista = nova; renderChips(); renderGrid() }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        main.removeCallbacks(poller); main.postDelayed(poller, 3000)
        if (tv.ip.isNotEmpty() && tv.state != LgTv.State.CONNECTED) tv.connect(tv.ip)
    }

    override fun onStop() {
        super.onStop()
        started = false
        main.removeCallbacks(poller)
        tv.disconnect()
    }

    // Os botões de volume do telemóvel controlam o volume da TV.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (tv.state == LgTv.State.CONNECTED) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> { tv.volumeUp(); return true }
                KeyEvent.KEYCODE_VOLUME_DOWN -> { tv.volumeDown(); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------------- Ligação à TV ----------------

    override fun onState(state: LgTv.State, message: String) {
        main.post {
            statusText.text = message
            (statusDot.background as GradientDrawable).setColor(
                when (state) {
                    LgTv.State.CONNECTED -> 0xFF4ADE80.toInt()
                    LgTv.State.CONNECTING, LgTv.State.PROMPT -> 0xFFFFC46B.toInt()
                    else -> 0xFFE05A5A.toInt()
                }
            )
            when (state) {
                LgTv.State.CONNECTED -> { showConnect(false); wakingUntil = 0; refreshNow() }
                LgTv.State.ERROR, LgTv.State.DISCONNECTED -> {
                    if (System.currentTimeMillis() < wakingUntil) {
                        statusText.text = "A ligar a TV…"
                        main.postDelayed({ if (tv.state != LgTv.State.CONNECTED) tv.connect(tv.ip) }, 2500)
                    } else if (state == LgTv.State.ERROR) showConnect(true)
                }
                else -> {}
            }
        }
    }

    override fun onApps(apps: List<LgTv.AppInfo>) {
        main.post { instaladas = apps; renderGrid(); refreshNow() }
    }

    override fun onVolume(volume: Int, muted: Boolean) {
        main.post {
            volText.text = if (muted) "SEM SOM" else "$volume"
            muteBtn.alpha = if (muted) 1f else 0.85f
        }
    }

    override fun onMac(mac: String) {}

    /** A TV avisa quando clicas num campo de texto: o teclado do telemóvel abre sozinho. */
    override fun onTextField(focused: Boolean) {
        main.post {
            fieldFocused = focused
            if (focused && tv.state == LgTv.State.CONNECTED && !keyboardOpen) {
                forcedShortcuts = false
                setMode(AMBOS)
            }
            updateSendLabel()
        }
    }

    private fun refreshNow() {
        tv.foregroundApp { id ->
            main.post {
                val mudou = id != nowAppId
                if (mudou) forcedShortcuts = false
                nowAppId = id
                if (id == LgTv.CINEMA_APP_ID) enviarArrumacao()
                if (tv.state == LgTv.State.CONNECTED) {
                    val noBrowser = id == BROWSER
                    val nome = instaladas?.firstOrNull { it.id == id }?.title
                    statusText.text = when {
                        noBrowser -> "TV no browser"
                        nome != null -> "Ligado · a ver $nome"
                        else -> "Ligado à TV"
                    }
                    if (mudou && !keyboardOpen) setMode(if (noBrowser && !forcedShortcuts) RATO else ATALHOS)
                }
            }
        }
    }

    // ---------------- Interface ----------------

    private fun buildUi(): View {
        root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0B0D22.toInt(), 0xFF0D0B1E.toInt(), 0xFF140A18.toInt()))
        // brilhos de cor complementar nos cantos
        root.addView(glow(Atalhos.hsl(0, 70, 30), Gravity.TOP or Gravity.END))
        root.addView(glow(Atalhos.hsl(180, 70, 22), Gravity.BOTTOM or Gravity.START))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Cabeçalho
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(26), dp(20), 0) }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(text("", 14f, 0xE6F3F4F8.toInt()).apply {
            text = android.text.SpannableString("NUNU RJP452º").apply {
                setSpan(android.text.style.RelativeSizeSpan(0.72f), 5, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.18f; maxLines = 1
        })
        val st = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
        statusDot = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE05A5A.toInt()) } }
        st.addView(statusDot, LinearLayout.LayoutParams(dp(8), dp(8)))
        statusText = text("Desligado", 12f, 0xBFF3F4F8.toInt()).apply { setPadding(dp(7), 0, 0, 0) }
        st.addView(statusText)
        st.setOnClickListener { showConnect(connectPanel.visibility != View.VISIBLE) }
        titles.addView(st)
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val icons = listOf(RATO to CursorIcon(dp(1).toFloat()), TECLADO to KeyboardIcon(dp(2).toFloat()), AMBOS to BothIcon(dp(2).toFloat()))
        val nomes = mapOf(RATO to "Rato", TECLADO to "Teclado", AMBOS to "Rato e teclado")
        for ((m, icon) in icons) {
            val b = ImageView(this).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = nomes[m]
                setOnClickListener {
                    haptic(it)
                    if (mode == m) { forcedShortcuts = nowAppId == BROWSER; setMode(ATALHOS) } else setMode(m)
                }
            }
            modeButtons[m] = b
            header.addView(b, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(8) })
        }
        header.addView(powerButton().apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(10) })
        col.addView(header)

        // Categorias (mais espaço por cima e por baixo)
        chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(20), 0, dp(20), 0) }
        chips = LinearLayout(this)
        chipScroll.addView(chips)
        topRow = chipScroll
        col.addView(chipScroll, lp(top = 30))

        // Atalhos
        // Atalhos em páginas: deslizar ← página seguinte, → página anterior; pontinhos por baixo
        pager = SwipeFrame(this) { dir -> mudarPagina(dir) }.apply { setPadding(dp(20), 0, dp(20), dp(110)) }
        val pageCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        grid = GridLayout(this).apply { columnCount = 2 }
        pageCol.addView(grid)
        dots = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, 0) }
        pageCol.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pager.addView(pageCol, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pager.setOnDragListener { _, e -> onDrag(e) }
        chipScroll.setOnDragListener { _, e -> onDragChips(e) }
        pager.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) main.post { renderGrid() }
        }
        val body = FrameLayout(this)
        body.addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        mousePanel = buildMousePanel()
        body.addView(mousePanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        connectPanel = buildConnect()
        body.addView(connectPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(20), 0, dp(20), 0) })
        col.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(42) })

        // Barra do som (fixa em baixo)
        dock = buildDock()
        root.addView(dock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(14)) })
        setMode(ATALHOS)
        return root
    }

    private fun glow(color: Int, gravity: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(260).toFloat()
            colors = intArrayOf((color and 0x00FFFFFF) or (0xB0 shl 24), Color.TRANSPARENT)
        }
        layoutParams = FrameLayout.LayoutParams(dp(420), dp(420), gravity).apply {
            if (gravity and Gravity.END == Gravity.END) setMargins(0, -dp(180), -dp(180), 0) else setMargins(-dp(180), 0, 0, -dp(180))
        }
    }

    private fun powerButton(): View = ImageView(this).apply {
        setImageDrawable(PowerIcon(dp(2).toFloat()))
        scaleType = ImageView.ScaleType.CENTER
        background = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF),
            GradientDrawable(GradientDrawable.Orientation.TL_BR, Atalhos.gradiente(0)).apply { shape = GradientDrawable.OVAL }, null)
        contentDescription = "Ligar ou desligar a TV"
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { haptic(it); power() }
    }

    private fun buildDock(): View {
        val dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(0xEB141228.toInt(), 26, 1, 0x1FFFFFFF)
            elevation = dp(8).toFloat()
        }
        // −  ·  sem som (pequeno, ao meio)  ·  +
        dock.addView(volKey("−", "VOL", "Baixar volume") { tv.volumeDown() }, LinearLayout.LayoutParams(0, dp(72), 1f))
        muteBtn = ImageView(this).apply {
            setImageDrawable(MuteIcon(dp(2).toFloat()))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Cortar o som"
            background = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF),
                GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Atalhos.hsl(30, 90, 55), Atalhos.hsl(55, 90, 35))).apply { cornerRadius = dp(16).toFloat() }, null)
            setOnClickListener { haptic(it); tv.toggleMute() }
        }
        dock.addView(muteBtn, LinearLayout.LayoutParams(dp(52), dp(52)).apply { setMargins(dp(8), 0, dp(8), 0) })
        val plus = volKey("+", "", "Subir volume") { tv.volumeUp() }
        volText = plus.getChildAt(1) as TextView
        dock.addView(plus, LinearLayout.LayoutParams(0, dp(72), 1f))
        return dock
    }

    /** Botão de volume: símbolo grande e legenda pequena; repete enquanto estiver premido. */
    private fun volKey(symbol: String, caption: String, desc: String, action: () -> Unit): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            contentDescription = desc
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Atalhos.hsl(210, 80, 46), Atalhos.hsl(235, 75, 30))).apply { cornerRadius = dp(20).toFloat() }
        }
        box.addView(text(symbol, 30f, Color.WHITE).apply { gravity = Gravity.CENTER; includeFontPadding = false })
        box.addView(text(caption, 11f, 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER; letterSpacing = 0.15f })
        val repeater = object : Runnable { override fun run() { action(); main.postDelayed(this, 160) } }
        box.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.alpha = 0.6f; haptic(v); action(); main.postDelayed(repeater, 450) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.alpha = 1f; main.removeCallbacks(repeater) }
            }
            true
        }
        return box
    }

    private fun buildConnect(): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(0xF2181530.toInt(), 22, 1, 0x26FFFFFF)
            elevation = dp(6).toFloat()
        }
        c.addView(text("Ligar à TV", 17f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD })
        c.addView(text("O telemóvel e a TV têm de estar na mesma rede. Na primeira vez, aceita o pedido que aparece na TV.", 13f, 0xB3F3F4F8.toInt()).apply { setPadding(0, dp(6), 0, dp(12)) })
        ipField = EditText(this).apply {
            hint = "Endereço IP da TV (ex.: 192.168.1.50)"
            setHintTextColor(0x66F3F4F8)
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_PHONE
            background = rounded(0x55000000, 14, 1, 0x33FFFFFF)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        c.addView(ipField)
        val row = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        row.addView(pill("Procurar TV", false) { discover() }, LinearLayout.LayoutParams(0, dp(50), 1f))
        row.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        row.addView(pill("Ligar", true) { tv.connect(ipField.text.toString()) }, LinearLayout.LayoutParams(0, dp(50), 1f))
        c.addView(row)
        return c
    }

    private fun showConnect(show: Boolean) {
        connectPanel.visibility = if (show) View.VISIBLE else View.GONE
        pager.alpha = if (show) 0.25f else 1f
    }

    private fun categoriasVisiveis(): List<Atalhos.Categoria> {
        val l = lista ?: return emptyList()
        val lixo = arrumacao.lixo.count { id -> l.itens.any { it.id == id } }
        return listOf(Atalhos.Categoria("__fav", "★ Favoritos")) + l.categorias +
            (if (lixo > 0) listOf(Atalhos.Categoria("__lixo", "Reciclagem ($lixo)")) else emptyList())
    }

    private fun renderChips() {
        chips.removeAllViews()
        categoriasVisiveis().forEachIndexed { i, c ->
            if (i > 0) chips.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
            val on = c.id == catAtual
            val h = Atalhos.catHue(i)
            val chip = TextView(this).apply {
                text = c.titulo
                textSize = 14f
                setPadding(dp(16), dp(10), dp(16), dp(10))
                if (on) {
                    setTextColor(Atalhos.tinta(h))
                    typeface = Typeface.DEFAULT_BOLD
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, Atalhos.gradiente(h)).apply { cornerRadius = dp(20).toFloat() }
                } else {
                    setTextColor(Color.WHITE)
                    background = rounded(0x12FFFFFF, 20, 1, 0x1FFFFFFF)
                    setCompoundDrawablesRelativeWithIntrinsicBounds(Dot(Atalhos.hsl(h, 85, 55), dp(8)), null, null, null)
                    compoundDrawablePadding = dp(8)
                }
                setOnClickListener { haptic(it); lixoAlvo = null; catAtual = c.id; page = 0; renderChips(); renderGrid() }
                tag = c.id
            }
            chips.addView(chip)
        }
    }

    private fun itensDaCategoria(): List<Atalhos.Item> {
        val l = lista ?: return emptyList()
        val base = Atalhos.daCategoria(l, arrumacao, catAtual)
        val ordem = dragOrdem ?: return base
        val porId = base.associateBy { it.id }
        return ordem.mapNotNull { porId[it] }
    }

    /** Quantos cartões cabem numa página (2 colunas, filas de TILE_H + 12). */
    private fun calcPerPage(): Int {
        val h = pager.height - pager.paddingTop - pager.paddingBottom - dp(36) // espaço dos pontinhos
        if (h <= 0) return perPage
        val rows = maxOf(1, (h + dp(12)) / (dp(TILE_H) + dp(12)))
        return rows * 2
    }

    private fun mudarPagina(dir: Int) {
        val total = paginas()
        val nova = page + dir
        if (nova < 0 || nova >= total) {
            grid.animate().translationX(-dir * dp(14).toFloat()).setDuration(90).withEndAction { grid.animate().translationX(0f).setDuration(120).start() }.start()
            return
        }
        page = nova
        renderGrid()
        grid.translationX = dir * dp(80).toFloat(); grid.alpha = 0.3f
        grid.animate().translationX(0f).alpha(1f).setDuration(200).start()
    }

    private fun paginas(): Int = maxOf(1, (itensDaCategoria().size + perPage - 1) / perPage)

    private fun renderDots(total: Int) {
        dots.removeAllViews()
        if (total <= 1) return
        for (i in 0 until total) {
            val on = i == page
            dots.addView(View(this).apply {
                background = if (on) accentBg(4) else rounded(0x55FFFFFF, 4, 0, 0)
                setOnClickListener { val d = i - page; if (d != 0) { page = i - (if (d > 0) 1 else -1); mudarPagina(if (d > 0) 1 else -1) } }
            }, LinearLayout.LayoutParams(if (on) dp(22) else dp(8), dp(8)).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
    }

    private fun renderGrid() {
        grid.removeAllViews()
        perPage = calcPerPage()
        val todos = itensDaCategoria()
        page = page.coerceIn(0, paginas() - 1)
        val inicio = page * perPage
        val itens = todos.drop(inicio).take(perPage)
        renderDots(paginas())
        val w = (resources.displayMetrics.widthPixels - dp(40) - dp(12)) / 2
        if (itens.isEmpty()) {
            grid.addView(text("Sem atalhos nesta categoria.", 14f, 0x99F3F4F8.toInt()).apply { setPadding(0, dp(20), 0, 0) },
                GridLayout.LayoutParams().apply { columnSpec = GridLayout.spec(0, 2) })
            return
        }
        itens.forEachIndexed { i, item ->
            val h = Atalhos.wrap(Atalhos.tileHue(inicio + i) + item.hueShift * 30)
            val ink = Atalhos.tinta(h)
            val app = Atalhos.resolverApp(item, instaladas)
            val disponivel = app != null || item.url != null
            val cellLp = GridLayout.LayoutParams().apply {
                width = w; height = dp(TILE_H)
                setMargins(if (i % 2 == 0) 0 else dp(12), if (i < 2) 0 else dp(12), 0, 0)
            }
            if (item.id == dragId) {
                grid.addView(View(this).apply { background = DashedSlot(resources.displayMetrics.density); tag = item.id }, cellLp)
                return@forEachIndexed
            }
            val cell = FrameLayout(this).apply { tag = item.id }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(34), dp(12))
                background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF),
                    GradientDrawable(GradientDrawable.Orientation.TL_BR, Atalhos.gradiente(h)).apply {
                        cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x24FFFFFF)
                    }, null)
                alpha = if (disponivel) 1f else 0.45f
            }
            ligarToques(tile, cell, item)
            tile.gravity = Gravity.CENTER_VERTICAL
            tile.addView(text(item.label, 18f, ink).apply { typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            cell.addView(tile, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val dens = resources.displayMetrics.density
            val canto = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER }
            when {
                catAtual == "__lixo" -> canto.apply {
                    setImageDrawable(RestoreIcon(ink, dens))
                    contentDescription = "Recuperar ${item.label}"
                    setOnClickListener { haptic(it); recuperar(item) }
                }
                item.id == lixoAlvo -> canto.apply {
                    setImageDrawable(TrashIcon(ink, dens))
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33000000) }
                    contentDescription = "Mandar ${item.label} para a Reciclagem"
                    setOnClickListener { haptic(it); paraReciclagem(item) }
                }
                else -> canto.apply {
                    val eFav = lista?.let { Atalhos.idsFavoritos(it, arrumacao).contains(item.id) } ?: false
                    setImageDrawable(StarIcon(eFav, ink, dens))
                    contentDescription = if (eFav) "Tirar ${item.label} dos favoritos" else "Pôr ${item.label} nos favoritos"
                    setOnClickListener { haptic(it); lixoAlvo = null; alternarFavorito(item) }
                }
            }
            cell.addView(canto, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(2), dp(2), 0) })
            grid.addView(cell, cellLp)
        }
    }

    // ---------------- Estrela, arrastar e Reciclagem ----------------

    /**
     * Toque curto abre; premir e mexer arrasta; premir 4 s parado mostra o caixote do lixo.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun ligarToques(tile: View, cell: View, item: Atalhos.Item) {
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        var x0 = 0f; var y0 = 0f; var armado = false; var mexeu = false
        val armar = Runnable { armado = true; tile.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); tile.parent?.requestDisallowInterceptTouchEvent(true) }
        val caixote = Runnable {
            if (catAtual == "__lixo") return@Runnable
            tile.isPressed = false
            lixoAlvo = item.id
            tile.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            statusText.text = "Toca no caixote para mandar ${item.label} para a Reciclagem"
            renderGrid()
        }
        tile.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; armado = false; mexeu = false
                    if (lixoAlvo != null && lixoAlvo != item.id) { lixoAlvo = null; renderGrid(); return@setOnTouchListener false }
                    v.isPressed = true
                    main.postDelayed(armar, 450); main.postDelayed(caixote, 4000)
                }
                MotionEvent.ACTION_MOVE -> {
                    val longe = kotlin.math.abs(e.rawX - x0) > slop || kotlin.math.abs(e.rawY - y0) > slop
                    if (longe && !mexeu) {
                        mexeu = true
                        main.removeCallbacks(armar); main.removeCallbacks(caixote); v.isPressed = false
                        if (armado && catAtual != "__lixo") { lixoAlvo = null; comecarArrastar(cell, item) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(armar); main.removeCallbacks(caixote); v.isPressed = false
                    if (!armado && !mexeu) {
                        haptic(v)
                        if (lixoAlvo == item.id) { lixoAlvo = null; renderGrid() }
                        else if (catAtual == "__lixo") Toast.makeText(this, "Toca em ↺ para recuperar ${item.label}", Toast.LENGTH_SHORT).show()
                        else abrir(item)
                    }
                }
                MotionEvent.ACTION_CANCEL -> { main.removeCallbacks(armar); main.removeCallbacks(caixote); v.isPressed = false }
            }
            true
        }
    }

    private fun paraReciclagem(item: Atalhos.Item) {
        val l = lista ?: return
        lixoAlvo = null
        if (item.id !in arrumacao.lixo) arrumacao.lixo.add(item.id)
        Atalhos.guardarArrumacao(this, arrumacao, l)
        Toast.makeText(this, "${item.label} foi para a Reciclagem", Toast.LENGTH_SHORT).show()
        refreshNow(); renderChips(); renderGrid(); enviarArrumacao()
    }

    private fun recuperar(item: Atalhos.Item) {
        val l = lista ?: return
        arrumacao.lixo.remove(item.id)
        Atalhos.guardarArrumacao(this, arrumacao, l)
        val cat = l.categorias.firstOrNull { it.id == Atalhos.catDe(item, arrumacao) }?.titulo ?: ""
        Toast.makeText(this, "${item.label} voltou para $cat", Toast.LENGTH_SHORT).show()
        if (arrumacao.lixo.none { id -> l.itens.any { it.id == id } }) { catAtual = "__fav"; page = 0 }
        renderChips(); renderGrid(); enviarArrumacao()
    }

    /** Estrela acesa → entra nos Favoritos (no fim); apagada → sai. */
    private fun alternarFavorito(item: Atalhos.Item) {
        val l = lista ?: return
        val favs = Atalhos.idsFavoritos(l, arrumacao)
        val entra = !favs.contains(item.id)
        if (entra) favs.add(item.id) else favs.remove(item.id)
        Atalhos.guardarArrumacao(this, arrumacao, l)
        Toast.makeText(this, if (entra) "${item.label} nos favoritos" else "${item.label} fora dos favoritos", Toast.LENGTH_SHORT).show()
        renderGrid()
        enviarArrumacao()
    }

    private fun comecarArrastar(cell: View, item: Atalhos.Item) {
        dragOrdem = Atalhos.daCategoria(lista ?: return, arrumacao, catAtual).map { it.id }.toMutableList()
        cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        dragId = item.id
        if (!cell.startDragAndDrop(ClipData.newPlainText("atalho", item.id), View.DragShadowBuilder(cell), item.id, 0)) {
            dragId = null; dragOrdem = null; return
        }
        renderGrid()
    }

    /** Recebe o arrastar por cima da área dos cartões. */
    private fun onDrag(e: DragEvent): Boolean {
        val id = dragId
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return id != null
            DragEvent.ACTION_DRAG_LOCATION -> {
                if (id == null) return true
                val borda = dp(30)
                val dir = when { e.x < borda -> -1; e.x > pager.width - borda -> 1; else -> 0 }
                if (dir != bordaDir) {
                    main.removeCallbacks(virarPagina); bordaDir = dir
                    if (dir != 0) main.postDelayed(virarPagina, 550)
                }
                if (dir == 0) moverPara(e.x, e.y)
            }
            DragEvent.ACTION_DROP, DragEvent.ACTION_DRAG_ENDED -> if (id != null) acabarArrastar()
        }
        return true
    }

    /** Arrastar por cima das categorias: a categoria debaixo do dedo cresce; largar muda o cartão para lá. */
    private fun onDragChips(e: DragEvent): Boolean {
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return dragId != null
            DragEvent.ACTION_DRAG_LOCATION -> {
                val margem = dp(36)
                if (e.x < margem) chipScroll.smoothScrollBy(-dp(40), 0)
                else if (e.x > chipScroll.width - margem) chipScroll.smoothScrollBy(dp(40), 0)
                destacarChip(chipEm(e.x))
            }
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> destacarChip(null)
            DragEvent.ACTION_DROP -> { val c = chipEm(e.x); destacarChip(null); if (c != null) largarEmCategoria(c); return c != null }
        }
        return true
    }

    private fun chipEm(x: Float): String? {
        val s = IntArray(2); chipScroll.getLocationOnScreen(s)
        val c = IntArray(2)
        for (k in 0 until chips.childCount) {
            val v = chips.getChildAt(k)
            val id = v.tag as? String ?: continue
            v.getLocationOnScreen(c)
            val lx = x + s[0] - c[0]
            if (lx >= 0 && lx < v.width) return id
        }
        return null
    }

    private fun destacarChip(id: String?) {
        for (k in 0 until chips.childCount) {
            val v = chips.getChildAt(k)
            val on = id != null && v.tag == id && id != catAtual
            val alvo = if (on) 1.15f else 1f
            if (v.scaleX != alvo) v.animate().scaleX(alvo).scaleY(alvo).setDuration(90).start()
        }
    }

    /** Largar um cartão numa categoria de cima. */
    private fun largarEmCategoria(destino: String) {
        val id = dragId ?: return
        val l = lista ?: return
        val item = l.itens.firstOrNull { it.id == id } ?: return
        if (destino == catAtual) return
        val titulo = categoriasVisiveis().firstOrNull { it.id == destino }?.titulo ?: ""
        when (destino) {
            "__fav" -> {
                val favs = Atalhos.idsFavoritos(l, arrumacao)
                if (id !in favs) favs.add(id)
                Toast.makeText(this, "${item.label} nos favoritos", Toast.LENGTH_SHORT).show()
            }
            "__lixo" -> {
                if (id !in arrumacao.lixo) arrumacao.lixo.add(id)
                dragOrdem?.remove(id)
                Toast.makeText(this, "${item.label} foi para a Reciclagem", Toast.LENGTH_SHORT).show()
            }
            else -> {
                if (destino == item.cat) arrumacao.cats.remove(id) else arrumacao.cats[id] = destino
                arrumacao.ordem[destino]?.let { o -> o.remove(id); o.add(id) }
                if (catAtual != "__fav") dragOrdem?.remove(id)
                Toast.makeText(this, "${item.label} → $titulo", Toast.LENGTH_SHORT).show()
            }
        }
        haptic(chips)
        Atalhos.guardarArrumacao(this, arrumacao, l)
        renderChips()
    }

    /** Põe o cartão arrastado no lugar do cartão que está debaixo do dedo. */
    private fun moverPara(x: Float, y: Float) {
        val ordem = dragOrdem ?: return
        val id = dragId ?: return
        val pLoc = IntArray(2); pager.getLocationOnScreen(pLoc)
        val c = IntArray(2)
        for (k in 0 until grid.childCount) {
            val v = grid.getChildAt(k)
            val alvoId = v.tag as? String ?: continue
            v.getLocationOnScreen(c)
            val lx = x + pLoc[0] - c[0]; val ly = y + pLoc[1] - c[1]
            if (lx >= 0 && ly >= 0 && lx < v.width && ly < v.height) {
                if (alvoId == id) return
                val de = ordem.indexOf(id); val para = ordem.indexOf(alvoId)
                if (de < 0 || para < 0) return
                ordem.removeAt(de); ordem.add(para, id)
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                renderGrid()
                return
            }
        }
    }

    private fun acabarArrastar() {
        main.removeCallbacks(virarPagina); bordaDir = 0
        val l = lista
        val ordem = dragOrdem
        dragId = null; dragOrdem = null
        if (l != null && ordem != null) {
            if (catAtual == "__fav") {
                val favs = Atalhos.idsFavoritos(l, arrumacao)
                val resto = favs.filter { it !in ordem } // escondidos continuam no fim
                favs.clear(); favs.addAll(ordem + resto)
            } else {
                val resto = l.itens.filter { Atalhos.catDe(it, arrumacao) == catAtual && it.id !in ordem }.map { it.id }
                arrumacao.ordem[catAtual] = (ordem + resto).toMutableList()
            }
            Atalhos.guardarArrumacao(this, arrumacao, l)
            enviarArrumacao()
        }
        refreshNow()
        renderGrid()
    }

    /**
     * Envia as estrelas e a ordem para a TV — só quando o Cinema já está aberto na TV,
     * para não interromper o que estás a ver. Fica guardado e segue mais tarde.
     */
    private fun enviarArrumacao() {
        val prefs = getSharedPreferences("atalhos", MODE_PRIVATE)
        if (!prefs.getBoolean("arrumacaoPorEnviar", false)) return
        if (tv.state != LgTv.State.CONNECTED || nowAppId != LgTv.CINEMA_APP_ID) return
        val l = lista ?: return
        val j = Atalhos.paraJson(arrumacao, l)
        val op = org.json.JSONObject().put("op", "layout").put("favs", j.getJSONArray("favs")).put("order", j.getJSONObject("ordem")).put("lixo", j.getJSONArray("lixo")).put("cats", j.getJSONObject("cats"))
        tv.sendCinemaOps(org.json.JSONArray().put(op)) { ok, _ ->
            if (ok) prefs.edit().putBoolean("arrumacaoPorEnviar", false).apply()
        }
    }

    // ---------------- Modo rato e teclado ----------------

    private fun accentBg(radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Atalhos.hsl(45, 95, 60), Atalhos.hsl(25, 95, 52))).apply { cornerRadius = dp(radius).toFloat() }

    private fun buildMousePanel(): LinearLayout {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), dp(110)) }
        touchpad = Touchpad(this, { x, y -> tv.move(x, y) }, { tv.click() }, { tv.scroll(it) })
        panel.addView(touchpad, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        kbRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; setPadding(0, dp(14), 0, 0) }
        kbField = EditText(this).apply {
            hint = "Texto ou endereço (ex.: rtp.pt)"
            setHintTextColor(0x66F3F4F8)
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = rounded(0x66000000, 14, 2, Atalhos.hsl(45, 95, 60))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnEditorActionListener { _, _, _ -> sendEnter(); true }
        }
        kbField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher) return
                val now = s?.toString() ?: ""
                val common = now.commonPrefixWith(lastTyped).length
                val del = lastTyped.length - common
                if (del > 0) tv.deleteChars(del)
                val add = now.substring(common)
                if (add.isNotEmpty()) tv.insertText(add) { err -> if (err != null) textError(err) }
                lastTyped = now
                updateSendLabel()
            }
        })
        kbRow.addView(kbField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        kbRow.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        kbRow.addView(TextView(this).apply {
            sendLabel = this
            text = "Enviar ↵"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFF14121C.toInt())
            setPadding(dp(16), 0, dp(16), 0)
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), accentBg(14), null)
            setOnClickListener { haptic(it); sendEnter() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        panel.addView(kbRow)
        kbHint = text("As letras aparecem na TV à medida que escreves", 12f, 0x99F3F4F8.toInt()).apply { visibility = View.GONE; setPadding(0, dp(6), 0, 0) }
        panel.addView(kbHint)
        kbTip = text("Endereço (ex.: rtp.pt) → Abrir leva a TV diretamente ao site.\nTexto → aparece no campo selecionado na TV; Enviar confirma.", 13f, 0xBFF3F4F8.toInt()).apply {
            visibility = View.GONE
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(0x0DFFFFFF, 18, 1, 0x1AFFFFFF)
        }
        panel.addView(kbTip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(20) })
        return panel
    }

    private fun setMode(m: Int) {
        mode = m
        val atalhos = m == ATALHOS
        topRow.visibility = if (atalhos) View.VISIBLE else View.GONE
        pager.visibility = if (atalhos) View.VISIBLE else View.GONE
        mousePanel.visibility = if (atalhos) View.GONE else View.VISIBLE
        touchpad.visibility = if (m == TECLADO) View.GONE else View.VISIBLE
        touchpad.compact = m == AMBOS
        val kb = m == TECLADO || m == AMBOS
        kbRow.visibility = if (kb) View.VISIBLE else View.GONE
        kbRow.setPadding(0, if (m == TECLADO) 0 else dp(14), 0, 0)
        kbHint.visibility = if (kb) View.VISIBLE else View.GONE
        kbTip.visibility = if (m == TECLADO) View.VISIBLE else View.GONE
        dock.visibility = if (kb) View.GONE else View.VISIBLE
        mousePanel.setPadding(dp(20), 0, dp(20), if (kb) dp(12) else dp(110))
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (kb) {
            suppressWatcher = true; kbField.setText(""); suppressWatcher = false; lastTyped = ""
            kbField.requestFocus()
            kbField.post { imm.showSoftInput(kbField, InputMethodManager.SHOW_IMPLICIT) }
        } else {
            imm.hideSoftInputFromWindow(kbField.windowToken, 0)
            kbField.clearFocus()
        }
        for (i in 1..3) {
            val b = modeButtons[i] ?: continue
            val on = i == m
            b.background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), if (on) accentBg(12) else rounded(0x14FFFFFF, 12, 1, 0x2EFFFFFF), null)
            b.setColorFilter(if (on) 0xFF14121C.toInt() else Color.WHITE)
        }
        updateSendLabel()
    }

    /** Parece um endereço de site? (tem um ponto e não tem espaços) */
    private fun looksLikeUrl(t: String): Boolean {
        val s = t.trim()
        return s.isNotEmpty() && !s.contains(' ') && Regex("^(https?://)?[\\w-]+(\\.[\\w-]+)+([/?#].*)?$", RegexOption.IGNORE_CASE).matches(s)
    }

    private fun updateSendLabel() {
        if (!::kbField.isInitialized) return
        sendLabel?.text = if (looksLikeUrl(kbField.text.toString()) && !fieldFocused) "Abrir ↵" else "Enviar ↵"
    }

    private fun sendEnter() {
        val t = kbField.text.toString().trim()
        if (looksLikeUrl(t) && !fieldFocused) {
            // endereço: a TV abre-o diretamente, sem depender do campo da página
            val url = if (t.startsWith("http", true)) t else "https://$t"
            tv.openUrl(url)
            Toast.makeText(this, "A abrir $url na TV", Toast.LENGTH_SHORT).show()
        } else {
            tv.sendEnter { err -> if (err != null) { textError(err); tv.button("ENTER") } }
        }
        suppressWatcher = true; kbField.setText(""); suppressWatcher = false; lastTyped = ""
        updateSendLabel()
    }

    private fun textError(err: String) {
        main.post {
            val now = System.currentTimeMillis()
            if (now - lastTextError < 4000) return@post
            lastTextError = now
            Toast.makeText(this, "A TV não recebeu o texto ($err). Clica primeiro no campo da página com o touchpad.", Toast.LENGTH_LONG).show()
        }
    }

    // ---------------- Ações ----------------

    private fun abrir(item: Atalhos.Item) {
        if (tv.state != LgTv.State.CONNECTED) { Toast.makeText(this, "Liga-te primeiro à TV", Toast.LENGTH_SHORT).show(); showConnect(true); return }
        val app = Atalhos.resolverApp(item, instaladas)
        when {
            app != null -> tv.launch(app)
            item.url != null -> { tv.openUrl(item.url); forcedShortcuts = false; setMode(RATO) }
            else -> { Toast.makeText(this, "${item.label} não está instalada na TV", Toast.LENGTH_SHORT).show(); return }
        }
        statusText.text = "A abrir ${item.label}…"
        main.postDelayed({ refreshNow() }, 2500)
    }

    private fun power() {
        if (tv.state == LgTv.State.CONNECTED) { tv.turnOff(); Toast.makeText(this, "A desligar a TV", Toast.LENGTH_SHORT).show(); return }
        val mac = tv.mac
        if (mac.isEmpty()) {
            Toast.makeText(this, "Liga-te uma vez com a TV ligada; depois o telemóvel já a consegue ligar.", Toast.LENGTH_LONG).show()
            return
        }
        statusText.text = "A ligar a TV…"
        wakingUntil = System.currentTimeMillis() + 25_000
        io.execute { Net.wake(mac) }
        main.postDelayed({ if (tv.ip.isNotEmpty()) tv.connect(tv.ip) }, 3000)
    }

    private fun discover() {
        statusText.text = "A procurar a TV na rede…"
        io.execute {
            val found = Net.discover(this)
            main.post {
                if (found.isEmpty()) statusText.text = "Não encontrei a TV. Escreve o IP."
                else { ipField.setText(found.first()); tv.connect(found.first()) }
            }
        }
    }

    // ---------------- Peças pequenas ----------------

    private fun text(s: String, size: Float, color: Int) = TextView(this).apply { text = s; textSize = size; setTextColor(color) }

    private fun rounded(color: Int, radius: Int, stroke: Int, strokeColor: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke > 0) setStroke(dp(stroke), strokeColor)
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun haptic(v: View) = v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    private fun pill(label: String, accent: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(if (accent) 0xFF14121C.toInt() else Color.WHITE)
        val bg = if (accent) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Atalhos.hsl(45, 95, 60), Atalhos.hsl(25, 95, 52))).apply { cornerRadius = dp(14).toFloat() }
                 else rounded(0x14FFFFFF, 14, 1, 0x33FFFFFF)
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null)
        setOnClickListener { haptic(it); onClick() }
    }
}
