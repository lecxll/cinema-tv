package pt.cinema.remote

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity(), LgTv.Listener {

    private lateinit var tv: LgTv
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(4)
    private val iconCache = HashMap<String, Bitmap>()

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var connectPanel: LinearLayout
    private lateinit var ipField: EditText
    private lateinit var controls: LinearLayout
    private lateinit var dpad: DPadView
    private lateinit var touchpad: TouchpadView
    private lateinit var modeArrows: TextView
    private lateinit var modeTouch: TextView
    private lateinit var volumeText: TextView
    private lateinit var appsGrid: GridLayout
    private lateinit var typeField: EditText
    private var lastTyped = ""
    private var suppressWatcher = false
    private var wakingUntil = 0L
    private lateinit var shortcuts: Shortcuts
    private lateinit var scUrl: EditText
    private lateinit var scName: EditText
    private lateinit var scChips: LinearLayout
    private lateinit var scSent: LinearLayout
    private var scCat = "streaming"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        tv = LgTv(this, this)
        shortcuts = Shortcuts(this)
        setContentView(buildUi())
        ipField.setText(tv.ip)
        showControls(false)
    }

    override fun onStart() {
        super.onStart()
        if (tv.ip.isNotEmpty() && tv.state != LgTv.State.CONNECTED) tv.connect(tv.ip)
    }

    override fun onStop() {
        super.onStop()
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

    // ---------------- Listener da TV ----------------

    override fun onState(state: LgTv.State, message: String) { main.post {
        statusText.text = message
        val color = when (state) {
            LgTv.State.CONNECTED -> 0xFF4CAF50.toInt()
            LgTv.State.CONNECTING, LgTv.State.PROMPT -> GOLD
            else -> 0xFF8A3A3A.toInt()
        }
        (statusDot.background as GradientDrawable).setColor(color)
        when (state) {
            LgTv.State.CONNECTED -> {
                showControls(true)
                wakingUntil = 0
            }
            LgTv.State.ERROR, LgTv.State.DISCONNECTED -> {
                if (System.currentTimeMillis() < wakingUntil) {
                    statusText.text = "A ligar a TV…"
                    main.postDelayed({ if (tv.state != LgTv.State.CONNECTED) tv.connect(tv.ip) }, 2500)
                } else if (state == LgTv.State.ERROR) {
                    showControls(false)
                }
            }
            else -> {}
        }
    } }

    override fun onApps(apps: List<LgTv.AppInfo>) { main.post { renderApps(apps) } }

    override fun onVolume(volume: Int, muted: Boolean) {
        main.post { volumeText.text = if (muted) "Sem som" else "Volume $volume" }
    }

    override fun onMac(mac: String) {}

    // ---------------- Interface ----------------

    private fun buildUi(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(BG); isFillViewport = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(40))
        }
        scroll.addView(root)

        // Cabeçalho
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val brandCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandCol.addView(text("CINEMA", 20f, TEXT).apply { letterSpacing = 0.45f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        val statusRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0) }
        statusDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF8A3A3A.toInt()) }
        }
        statusRow.addView(statusDot, LinearLayout.LayoutParams(dp(8), dp(8)))
        statusText = text("Desligado", 13f, MUTED).apply { setPadding(dp(8), 0, 0, 0) }
        statusRow.addView(statusText)
        statusRow.setOnClickListener { showControls(controls.visibility != View.VISIBLE) }
        brandCol.addView(statusRow)
        header.addView(brandCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(roundButton("⏻", 56, GOLD) { power() })
        root.addView(header)

        // Painel de ligação
        connectPanel = card().apply { orientation = LinearLayout.VERTICAL }
        connectPanel.addView(text("Ligar à TV", 16f, TEXT))
        connectPanel.addView(text("O telemóvel e a TV têm de estar na mesma rede. Na primeira vez, aceita o pedido que aparece na TV.", 13f, MUTED).apply { setPadding(0, dp(6), 0, dp(12)) })
        ipField = EditText(this).apply {
            hint = "Endereço IP da TV (ex.: 192.168.1.50)"
            setHintTextColor(0x66F2EFE9)
            setTextColor(TEXT)
            inputType = InputType.TYPE_CLASS_PHONE
            background = rounded(SURFACE_2, 12, 1, LINE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        connectPanel.addView(ipField)
        val cRow = LinearLayout(this).apply { setPadding(0, dp(12), 0, 0) }
        cRow.addView(pill("Procurar TV") { discover() }, weight())
        cRow.addView(space(10))
        cRow.addView(pill("Ligar", accent = true) { tv.connect(ipField.text.toString()) }, weight())
        connectPanel.addView(cRow)
        root.addView(connectPanel, topMargin(20))

        // Controlos
        controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(controls)

        // Seletor setas / touchpad
        val modeRow = LinearLayout(this).apply { background = rounded(SURFACE, 30, 1, LINE); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        modeArrows = segment("Setas") { setMode(false) }
        modeTouch = segment("Touchpad") { setMode(true) }
        modeRow.addView(modeArrows, weight())
        modeRow.addView(modeTouch, weight())
        controls.addView(modeRow, topMargin(22))

        val padHolder = FrameLayout(this)
        dpad = DPadView(this) { tv.button(it) }
        touchpad = TouchpadView(this, { x, y -> tv.move(x, y) }, { tv.click() }, { tv.scroll(it) })
        padHolder.addView(dpad)
        padHolder.addView(touchpad)
        controls.addView(padHolder, topMargin(18))
        setMode(false)

        // Navegação
        controls.addView(buttonRow(
            "↩  Voltar" to { tv.button("BACK") },
            "⌂  Início" to { tv.button("HOME") },
            "★  Cinema" to { tv.launch("pt.cinema.home") },
        ), topMargin(18))
        controls.addView(buttonRow(
            "⚙  Definições" to { tv.button("MENU") },
            "ⓘ  Info" to { tv.button("INFO") },
            "✕  Sair" to { tv.button("EXIT") },
        ), topMargin(10))

        // Volume e canais
        val volCard = card().apply { orientation = LinearLayout.VERTICAL }
        volumeText = text("Volume —", 13f, MUTED).apply { letterSpacing = 0.1f }
        volCard.addView(volumeText)
        val volRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        volRow.addView(repeatButton("－") { tv.volumeDown() }, weight())
        volRow.addView(space(8))
        volRow.addView(pill("🔇") { tv.toggleMute() }, weight())
        volRow.addView(space(8))
        volRow.addView(repeatButton("＋") { tv.volumeUp() }, weight())
        volRow.addView(space(18))
        volRow.addView(pill("CH ▼") { tv.channelDown() }, weight())
        volRow.addView(space(8))
        volRow.addView(pill("CH ▲") { tv.channelUp() }, weight())
        volCard.addView(volRow)
        controls.addView(volCard, topMargin(18))

        // Multimédia
        controls.addView(buttonRow(
            "⏪" to { tv.button("REWIND") },
            "▶" to { tv.button("PLAY") },
            "⏸" to { tv.button("PAUSE") },
            "⏩" to { tv.button("FASTFORWARD") },
        ), topMargin(10))

        // Teclas coloridas
        val colors = LinearLayout(this)
        listOf("RED" to 0xFFC0392B.toInt(), "GREEN" to 0xFF2E8B57.toInt(), "YELLOW" to 0xFFD4A017.toInt(), "BLUE" to 0xFF2F5FD0.toInt())
            .forEachIndexed { i, (name, color) ->
                if (i > 0) colors.addView(space(8))
                val b = View(this).apply {
                    background = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), rounded(color, 10, 0, 0), null)
                    setOnClickListener { haptic(it); tv.button(name) }
                }
                colors.addView(b, LinearLayout.LayoutParams(0, dp(14), 1f))
            }
        controls.addView(colors, topMargin(14))

        // Escrever na TV
        val typeCard = card().apply { orientation = LinearLayout.VERTICAL }
        typeCard.addView(text("Escrever na TV", 13f, MUTED).apply { letterSpacing = 0.1f })
        typeField = EditText(this).apply {
            hint = "Abre uma pesquisa na TV e escreve aqui"
            setHintTextColor(0x66F2EFE9)
            setTextColor(TEXT)
            background = rounded(SURFACE_2, 12, 1, LINE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT
            setOnEditorActionListener { _, _, _ ->
                tv.sendEnter()
                suppressWatcher = true
                setText("")
                suppressWatcher = false
                lastTyped = ""
                true
            }
        }
        typeField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher) return
                val now = s?.toString() ?: ""
                val common = now.commonPrefixWith(lastTyped).length
                val toDelete = lastTyped.length - common
                if (toDelete > 0) tv.deleteChars(toDelete)
                val toAdd = now.substring(common)
                if (toAdd.isNotEmpty()) tv.insertText(toAdd)
                lastTyped = now
            }
        })
        typeCard.addView(typeField, topMargin(10))
        controls.addView(typeCard, topMargin(18))

        // Atalhos do Cinema (adicionar sites/apps à interface da TV)
        controls.addView(buildShortcutsCard(), topMargin(18))

        // Apps
        val appsHeader = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        appsHeader.addView(text("APPS DA TV", 13f, MUTED).apply { letterSpacing = 0.3f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        appsHeader.addView(text("Mantém premido: pôr no Cinema", 11f, 0x59F2EFE9))
        controls.addView(appsHeader, topMargin(26))
        appsGrid = GridLayout(this).apply { columnCount = 4 }
        controls.addView(appsGrid, topMargin(12))

        return scroll
    }

    private fun showControls(connected: Boolean) {
        controls.visibility = if (connected) View.VISIBLE else View.GONE
        connectPanel.visibility = if (connected) View.GONE else View.VISIBLE
    }

    private fun setMode(touch: Boolean) {
        dpad.visibility = if (touch) View.GONE else View.VISIBLE
        touchpad.visibility = if (touch) View.VISIBLE else View.GONE
        styleSegment(modeArrows, !touch)
        styleSegment(modeTouch, touch)
    }

    private fun renderApps(apps: List<LgTv.AppInfo>) {
        appsGrid.removeAllViews()
        val cellW = (resources.displayMetrics.widthPixels - dp(40)) / 4
        for (app in apps) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(8), dp(4), dp(8))
                background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, rounded(Color.WHITE, 14, 0, 0))
                setOnClickListener { haptic(it); tv.launch(app.id) }
                setOnLongClickListener { appMenu(app); true }
            }
            val icon = ImageView(this).apply {
                background = rounded(SURFACE_2, 14, 1, LINE)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
            }
            val letter = text(app.title.take(1).uppercase(), 20f, GOLD).apply { gravity = Gravity.CENTER }
            val iconBox = FrameLayout(this)
            iconBox.addView(icon, FrameLayout.LayoutParams(dp(56), dp(56)))
            iconBox.addView(letter, FrameLayout.LayoutParams(dp(56), dp(56)))
            cell.addView(iconBox, LinearLayout.LayoutParams(dp(56), dp(56)))
            cell.addView(text(app.title, 11f, TEXT).apply {
                maxLines = 1; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0)
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            appsGrid.addView(cell, GridLayout.LayoutParams().apply { width = cellW })
            app.icon?.let { loadIcon(it, icon, letter) }
        }
    }

    private fun loadIcon(url: String, into: ImageView, letter: TextView) {
        iconCache[url]?.let { into.setImageBitmap(it); letter.visibility = View.GONE; return }
        io.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 3000
                conn.readTimeout = 4000
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) main.post {
                    iconCache[url] = bmp
                    into.setImageBitmap(bmp)
                    letter.visibility = View.GONE
                }
            } catch (_: Exception) {
            }
        }
    }

    // ---------------- Atalhos do Cinema ----------------

    private fun buildShortcutsCard(): View {
        val card = card().apply { orientation = LinearLayout.VERTICAL }
        card.addView(text("ATALHOS DO CINEMA", 13f, MUTED).apply { letterSpacing = 0.1f })
        card.addView(text("Cola o endereço de um site novo e ele aparece na TV, na categoria escolhida.", 12f, MUTED).apply { setPadding(0, dp(4), 0, dp(10)) })
        scUrl = field("Endereço (ex.: filmin.pt)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        scName = field("Nome no cartão (opcional)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        scUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val u = Shortcuts.normalizeUrl(s?.toString() ?: "")
                scName.hint = if (u != null) "Nome: " + Shortcuts.suggestName(u) else "Nome no cartão (opcional)"
            }
        })
        card.addView(scUrl)
        card.addView(scName, topMargin(8))
        card.addView(text("Categoria", 12f, MUTED).apply { setPadding(0, dp(12), 0, dp(6)) })
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        scChips = LinearLayout(this)
        scroll.addView(scChips)
        card.addView(scroll)
        renderChips()
        card.addView(pill("Enviar para a TV", accent = true) { sendUrlShortcut() }, topMargin(14))
        scSent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(scSent, topMargin(10))
        renderSent()
        return card
    }

    private fun field(hintText: String, type: Int) = EditText(this).apply {
        hint = hintText
        setHintTextColor(0x66F2EFE9)
        setTextColor(TEXT)
        inputType = type
        background = rounded(SURFACE_2, 12, 1, LINE)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun renderChips() {
        scChips.removeAllViews()
        shortcuts.categories.forEachIndexed { i, (id, title) ->
            if (i > 0) scChips.addView(space(8))
            val on = id == scCat
            scChips.addView(TextView(this).apply {
                text = title
                textSize = 13f
                setTextColor(if (on) Color.BLACK else TEXT)
                background = if (on) rounded(GOLD, 18, 0, 0) else rounded(SURFACE_2, 18, 1, LINE)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { haptic(it); scCat = id; renderChips() }
            })
        }
        scChips.addView(space(8))
        val custom = shortcuts.categories.none { it.first == scCat }
        scChips.addView(TextView(this).apply {
            text = if (custom) scCat else "+ Nova"
            textSize = 13f
            setTextColor(if (custom) Color.BLACK else MUTED)
            background = if (custom) rounded(GOLD, 18, 0, 0) else rounded(SURFACE_2, 18, 1, LINE)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { askNewCategory { scCat = it; renderChips() } }
        })
    }

    private fun askNewCategory(done: (String) -> Unit) {
        val input = EditText(this).apply { hint = "Nome da categoria"; setPadding(dp(20), dp(16), dp(20), dp(16)) }
        AlertDialog.Builder(this)
            .setTitle("Nova categoria")
            .setView(input)
            .setPositiveButton("OK") { _, _ -> val t = input.text.toString().trim(); if (t.isNotEmpty()) done(t) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun renderSent() {
        scSent.removeAllViews()
        val list = shortcuts.all()
        if (list.isEmpty()) return
        scSent.addView(text("Enviados deste telemóvel", 12f, MUTED).apply { setPadding(0, dp(4), 0, dp(6)) })
        list.forEach { s ->
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(text(s.label, 15f, TEXT))
            col.addView(text((shortcuts.categories.firstOrNull { it.first == s.cat }?.second ?: s.cat) + " · " + (s.url ?: s.appId ?: ""), 11f, MUTED).apply { maxLines = 1 })
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "Remover"
                textSize = 13f
                setTextColor(0xFFFFB0B0.toInt())
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener {
                    haptic(it)
                    sendOps(shortcuts.remove(s.remoteId), "${s.label} removido da TV")
                    renderSent()
                }
            })
            scSent.addView(row)
        }
    }

    private fun sendUrlShortcut() {
        val url = Shortcuts.normalizeUrl(scUrl.text.toString())
        if (url == null) { Toast.makeText(this, "Endereço inválido", Toast.LENGTH_SHORT).show(); return }
        val name = scName.text.toString().trim().ifEmpty { Shortcuts.suggestName(url) }
        sendOps(shortcuts.add(name, scCat, url, null), "$name enviado para a TV")
        scUrl.setText(""); scName.setText("")
        renderSent()
    }

    private fun sendOps(ops: org.json.JSONArray, okMessage: String) {
        if (tv.state != LgTv.State.CONNECTED) {
            Toast.makeText(this, "Liga-te primeiro à TV", Toast.LENGTH_SHORT).show()
            return
        }
        tv.sendCinemaOps(ops) { ok, err ->
            main.post {
                Toast.makeText(this, if (ok) okMessage else "A TV não aceitou: ${err ?: "erro"} (a app Cinema está instalada?)", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun appMenu(app: LgTv.AppInfo) {
        AlertDialog.Builder(this)
            .setTitle(app.title)
            .setItems(arrayOf("Pôr no Cinema…", "Copiar ID (${app.id})")) { _, which ->
                if (which == 0) {
                    val titles = shortcuts.categories.map { it.second }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Em que categoria?")
                        .setItems(titles) { _, i ->
                            sendOps(shortcuts.add(app.title, shortcuts.categories[i].first, null, app.id), "${app.title} enviado para a TV")
                            renderSent()
                        }
                        .show()
                } else {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("app id", app.id))
                    Toast.makeText(this, "ID copiado", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    // ---------------- Ações ----------------

    private fun power() {
        if (tv.state == LgTv.State.CONNECTED) {
            tv.turnOff()
            Toast.makeText(this, "A desligar a TV", Toast.LENGTH_SHORT).show()
            return
        }
        val mac = tv.mac
        if (mac.isEmpty()) {
            Toast.makeText(this, "Liga-te à TV uma vez com ela ligada para o telemóvel aprender a ligá-la.", Toast.LENGTH_LONG).show()
            return
        }
        statusText.text = "A ligar a TV…"
        wakingUntil = System.currentTimeMillis() + 25_000
        io.execute { Net.wake(mac) }
        main.postDelayed({ if (tv.ip.isNotEmpty()) tv.connect(tv.ip) }, 3000)
    }

    private fun discover() {
        statusText.text = "A procurar TVs na rede…"
        io.execute {
            val found = Net.discover(this)
            main.post {
                if (found.isEmpty()) {
                    statusText.text = "Nenhuma TV encontrada. Escreve o IP manualmente."
                } else {
                    ipField.setText(found.first())
                    statusText.text = if (found.size == 1) "TV encontrada: ${found.first()}" else "Encontradas: ${found.joinToString(", ")}"
                    tv.connect(found.first())
                }
            }
        }
    }

    // ---------------- Pequenas peças de interface ----------------

    private fun text(s: String, size: Float, color: Int) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
    }

    private fun rounded(color: Int, radius: Int, stroke: Int, strokeColor: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke > 0) setStroke(dp(stroke), strokeColor)
    }

    private fun card() = LinearLayout(this).apply {
        background = rounded(SURFACE, 18, 1, LINE)
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }

    private fun weight() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun topMargin(m: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(m) }

    private fun space(w: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(w), 1) }

    private fun haptic(v: View) = v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    private fun pill(label: String, accent: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(if (accent) Color.BLACK else TEXT)
        val bg = if (accent) rounded(GOLD, 14, 0, 0) else rounded(SURFACE_2, 14, 1, LINE)
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null)
        setPadding(dp(8), dp(14), dp(8), dp(14))
        setOnClickListener { haptic(it); onClick() }
    }

    /** Botão que repete a ação enquanto estiver premido (ex.: volume). */
    private fun repeatButton(label: String, action: () -> Unit) = pill(label) {}.apply {
        setOnClickListener(null)
        val repeater = object : Runnable {
            override fun run() { action(); main.postDelayed(this, 160) }
        }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; haptic(v); action(); main.postDelayed(repeater, 450) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; main.removeCallbacks(repeater) }
            }
            true
        }
    }

    private fun buttonRow(vararg items: Pair<String, () -> Unit>) = LinearLayout(this).apply {
        items.forEachIndexed { i, (label, action) ->
            if (i > 0) addView(space(8))
            addView(pill(label, onClick = action), weight())
        }
    }

    private fun roundButton(label: String, size: Int, color: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(color)
        background = RippleDrawable(
            ColorStateList.valueOf(0x33C9A96E),
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(SURFACE); setStroke(dp(1), color) },
            null,
        )
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        setOnClickListener { haptic(it); onClick() }
    }

    private fun segment(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(0, dp(10), 0, dp(10))
        setOnClickListener { haptic(it); onClick() }
    }

    private fun styleSegment(v: TextView, active: Boolean) {
        v.background = if (active) rounded(SURFACE_2, 26, 1, GOLD) else null
        v.setTextColor(if (active) GOLD else MUTED)
    }
}
