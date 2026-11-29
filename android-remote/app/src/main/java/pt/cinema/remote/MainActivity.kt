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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Cinema Remote: um só ecrã com os atalhos da TV (as mesmas categorias e cores)
 * e, em baixo, o volume e o botão sem som.
 */
class MainActivity : Activity(), LgTv.Listener {

    companion object { const val BROWSER = "com.webos.app.browser" }

    private lateinit var tv: LgTv
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(3)

    private var lista: Atalhos.Lista? = null
    private var instaladas: List<LgTv.AppInfo>? = null
    private var catAtual = "__fav"

    private lateinit var root: FrameLayout
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var chips: LinearLayout
    private lateinit var grid: GridLayout
    private lateinit var gridScroll: ScrollView
    private lateinit var connectPanel: LinearLayout
    private lateinit var ipField: EditText
    private lateinit var volText: TextView
    private lateinit var muteBtn: View
    private var wakingUntil = 0L
    private var nowAppId: String? = null

    // Modo rato: aparece sozinho quando a TV está no browser
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var mouseBar: LinearLayout
    private lateinit var mousePanel: LinearLayout
    private lateinit var touchpad: Touchpad
    private lateinit var kbRow: LinearLayout
    private lateinit var kbField: EditText
    private lateinit var kbButton: TextView
    private lateinit var dock: View
    private var mouseMode = false
    private var keyboardOpen = false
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
            if (focused && tv.state == LgTv.State.CONNECTED) {
                if (!mouseMode) { forcedShortcuts = false; setMouseMode(true) }
                if (!keyboardOpen) openKeyboard()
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
                if (tv.state == LgTv.State.CONNECTED) {
                    val noBrowser = id == BROWSER
                    val nome = instaladas?.firstOrNull { it.id == id }?.title
                    statusText.text = when {
                        noBrowser -> "TV no browser"
                        nome != null -> "Ligado · a ver $nome"
                        else -> "Ligado à TV"
                    }
                    if (mudou) {
                        if (!keyboardOpen) setMouseMode(noBrowser && !forcedShortcuts)
                        renderChips()
                    }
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
        titles.addView(text("Cinema", 22f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD })
        val st = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
        statusDot = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE05A5A.toInt()) } }
        st.addView(statusDot, LinearLayout.LayoutParams(dp(8), dp(8)))
        statusText = text("Desligado", 12f, 0xBFF3F4F8.toInt()).apply { setPadding(dp(7), 0, 0, 0) }
        st.addView(statusText)
        st.setOnClickListener { showConnect(connectPanel.visibility != View.VISIBLE) }
        titles.addView(st)
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(powerButton())
        col.addView(header)

        // Categorias (mais espaço por cima e por baixo)
        val topRow = FrameLayout(this)
        chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(20), 0, dp(20), 0) }
        chips = LinearLayout(this)
        chipScroll.addView(chips)
        topRow.addView(chipScroll)
        mouseBar = buildMouseBar()
        topRow.addView(mouseBar)
        col.addView(topRow, lp(top = 30))

        // Atalhos
        gridScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(20), 0, dp(20), dp(120)) }
        grid = GridLayout(this).apply { columnCount = 2 }
        gridScroll.addView(grid)
        val body = FrameLayout(this)
        body.addView(gridScroll)
        mousePanel = buildMousePanel()
        body.addView(mousePanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        connectPanel = buildConnect()
        body.addView(connectPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(20), 0, dp(20), 0) })
        col.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(42) })

        // Barra do som (fixa em baixo)
        dock = buildDock()
        root.addView(dock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(14)) })
        setMouseMode(false)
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
        gridScroll.alpha = if (show) 0.25f else 1f
    }

    private fun categoriasVisiveis(): List<Atalhos.Categoria> {
        val l = lista ?: return emptyList()
        return listOf(Atalhos.Categoria("__fav", "★ Favoritos")) + l.categorias
    }

    private fun renderChips() {
        chips.removeAllViews()
        if (nowAppId == BROWSER) {
            chips.addView(TextView(this).apply {
                text = "➤ Rato"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF14121C.toInt())
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = accentBg(20)
                setOnClickListener { haptic(it); forcedShortcuts = false; setMouseMode(true) }
            })
            chips.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        }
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
                setOnClickListener { haptic(it); catAtual = c.id; renderChips(); renderGrid(); gridScroll.scrollTo(0, 0) }
            }
            chips.addView(chip)
        }
    }

    private fun itensDaCategoria(): List<Atalhos.Item> {
        val l = lista ?: return emptyList()
        return if (catAtual == "__fav") l.itens.filter { it.fav && !it.hidden }
        else l.itens.filter { it.cat == catAtual && !it.hidden }
    }

    private fun renderGrid() {
        grid.removeAllViews()
        val itens = itensDaCategoria()
        val w = (resources.displayMetrics.widthPixels - dp(40) - dp(12)) / 2
        if (itens.isEmpty()) {
            grid.addView(text("Sem atalhos nesta categoria.", 14f, 0x99F3F4F8.toInt()).apply { setPadding(0, dp(20), 0, 0) },
                GridLayout.LayoutParams().apply { columnSpec = GridLayout.spec(0, 2) })
            return
        }
        itens.forEachIndexed { i, item ->
            val h = Atalhos.wrap(Atalhos.tileHue(i) + item.hueShift * 30)
            val ink = Atalhos.tinta(h)
            val app = Atalhos.resolverApp(item, instaladas)
            val disponivel = app != null || item.url != null
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF),
                    GradientDrawable(GradientDrawable.Orientation.TL_BR, Atalhos.gradiente(h)).apply {
                        cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x24FFFFFF)
                    }, null)
                alpha = if (disponivel) 1f else 0.45f
                setOnClickListener { haptic(it); abrir(item) }
            }
            val chip = TextView(this).apply {
                text = Atalhos.iniciais(item.label)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(ink)
                background = rounded(0x33FFFFFF, 10, 1, 0x4DFFFFFF)
            }
            tile.addView(chip, LinearLayout.LayoutParams(dp(34), dp(34)))
            tile.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
            tile.addView(text(item.label, 17f, ink).apply { typeface = Typeface.DEFAULT_BOLD; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            grid.addView(tile, GridLayout.LayoutParams().apply {
                width = w; height = dp(96)
                setMargins(if (i % 2 == 0) 0 else dp(12), if (i < 2) 0 else dp(12), 0, 0)
            })
        }
    }

    // ---------------- Modo rato e teclado ----------------

    private fun accentBg(radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Atalhos.hsl(45, 95, 60), Atalhos.hsl(25, 95, 52))).apply { cornerRadius = dp(radius).toFloat() }

    private fun buildMouseBar(): LinearLayout {
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
        bar.addView(TextView(this).apply {
            text = "➤  Modo rato"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF14121C.toInt())
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = accentBg(20)
        })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        kbButton = smallPill("Teclado") { toggleKeyboard() }
        bar.addView(kbButton)
        bar.addView(View(this), LinearLayout.LayoutParams(dp(8), 1))
        bar.addView(smallPill("Atalhos") { forcedShortcuts = true; closeKeyboard(); setMouseMode(false) })
        return bar
    }

    private fun smallPill(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(Color.WHITE)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(0x14FFFFFF, 20, 1, 0x2EFFFFFF), null)
        setOnClickListener { haptic(it); onClick() }
    }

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
        panel.addView(text("As letras aparecem na TV à medida que escreves", 12f, 0x99F3F4F8.toInt()).apply { tag = "kbhint"; visibility = View.GONE; setPadding(0, dp(6), 0, 0) })
        return panel
    }

    private fun setMouseMode(on: Boolean) {
        mouseMode = on
        mousePanel.visibility = if (on) View.VISIBLE else View.GONE
        mouseBar.visibility = if (on) View.VISIBLE else View.GONE
        chipScroll.visibility = if (on) View.INVISIBLE else View.VISIBLE
        gridScroll.visibility = if (on) View.GONE else View.VISIBLE
        if (!on) closeKeyboard()
    }

    private fun toggleKeyboard() { if (keyboardOpen) closeKeyboard() else openKeyboard() }

    private fun openKeyboard() {
        keyboardOpen = true
        kbRow.visibility = View.VISIBLE
        mousePanel.findViewWithTag<View>("kbhint")?.visibility = View.VISIBLE
        touchpad.compact = true
        dock.visibility = View.GONE
        mousePanel.setPadding(dp(20), 0, dp(20), dp(12))
        kbButton.text = "Fechar teclado"
        suppressWatcher = true; kbField.setText(""); suppressWatcher = false; lastTyped = ""
        kbField.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(kbField, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeKeyboard() {
        if (!::kbRow.isInitialized) return
        keyboardOpen = false
        kbRow.visibility = View.GONE
        mousePanel.findViewWithTag<View>("kbhint")?.visibility = View.GONE
        touchpad.compact = false
        dock.visibility = View.VISIBLE
        mousePanel.setPadding(dp(20), 0, dp(20), dp(110))
        kbButton.text = "Teclado"
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(kbField.windowToken, 0)
        kbField.clearFocus()
    }

    /** Parece um endereço de site? (tem um ponto e não tem espaços) */
    private fun looksLikeUrl(t: String): Boolean {
        val s = t.trim()
        return s.isNotEmpty() && !s.contains(' ') && Regex("^(https?://)?[\\w-]+(\\.[\\w-]+)+([/?#].*)?$", RegexOption.IGNORE_CASE).matches(s)
    }

    private fun updateSendLabel() {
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
            item.url != null -> { tv.openUrl(item.url); forcedShortcuts = false; setMouseMode(true) }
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
