package id.ciro.code

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

private val BG = Color.parseColor("#0d1117")
private val PANEL = Color.parseColor("#151b26")
private val TEXT = Color.parseColor("#e6edf3")
private val MUTED = Color.parseColor("#8b98ad")
private val CARD = Color.parseColor("#1a2231")
private val BLUE = Color.parseColor("#58a6ff")
private val GREEN = Color.parseColor("#2ea043")

private const val GIT = "git -c safe.directory='*'"
private fun paint(pattern: String, color: String) = Regex(pattern) to Color.parseColor(color)
private val STRINGS = paint("\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'|`[^`]*`", "#a5d6ff")
private val NUMBERS = paint("#[0-9a-fA-F]{3,8}\\b|\\b\\d+(\\.\\d+)?(px|em|rem|%|vh|vw|s|ms)?", "#ffa657")
private val SLASH = paint("(?m)(?<![:\"'])//.*$|/\\*[\\s\\S]*?\\*/", "#8b98ad")
private val HASH = paint("(?m)(^|\\s)#.*$", "#8b98ad")
private val CODE = paint("\\b(fun|val|var|class|data|enum|function|const|let|return|if|else|elif|fi|then|for|while|do|done|import|from|package|private|public|def|new|try|catch|async|await|export|echo|true|false|null|None|True|False)\\b", "#ff7b72")
private val CALLS = paint("\\b[A-Za-z_]\\w*(?=\\()", "#d2a8ff")
private val CSS = listOf(paint("[.#][A-Za-z_][\\w-]*(?=[^;{}]*\\{)", "#7ee787"), paint("(--)?[a-zA-Z-]+(?=\\s*:)", "#79c0ff"), NUMBERS, STRINGS, paint("/\\*[\\s\\S]*?\\*/", "#8b98ad"))

private fun rules(ext: String) = when (ext) {
    "json" -> listOf(NUMBERS, paint("\\b(true|false|null)\\b", "#ff7b72"), STRINGS, paint("\"(\\\\.|[^\"\\\\\\n])*\"(?=\\s*:)", "#79c0ff"))
    "css" -> CSS
    "html", "htm", "xml", "svg" -> CSS + listOf(paint("</?[A-Za-z][\\w:-]*|/?>|<!DOCTYPE", "#7ee787"),
        paint("\\b[\\w-]+(?==[\"'])", "#79c0ff"), paint("<!--[\\s\\S]*?-->", "#8b98ad"))
    "py", "sh", "yml", "yaml", "toml" -> listOf(CODE, CALLS, NUMBERS, STRINGS, HASH)
    "md", "txt" -> listOf(paint("(?m)^#+ .*$", "#79c0ff"), paint("`[^`]*`", "#a5d6ff"))
    else -> listOf(CODE, CALLS, NUMBERS, STRINGS, SLASH)
}

private class CodeEditor(context: android.content.Context) : EditText(context) {
    var onCursor: (() -> Unit)? = null
    var errorLine = 0
        set(value) { field = value; invalidate() }
    private val numbers = android.graphics.Paint(1).apply { color = Color.parseColor("#3d4a61"); textAlign = android.graphics.Paint.Align.RIGHT }
    private val gutter = (44 * resources.displayMetrics.density).toInt()
    init { setPadding(gutter, 12, 12, 12) }
    override fun onSelectionChanged(a: Int, b: Int) { super.onSelectionChanged(a, b); onCursor?.invoke() }
    override fun onDraw(canvas: android.graphics.Canvas) {
        numbers.textSize = textSize * 0.9f; numbers.typeface = typeface
        for (i in 0 until lineCount) canvas.drawText("${i + 1}", scrollX + gutter * 0.75f, getLineBounds(i, null).toFloat(), numbers)
        if (errorLine in 1..lineCount) {
            val top = getLineBounds(errorLine - 1, null) - (lineHeight * 0.8f)
            canvas.drawRect(scrollX.toFloat(), top, (scrollX + width).toFloat(), top + lineHeight, android.graphics.Paint().apply { color = 0x55ff4444 })
        }
        super.onDraw(canvas)
    }
}

class MainActivity : Activity() {
    private val root by lazy { File(filesDir, "workspace").apply { mkdirs() } }
    private val prefs by lazy { getSharedPreferences("router", MODE_PRIVATE) }
    private lateinit var dir: File
    private var file: File? = null

    private lateinit var fileList: LinearLayout
    private lateinit var editor: EditText
    private lateinit var ubuntu: UbuntuPane
    private lateinit var nav: LinearLayout
    private lateinit var cursor: TextView
    private lateinit var chat: TextView
    private lateinit var pages: List<View>
    private val tabs = mutableListOf<TextView>()
    private lateinit var heading: TextView
    private val history = JSONArray()
    private var lastReply = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val log = File(filesDir, "crash.txt")
        if (log.exists()) return report(log)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            log.writeText(e.stackTraceToString())
            previous?.uncaughtException(t, e)
        }
        try { build() } catch (e: Throwable) { log.writeText(e.stackTraceToString()); report(log) }
    }

    private fun report(log: File) {
        val info = "Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}\n${log.readText().take(6000)}"
        setContentView(scroll(column(
            button("Coba buka lagi") { log.delete(); recreate() },
            output().apply { text = info })).apply { setBackgroundColor(BG); fitsSystemWindows = true })
    }

    private fun build() {
        dir = root
        window.statusBarColor = PANEL
        window.navigationBarColor = PANEL

        fileList = column()
        editor = input("Buka atau buat file dulu").apply {
            typeface = Typeface.MONOSPACE; textSize = 13f; gravity = 48
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(true)
        }
        chat = output().apply { text = "Halo! Atur provider AI lewat tombol pengaturan, lalu tanya apa saja.\n" }

        searchBox = input("Cari file…").apply { setSingleLine(true) }
        searchBox.addTextChangedListener(watch { listFiles() })
        pathText = small("")
        val explorer = line(small("EXPLORER").apply { typeface = bold }, iconButton("bot") { openAgent(dir) }, iconButton("plus") { newEntry(false) },
            iconButton("files") { newEntry(true) }, iconButton("refresh") { listFiles() })
        sourceBar = LinearLayout(this)
        val files = column(explorer, sourceBar, boxed(searchBox), scroll(fileList), pathText)
        gitList = column()
        val message = input("Pesan commit…")
        val gitHead = line(small("SOURCE CONTROL").apply { typeface = bold }, iconButton("refresh") { refreshGit() })
        val git = column(gitHead, boxed(message), bar(
            action("check", "Commit", GREEN) {
                val m = message.text.toString().trim()
                if (m.isEmpty()) toast("Isi pesan commit dulu") else confirm("Commit SEMUA perubahan?") { gitRun("add -A && $GIT commit -m ${q(m)}") { message.setText("") } }
            },
            action("send", "Push") { confirm("Push ke remote?") { gitRun("push") {} } }), scroll(gitList))
        ubuntu = UbuntuPane(this)
        val termHead = line(small("TERMINAL · BASH · UBUNTU").apply { typeface = bold }, iconButton("refresh") { ubuntu.restart() })
        val term = column(termHead)
        term.addView(ubuntu.view, LinearLayout.LayoutParams(-1, 0, 1f))
        val prompt = input("Suruh agent ngapain?")
        fun quick(s: String, q: String?) = label(s, 13f, bold).apply {
            background = round(CARD); setPadding(dp(14), dp(9), dp(14), dp(9))
            setOnClickListener { if (q == null) applyReply() else { prompt.setText(q); ask(prompt) } }
        }
        modelText = label("", 13f, bold).apply { background = round(CARD); setPadding(dp(12), dp(9), dp(12), dp(9)); setSingleLine(true); setEllipsize(android.text.TextUtils.TruncateAt.END); setOnClickListener { settings() } }
        val agentHead = line(label("Agent\nbaca, edit & jalanin kode", 13f, bold).apply { setCompoundDrawablesWithIntrinsicBounds(res("ic_bot"), 0, 0, 0); compoundDrawablePadding = dp(10) }, modelText)
        val chips = strip(quick("Jelasin file ini", "Jelaskan file yang sedang dibuka"), quick("Cari bug", "Cari bug di file yang sedang dibuka"),
            quick("Jalankan", "Jalankan file yang sedang dibuka"), quick("Terapkan ke file", null))
        val send = iconButton("send") { ask(prompt) }.apply { setColorFilter(TEXT); background = round(GREEN) }
        val inputRow = line(prompt, send).apply { background = round(CARD) }
        val modeBar = LinearLayout(this).apply { setPadding(dp(10), 0, dp(10), dp(4)) }
        val note = small("")
        fun drawModes() {
            val mode = prefs.getInt("mode", 0)
            modeBar.removeAllViews()
            listOf("Tanya", "Auto-edit", "Bebas").forEachIndexed { i, name ->
                modeBar.addView(label(name, 13f, bold).apply {
                    setGravity(17); setPadding(0, dp(9), 0, dp(9))
                    if (i == mode) background = round(if (i == 2) Color.parseColor("#b62324") else CARD) else setTextColor(MUTED)
                    setOnClickListener {
                        fun choose() { prefs.edit().putInt("mode", i).apply(); drawModes() }
                        if (i != 2 || mode == 2) choose() else AlertDialog.Builder(this@MainActivity).setTitle("Aktifkan mode Bebas?")
                            .setMessage("AI akan menulis file dan menjalankan perintah tanpa bertanya, termasuk di /sdcard. File bisa terhapus permanen atau data terkirim keluar. Backup dulu yang penting.")
                            .setPositiveButton("Aktifkan") { _, _ -> choose() }.setNegativeButton("Batal", null).show()
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            note.text = listOf("Minta izin sebelum edit file dan jalanin perintah.", "File diedit otomatis, perintah tetap minta izin.",
                "Semua jalan tanpa konfirmasi. Tekan Stop untuk berhenti.")[mode]
        }
        drawModes()
        val stop = quick("■ Stop", "").apply { setOnClickListener { stopped = true; running?.destroy(); toast("Dihentikan") } }
        chips.getChildAt(0).let { (it as LinearLayout).addView(stop, 0) }
        val agent = column(agentHead, modeBar, scroll(chat), chips, FrameLayout(this).apply { setPadding(dp(10), dp(8), dp(10), 0); addView(inputRow) },
            note.apply { setGravity(17) })

        editor = CodeEditor(this).apply {
            typeface = mono; textSize = 13f; setTextColor(TEXT); setHintTextColor(MUTED); hint = "Buka atau buat file dulu"
            background = null; setGravity(48); setHorizontallyScrolling(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            onCursor = { updateStatus() }
        }
        editor.addTextChangedListener(watch { dirty = true; highlight(editor.text); problem = ""; (editor as CodeEditor).errorLine = 0; checkLocal(); updateStatus() })
        fileTabs = LinearLayout(this)
        crumb = small("")
        val symbols = strip(*listOf("Tab", "{", "}", "(", ")", "[", "]", ";", "=", "\"", "<", ">").map { k ->
            label(k, 15f, mono).apply {
                background = round(CARD); setGravity(17); minWidth = dp(44); setPadding(dp(10), dp(9), dp(10), dp(9))
                setOnClickListener { editor.text.replace(minOf(editor.selectionStart, editor.selectionEnd), maxOf(editor.selectionStart, editor.selectionEnd), if (k == "Tab") "    " else k) }
            }
        }.toTypedArray())
        val code = column(HorizontalScrollView(this).apply { setBackgroundColor(PANEL); addView(fileTabs) }, line(crumb, action("bot", "Tanya AI") { askInTerminal() }))
        code.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f)); code.addView(symbols)
        pages = listOf(files, code, agent, term, git)
        val body = FrameLayout(this).apply { pages.forEach { addView(it, -1, -1) } }
        heading = label("ciro-code", 17f, bold)
        status = small("").apply { setTextColor(TEXT); typeface = bold }
        cursor = small("").apply { setTextColor(TEXT); typeface = bold }
        val header = LinearLayout(this).apply {
            setBackgroundColor(PANEL); setGravity(16); setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(ImageView(context).apply { setImageResource(res("app")); clipToOutline = true; background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(GREEN, BLUE)).apply { setCornerRadius(dp(10).toFloat()) }; setImageResource(res("ic_code")); setPadding(dp(6), dp(6), dp(6), dp(6)) }, dp(34), dp(34))
            addView(heading.apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconButton("save") { save(); checkFile(); toast("Tersimpan") }, dp(44), dp(44))
            addView(iconButton("gear") { settings() }, dp(44), dp(44))
            addView(action("play", "Run", GREEN) { runFile() }, -2, dp(40))
        }
        nav = bar(*listOf("Files" to "files", "Code" to "code", "Agent" to "bot", "Terminal" to "term", "Git" to "git").mapIndexed { i, item ->
            label(item.first, 11f, bold).apply {
                setGravity(17); setPadding(0, dp(6), 0, dp(4)); setOnClickListener { show(i) }
                setCompoundDrawablesWithIntrinsicBounds(0, res("ic_" + item.second), 0, 0)
                tabs.add(this)
            }
        }.toTypedArray())
        setContentView(column().apply {
            setBackgroundColor(BG)
            addView(header); addView(body, LinearLayout.LayoutParams(-1, 0, 1f)); addView(LinearLayout(context).apply { setBackgroundColor(GREEN); status.setOnClickListener { jumpToError() }; addView(status, LinearLayout.LayoutParams(0, -2, 1f)); addView(cursor) }); addView(nav)
        })
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener {
            val r = android.graphics.Rect(); window.decorView.getWindowVisibleDisplayFrame(r)
            val want = if (r.height() < window.decorView.height * 0.75) View.GONE else View.VISIBLE
            if (nav.visibility != want) nav.visibility = want
        }
        listFiles(); refreshTabs(); updateStatus(); show(0)
    }

    private fun column(vararg children: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        children.forEach { if (it is ScrollView) addView(it, LinearLayout.LayoutParams(-1, 0, 1f)) else addView(it) }
    }
    private val ui by lazy { Typeface.createFromAsset(assets, "ui.ttf") }
    private val bold by lazy { Typeface.createFromAsset(assets, "bold.ttf") }
    private val mono by lazy { Typeface.createFromAsset(assets, "mono.ttf") }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun res(name: String) = resources.getIdentifier(name, "drawable", packageName)
    private fun round(color: Int) = GradientDrawable().apply { setColor(color); setCornerRadius(dp(10).toFloat()) }
    private fun label(s: String, size: Float, face: Typeface) = TextView(this).apply { text = s; textSize = size; typeface = face; setTextColor(TEXT) }
    private fun tint(view: TextView, color: Int) {
        view.setTextColor(color)
        view.compoundDrawables.forEach { it?.mutate()?.setTint(color) }
    }
    private fun bar(vararg children: View) = LinearLayout(this).apply {
        setBackgroundColor(PANEL); setPadding(dp(6), dp(6), dp(6), dp(6))
        children.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }) }
    }
    private fun action(icon: String, s: String, color: Int = CARD, onTap: () -> Unit) = LinearLayout(this).apply {
        background = round(color); setGravity(17); setPadding(dp(14), dp(10), dp(14), dp(10))
        addView(ImageView(context).apply { setImageResource(res("ic_$icon")) }, dp(18), dp(18))
        addView(label(s, 14f, bold).apply { setPadding(dp(8), 0, 0, 0) })
        setOnClickListener { onTap() }
    }
    private fun iconButton(icon: String, onTap: () -> Unit) = ImageView(this).apply {
        setImageResource(res("ic_$icon")); setColorFilter(MUTED); scaleType = ImageView.ScaleType.CENTER; setOnClickListener { onTap() }
    }
    private fun boxed(field: EditText) = FrameLayout(this).apply {
        setPadding(dp(10), dp(8), dp(10), dp(8)); field.background = round(CARD); addView(field)
    }
    private fun button(s: String, onTap: () -> Unit) = action("up", s, CARD, onTap)
    private fun input(h: String) = EditText(this).apply {
        hint = h; textSize = 14f; typeface = ui; setTextColor(TEXT); setHintTextColor(MUTED); background = null
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    private fun output() = label("", 14f, ui).apply { setTextIsSelectable(true); setPadding(dp(14), dp(12), dp(14), dp(12)) }
    private fun scroll(child: View) = ScrollView(this).apply { addView(child) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun append(view: TextView, s: String) {
        view.append(s)
        (view.parent as ScrollView).post { (view.parent as ScrollView).fullScroll(View.FOCUS_DOWN) }
    }
    private fun show(i: Int) {
        pages.forEachIndexed { n, v -> v.visibility = if (n == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { n, b -> tint(b, if (n == i) GREEN else MUTED) }
        if (i == 0) listFiles()
        if (i == 3) ubuntu.open()
        if (i == 4) refreshGit()
        if (i == 1) file?.let { if (!dirty && it.isFile && it.length() <= 500_000 && it.readText() != editor.text.toString()) load(it) }
        if (i == 2) showModel()
    }

    private val sdcard = File("/storage/emulated/0")
    private var base: File? = null
    private val expanded = mutableSetOf<File>()

    private fun listFiles() {
        val top = base ?: root
        sourceBar.removeAllViews(); sourceBar.setPadding(dp(10), 0, dp(10), 0)
        listOf("Aplikasi" to root, "/sdcard" to sdcard).forEach { (name, folder) ->
            sourceBar.addView(label(name, 13f, bold).apply {
                setGravity(17); setPadding(0, dp(9), 0, dp(9))
                if (folder == top) background = round(CARD) else setTextColor(MUTED)
                setOnClickListener { base = folder; dir = folder; expanded.clear(); listFiles() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        pathText.text = "●  " + guest(dir)
        fileList.removeAllViews()
        val query = searchBox.text.toString()
        fun tree(folder: File, depth: Int) {
            folder.listFiles().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name })).take(300).forEach { f ->
                val isOpen = f in expanded
                if (f.isDirectory || f.name.contains(query, true)) fileList.addView(label((if (!f.isDirectory) "     " else if (isOpen) "▾  " else "▸  ") + f.name, 15f, ui).apply {
                    setPadding(dp(12 + depth * 18), dp(10), dp(12), dp(10)); compoundDrawablePadding = dp(10); setGravity(16)
                    setCompoundDrawablesWithIntrinsicBounds(res(if (f.isDirectory) "ic_files" else "ic_file"), 0, 0, 0)
                    compoundDrawables[0]?.mutate()?.setTint(if (f.isDirectory) BLUE else MUTED)
                    setOnClickListener {
                        if (!f.isDirectory) open(f)
                        else { if (isOpen) { expanded.remove(f); dir = folder } else { expanded.add(f); dir = f }; listFiles() }
                    }
                })
                fileList.getChildAt(fileList.childCount - 1)?.takeIf { f.isDirectory || f.name.contains(query, true) }
                    ?.setOnLongClickListener { itemMenu(it, f); true }
                if (isOpen) tree(f, depth + 1)
            }
        }
        tree(top, 0)
    }

    private fun guest(f: File) = if (f.path.startsWith(sdcard.path)) "/sdcard" + f.path.removePrefix(sdcard.path) else "/root/workspace" + f.path.removePrefix(root.path)
    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun shell(command: String, seconds: Int): Pair<Int, String> {
        val p = ubuntuProcess(this, command)
        running = p
        val out = StringBuffer()
        val reader = thread(isDaemon = true) {
            runCatching {
                val r = p.inputStream.reader(); val b = CharArray(2048)
                while (true) { val n = r.read(b); if (n < 0) break; if (out.length < 12000) out.append(b, 0, n) }
            }
        }
        reader.join(seconds * 1000L)
        if (reader.isAlive) { p.destroy(); return -1 to "timeout $seconds detik\n$out" }
        return p.waitFor() to out.toString()
    }

    private fun confirm(title: String, yes: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(guest(dir)).setPositiveButton("Ya") { _, _ -> yes() }.setNegativeButton("Batal", null).show()
    }

    private var gitBusy = false
    private fun background(command: String, seconds: Int, done: (Int, String) -> Unit) {
        if (gitBusy) return toast("Tunggu proses sebelumnya")
        gitBusy = true
        val cd = "cd ${q(guest(dir))} && "
        thread {
            val r = runCatching { shell(cd + command, seconds) }.getOrElse { 1 to (it.message ?: "Gagal") }
            runOnUiThread { gitBusy = false; done(r.first, r.second) }
        }
    }

    private fun gitRun(args: String, ok: () -> Unit) {
        toast("Menjalankan git…")
        background("$GIT $args", 180) { code, out ->
            if (code == 0) { ok(); toast("Selesai"); refreshGit() }
            else AlertDialog.Builder(this).setTitle("Git gagal").setMessage(out.takeLast(1500)).setPositiveButton("OK", null).show()
        }
    }

    private fun refreshGit() {
        gitList.removeAllViews(); gitList.addView(small("Memuat ${guest(dir)}…"))
        background("$GIT status --porcelain -b && echo @@ && $GIT log -5 --pretty=format:'%s — %an · %ar · %h' 2>/dev/null; true", 60) { _, out ->
            gitList.removeAllViews()
            if ("command not found" in out) gitList.addView(action("plus", "Pasang git") {
                toast("Memasang git, tunggu…"); background("apt-get update && apt-get install -y git", 900) { _, _ -> refreshGit() }
            })
            else if ("not a git repository" in out) {
                gitList.addView(small("${guest(dir)} belum jadi repo. Pilih folder proyek di tab Files."))
                gitList.addView(action("plus", "git init di folder ini") { confirm("git init?") { gitRun("init") {} } })
            } else {
                val parts = out.split("@@")
                val lines = parts[0].trim().lines()
                gitList.addView(small("Branch: " + lines.first().removePrefix("## ")))
                gitList.addView(small("PERUBAHAN · ${lines.size - 1} FILE").apply { typeface = bold })
                lines.drop(1).forEach { gitList.addView(small(it).apply { typeface = mono; setTextColor(TEXT) }) }
                gitList.addView(small("COMMIT TERAKHIR").apply { typeface = bold })
                parts.getOrNull(1)?.trim()?.lines()?.forEach { gitList.addView(small("○  $it")) }
            }
        }
    }

    private val opened = mutableListOf<File>()
    private var dirty = false
    private lateinit var searchBox: EditText
    private lateinit var sourceBar: LinearLayout
    private lateinit var gitList: LinearLayout
    private lateinit var pathText: TextView
    private lateinit var status: TextView
    private lateinit var crumb: TextView
    private lateinit var modelText: TextView
    private lateinit var fileTabs: LinearLayout

    private fun small(s: String) = label(s, 12f, ui).apply { setTextColor(MUTED); setPadding(dp(14), dp(6), dp(14), dp(6)) }
    private fun line(first: View, vararg rest: View) = LinearLayout(this).apply {
        setGravity(16); setPadding(dp(4), dp(2), dp(4), dp(2))
        addView(first, LinearLayout.LayoutParams(0, -2, 1f))
        rest.forEach { if (it is ImageView) addView(it, dp(42), dp(42)) else addView(it, LinearLayout.LayoutParams(dp(170), -2)) }
        first.setPadding(dp(10), dp(8), dp(8), dp(8))
    }
    private fun strip(vararg items: View) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            setPadding(dp(6), dp(6), dp(6), 0)
            items.forEach { addView(it, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), 0, dp(4), 0) }) }
        })
    }
    private fun watch(changed: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = changed()
    }
    private fun load(f: File?) {
        file = f
        if (f != null && f !in opened) opened.add(f)
        editor.setText(f?.readText() ?: "")
        dirty = false; refreshTabs(); highlight(editor.text); problem = ""; (editor as CodeEditor).errorLine = 0; checkLocal(); checkFile(); updateStatus()
    }
    private fun refreshTabs() {
        fileTabs.removeAllViews()
        opened.forEach { f ->
            val tab = LinearLayout(this).apply { setGravity(16); if (f == file) setBackgroundColor(BG) }
            tab.addView(label(f.name, 13f, bold).apply {
                setPadding(dp(16), dp(12), dp(6), dp(12))
                if (f != file) setTextColor(MUTED)
                setOnClickListener { if (f != file) { save(); load(f) } }
            })
            tab.addView(label("×", 18f, ui).apply {
                setTextColor(MUTED); setGravity(17); setPadding(dp(10), dp(8), dp(14), dp(8)); minWidth = dp(44)
                setOnClickListener { closeTab(f) }
            })
            fileTabs.addView(tab)
        }
        crumb.text = file?.let { guest(it).removePrefix("/root/").removePrefix("/").replace("/", " › ") } ?: ""
    }
    private fun askInTerminal() {
        val f = file ?: return toast("Buka file dulu")
        save()
        openAgent(f.parentFile!!)
    }
    private fun openAgent(target: File) {
        val folder = guest(target)
        AlertDialog.Builder(this).setTitle("Buka opencode di folder ini?")
            .setMessage("$folder\n\nSesi terminal sekarang akan ditutup. AI bisa membaca file di folder ini dan mengirim isinya ke server model, jadi pastikan tidak ada token atau password.")
            .setPositiveButton("Buka") { _, _ -> ubuntu.openWith("cd ${q(folder)} && opencode"); show(3) }
            .setNegativeButton("Batal", null).show()
    }
    private fun itemMenu(anchor: View, f: File) {
        val menu = PopupMenu(this, anchor)
        listOf("Salin alamat", "Ganti nama", "Hapus").forEachIndexed { i, name -> menu.menu.add(0, i, i, name) }
        if (!under(f, root)) { menu.menu.add(0, 3, 3, "Pindah ke workspace"); menu.menu.add(0, 4, 4, "Salin ke workspace") }
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> {
                    getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("path", guest(f)))
                    toast("Disalin: " + guest(f))
                }
                1 -> rename(f)
                3 -> toWorkspace(f, true)
                4 -> toWorkspace(f, false)
                else -> AlertDialog.Builder(this).setTitle(if (f.isDirectory) "Hapus folder beserta SEMUA isinya?" else "Hapus file?")
                    .setMessage(guest(f) + "\n\nTidak bisa dibatalkan.")
                    .setPositiveButton("Hapus") { _, _ -> remove(f) }.setNegativeButton("Batal", null).show()
            }
            true
        }
        menu.show()
    }

    private fun under(child: File, parent: File) = child == parent || child.path.startsWith(parent.path + "/")

    private fun toWorkspace(f: File, move: Boolean) {
        val target = File(root, f.name)
        if (target.exists()) return toast("Sudah ada \"${f.name}\" di workspace")
        if (under(root, f)) return toast("Folder ini tidak bisa dipindah")
        val verb = if (move) "Pindah" else "Salin"
        AlertDialog.Builder(this).setTitle("$verb ke workspace?")
            .setMessage("${guest(f)}\n→ ${guest(target)}\n\nFile di workspace ikut terhapus kalau aplikasi di-uninstall.")
            .setPositiveButton(verb) { _, _ ->
                save()
                toast("Menyalin…")
                thread {
                    fun link(x: File) = x.canonicalFile != File(x.parentFile!!.canonicalFile, x.name)
                    var skipped = 0
                    fun copy(from: File, to: File) {
                        if (link(from)) { skipped++; return }
                        if (from.isDirectory) {
                            check(to.isDirectory || to.mkdirs()) { "gagal membuat folder ${to.name}" }
                            val children = checkNotNull(from.listFiles()) { "tidak bisa membaca ${from.name}" }
                            children.forEach { copy(it, File(to, it.name)) }
                        } else {
                            from.copyTo(to)
                            check(to.length() == from.length()) { "salinan ${from.name} tidak utuh" }
                        }
                    }
                    val error = runCatching { copy(f, target) }.exceptionOrNull()
                    runOnUiThread {
                        if (error != null) {
                            erase(target)
                            toast("Gagal: ${error.message}. File asli tidak diubah.")
                        } else if (move && skipped == 0) {
                            if (!erase(f)) toast("Sudah disalin, tapi sebagian file asli gagal dihapus")
                            fun moved(x: File) = if (under(x, f)) File(target.path + x.path.removePrefix(f.path)) else x
                            for (i in opened.indices) opened[i] = moved(opened[i])
                            file = file?.let { moved(it) }
                            if (under(dir, f)) dir = f.parentFile!!
                            expanded.removeAll { under(it, f) }
                            refreshTabs()
                            toast("Dipindah ke workspace")
                        } else toast(if (move) "Disalin saja: ada tautan yang dilewati, file asli dibiarkan" else "Disalin ke workspace")
                        listFiles()
                    }
                }
            }.setNegativeButton("Batal", null).show()
    }

    private fun rename(f: File) {
        val name = input("Nama baru").apply { setText(f.name); setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Ganti nama").setView(name).setPositiveButton("Simpan") { _, _ ->
            val next = name.text.toString().trim()
            val target = File(f.parentFile, next)
            save()
            if (next.isEmpty() || "/" in next || next == "." || next == ".." || target.exists() || !f.renameTo(target)) toast("Gagal: nama tidak valid / sudah ada")
            else {
                fun moved(x: File) = if (under(x, f)) File(target.path + x.path.removePrefix(f.path)) else x
                for (i in opened.indices) opened[i] = moved(opened[i])
                file = file?.let { moved(it) }
                dir = moved(dir)
                val kept = expanded.map { moved(it) }; expanded.clear(); expanded.addAll(kept)
                refreshTabs(); listFiles()
            }
        }.setNegativeButton("Batal", null).show()
    }

    private fun erase(f: File): Boolean {
        // symlink: hapus tautannya saja, jangan isi tujuannya
        val link = f.canonicalFile != File(f.parentFile!!.canonicalFile, f.name)
        if (!link && f.isDirectory) f.listFiles()?.forEach { erase(it) }
        return f.delete()
    }

    private fun remove(f: File) {
        save()
        if (!erase(f)) toast("Sebagian gagal dihapus")
        if (under(dir, f)) dir = f.parentFile!!
        expanded.removeAll { under(it, f) }
        opened.removeAll { !it.exists() }
        if (file?.exists() == false) { dirty = false; load(opened.lastOrNull()) } else refreshTabs()
        listFiles()
    }

    private var problem = ""

    private fun mark(line: Int, message: String) {
        (editor as CodeEditor).errorLine = line
        problem = "⚠ Baris $line: ${message.take(60)}"
        updateStatus()
    }

    private fun jumpToError() {
        val line = (editor as CodeEditor).errorLine
        val layout = editor.layout ?: return
        if (line in 1..layout.lineCount) { show(1); editor.requestFocus(); editor.setSelection(layout.getLineStart(line - 1)) }
    }

    // JSON dan HTML dicek langsung di aplikasi saat mengetik
    private fun checkLocal() {
        val ext = file?.extension?.lowercase() ?: return
        val text = editor.text.toString()
        if (text.isBlank() || text.length > 100_000) return
        fun lineAt(at: Int) = text.take(at).count { it == '\n' } + 1
        if (ext == "json") {
            try {
                val reader = android.util.JsonReader(text.reader())
                reader.skipValue()
                if (reader.peek() != android.util.JsonToken.END_DOCUMENT) mark(1, "ada teks sisa setelah JSON")
            } catch (e: Exception) {
                val line = Regex("line (\\d+)").find(e.message ?: "")?.groupValues?.get(1)?.toInt() ?: 1
                mark(line, "JSON tidak valid")
            }
        } else if (ext == "html" || ext == "htm") {
            val clean = Regex("<!--[\\s\\S]*?-->|(?<=<script[^>]{0,200}>)[\\s\\S]*?(?=</script>)|(?<=<style[^>]{0,200}>)[\\s\\S]*?(?=</style>)", RegexOption.IGNORE_CASE)
                .replace(text) { m -> m.value.filter { it == '\n' } }
            val stack = mutableListOf<Pair<String, Int>>()
            val strict = setOf("div", "span", "section", "header", "footer", "nav", "main", "article", "button", "a", "ul", "ol", "table", "form", "script", "style", "head", "body", "html", "svg")
            for (m in Regex("<(/?)([A-Za-z][\\w-]*)(?:\"[^\"]*\"|'[^']*'|[^'\">])*?(/?)>").findAll(clean)) {
                val (closing, raw, self) = m.destructured
                val tag = raw.lowercase()
                if (tag !in strict || self == "/") continue
                val line = clean.take(m.range.first).count { it == '\n' } + 1
                if (closing.isEmpty()) stack.add(tag to line)
                else if (stack.lastOrNull()?.first == tag) stack.removeAt(stack.lastIndex)
                else return mark(line, "</$tag> tidak cocok" + (stack.lastOrNull()?.let { ", <${it.first}> baris ${it.second} belum ditutup" } ?: ""))
            }
            stack.lastOrNull()?.let { mark(it.second, "<${it.first}> belum ditutup") }
        }
    }

    // JS, Python, dan shell dicek lewat Ubuntu saat dibuka atau disimpan
    private fun checkFile() {
        val f = file ?: return
        val command = when (f.extension.lowercase()) {
            "js", "mjs", "cjs" -> "node --check "
            "sh" -> "bash -n "
            "py" -> "python3 -c 'import ast,sys; ast.parse(open(sys.argv[1]).read(), sys.argv[1])' "
            else -> return
        } + q(guest(f))
        thread {
            val (code, out) = runCatching { shell(command, 30) }.getOrNull() ?: return@thread
            if (code <= 0 || code == 127) return@thread
            val line = Regex("(?:line |\\.[cm]?js:)(\\d+)").findAll(out).lastOrNull()?.groupValues?.get(1)?.toInt() ?: return@thread
            val message = out.lines().lastOrNull { "Error" in it || "error" in it } ?: "sintaks salah"
            runOnUiThread { if (file == f && !dirty) mark(line, message.substringAfter("line $line: ")) }
        }
    }

    private fun closeTab(f: File) {
        save()
        opened.remove(f)
        load(if (f == file) opened.lastOrNull() else file)
    }
    private fun updateStatus() {
        val at = maxOf(0, editor.selectionStart)
        val row = (editor.layout?.getLineForOffset(at) ?: 0)
        val col = at - (editor.layout?.getLineStart(row) ?: 0)
        status.text = problem.ifEmpty { "HP lokal    ${if (dirty) "Belum disimpan" else "Tersimpan"}" }
        status.setSingleLine(true)
        cursor.text = "Ln ${row + 1}, Col ${col + 1}"
    }
    private fun highlight(text: Editable) {
        text.getSpans(0, text.length, ForegroundColorSpan::class.java).forEach { text.removeSpan(it) }
        if (text.length > 20000) return
        rules(file?.extension?.lowercase() ?: "").forEach { (regex, color) ->
            regex.findAll(text).forEach { text.setSpan(ForegroundColorSpan(color), it.range.first, it.range.last + 1, 33) }
        }
    }

    private fun open(f: File) {
        if (f.length() > 500_000) return toast("File terlalu besar")
        save(); load(f); show(1)
    }
    private fun save() { if (dirty) file?.writeText(editor.text.toString()); dirty = false; if (::status.isInitialized) updateStatus() }
    private fun newEntry(folder: Boolean) {
        val name = input("nama")
        AlertDialog.Builder(this).setTitle(if (folder) "Folder baru" else "File baru").setView(name)
            .setPositiveButton("Buat") { _, _ ->
                val f = File(dir, name.text.toString().trim())
                if (f.parentFile != dir || f.name == ".." || f.exists()) toast("Nama tidak valid / sudah ada")
                else { if (folder) f.mkdir() else f.createNewFile(); listFiles() }
            }.show()
    }

    private fun runFile() {
        val f = file ?: return toast("Buka file dulu")
        save()
        val tool = mapOf("sh" to "bash", "js" to "node", "mjs" to "node", "cjs" to "node", "py" to "python3")[f.extension]
            ?: return toast("Mendukung .sh, .js, .py")
        val check = when (tool) {
            "bash" -> "bash -n"
            "node" -> "node --check"
            else -> "python3 -c 'import ast,sys; ast.parse(open(sys.argv[1]).read())'"
        } + " " + q(guest(f))
        var project = f.parentFile!!
        while (tool == "node" && !File(project, "package.json").exists() && project != root && project != sdcard) project = project.parentFile ?: break
        val hasPackage = tool == "node" && File(project, "package.json").exists()
        val choices = mutableListOf("Cek sintaks saja (tidak dijalankan)", "Jalankan")
        if (hasPackage) choices.add("npm install, lalu jalankan")
        AlertDialog.Builder(this).setTitle(f.name).setItems(choices.toTypedArray()) { _, n ->
            if (n == 0) {
                toast("Memeriksa…")
                thread {
                    val r = runCatching { shell(check, 60) }.getOrElse { 1 to (it.message ?: "Gagal") }
                    runOnUiThread {
                        if (!isFinishing) AlertDialog.Builder(this).setTitle(if (r.first == 0) "Sintaks OK ✓" else "Ada masalah")
                            .setMessage(r.second.takeLast(2000)).setPositiveButton("OK", null).show()
                    }
                }
            } else {
                val folder = if (hasPackage) project else f.parentFile!!
                val links = if (folder.path.startsWith(sdcard.path)) " --no-bin-links" else ""
                val install = if (n == 2) "npm install$links && " else ""
                show(3)
                window.decorView.postDelayed({ ubuntu.send("cd ${q(guest(folder))} && $install$tool ${q(guest(f))}\r") }, 300)
            }
        }.show()
    }

    private val presets = listOf(
        "RouterAI" to "https://routerai.ru/api/v1",
        "OpenRouter" to "https://openrouter.ai/api/v1",
        "OpenAI" to "https://api.openai.com/v1",
        "Google Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
        "Groq" to "https://api.groq.com/openai/v1",
        "NVIDIA" to "https://integrate.api.nvidia.com/v1",
        "Lainnya" to "https://")

    private fun profile(name: String, url: String, key: String, model: String) =
        JSONObject().put("name", name).put("url", url).put("key", key).put("model", model)

    private fun providers(): JSONArray = prefs.getString("providers", null)?.let { JSONArray(it) }
        ?: JSONArray().put(profile("RouterAI", prefs.getString("url", presets[0].second)!!,
            prefs.getString("key", "")!!, prefs.getString("model", "anthropic/claude-sonnet-5")!!))

    private fun activeIndex(list: JSONArray) = prefs.getInt("active", 0).coerceIn(0, list.length() - 1)
    private fun active() = providers().let { it.getJSONObject(activeIndex(it)) }

    private fun store(list: JSONArray, active: Int) {
        prefs.edit().putString("providers", list.toString()).putInt("active", active).remove("key").apply()
        showModel()
    }

    private fun showModel() {
        val a = active()
        modelText.text = a.getString("name") + " · " + a.getString("model").substringAfterLast('/') + "  ▾"
    }

    private fun settings() {
        val list = providers()
        val current = activeIndex(list)
        val names = Array(list.length()) { n ->
            val a = list.getJSONObject(n)
            (if (n == current) "✓  " else "     ") + a.getString("name") + " · " + a.getString("model")
        } + "＋  Tambah provider"
        AlertDialog.Builder(this).setTitle("Pilih provider").setItems(names) { _, n ->
            if (n < list.length()) editProvider(n)
            else AlertDialog.Builder(this).setTitle("Provider baru").setItems(presets.map { it.first }.toTypedArray()) { _, k ->
                editProvider(list.length(), presets[k].first, presets[k].second)
            }.show()
        }.show()
    }

    private fun editProvider(index: Int, newName: String = "", newUrl: String = "") {
        val list = providers()
        val old = list.optJSONObject(index)
        val name = input("Nama").apply { setText(old?.getString("name") ?: newName) }
        val url = input("Base URL").apply { setText(old?.getString("url") ?: newUrl) }
        val key = input("API key").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(old?.getString("key") ?: "")
        }
        val model = input("Model ID").apply { setText(old?.getString("model") ?: "") }
        val pick = action("refresh", "Ambil daftar model") {
            fetchModels(url.text.toString().trim().trimEnd('/'), key.text.toString().trim()) { model.setText(it) }
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (old == null) "Provider baru" else "Edit provider")
            .setView(scroll(column(name, url, key, model, pick)))
            .setPositiveButton("Pakai") { _, _ ->
                list.put(index, profile(name.text.toString().trim().ifEmpty { "Provider" }, url.text.toString().trim().trimEnd('/'),
                    key.text.toString().trim(), model.text.toString().trim()))
                store(list, index)
            }.setNegativeButton("Batal", null)
        if (old != null && list.length() > 1) dialog.setNeutralButton("Hapus") { _, _ ->
            val keep = activeIndex(list)
            list.remove(index)
            store(list, (if (keep > index) keep - 1 else keep).coerceIn(0, list.length() - 1))
        }
        dialog.show()
    }

    private fun fetchModels(url: String, key: String, chosen: (String) -> Unit) {
        if (!url.startsWith("https://")) return toast("Base URL harus https")
        toast("Mengambil daftar model…")
        thread {
            val result = runCatching {
                val c = URL("$url/models").openConnection() as HttpURLConnection
                c.connectTimeout = 20000; c.readTimeout = 60000
                if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
                if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                val data = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("data")
                List(data.length()) { data.getJSONObject(it).getString("id") }.sorted()
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                result.onSuccess { ids ->
                    val search = input("Cari model…")
                    val rows = ArrayAdapter(this, android.R.layout.simple_list_item_1, ids.toMutableList())
                    val listView = ListView(this).apply { adapter = rows }
                    search.addTextChangedListener(watch { rows.filter.filter(search.text) })
                    val picker = AlertDialog.Builder(this).setTitle("${ids.size} model").setView(column(search, listView)).show()
                    listView.setOnItemClickListener { _, _, n, _ -> chosen(rows.getItem(n)!!); picker.dismiss() }
                }.onFailure { toast("Gagal: ${it.message}. Isi Model ID manual.") }
            }
        }
    }

    private fun tool(name: String, desc: String, vararg params: String): JSONObject {
        val props = JSONObject()
        params.forEach { props.put(it, JSONObject().put("type", "string")) }
        return JSONObject().put("type", "function").put("function", JSONObject().put("name", name).put("description", desc)
            .put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(params.toList()))))
    }

    private fun inside(path: String): File {
        val f = File(root, path).canonicalFile
        val base = root.canonicalPath
        require(f.path == base || f.path.startsWith(base + "/")) { "Path di luar workspace" }
        return f
    }

    @Volatile private var stopped = false
    @Volatile private var running: Process? = null

    private fun allowed(title: String, detail: String): Boolean {
        if (stopped) return false
        val mode = prefs.getInt("mode", 0)
        if (mode == 2 || (mode == 1 && title.startsWith("Tulis"))) {
            runOnUiThread { append(chat, "⚡ ${if (title.startsWith("Tulis")) title.removeSuffix("?") else "$ " + detail}\n") }
            return true
        }
        val latch = CountDownLatch(1)
        var ok = false
        runOnUiThread {
            if (isFinishing) latch.countDown() else AlertDialog.Builder(this).setTitle(title).setMessage(detail).setCancelable(false)
                .setPositiveButton("Izinkan") { _, _ -> ok = true; latch.countDown() }
                .setNegativeButton("Tolak") { _, _ -> latch.countDown() }.show()
        }
        latch.await()
        return ok
    }

    private fun execute(name: String, args: JSONObject): String = when (name) {
        "list_files" -> root.walkTopDown().onEnter { it.name != ".git" }.filter { it != root }.take(300)
            .joinToString("\n") { it.relativeTo(root).path + if (it.isDirectory) "/" else "" }.ifEmpty { "(kosong)" }
        "read_file" -> inside(args.getString("path")).let { if (it.length() > 200_000) "File terlalu besar" else it.readText() }
        "write_file" -> {
            val f = inside(args.getString("path"))
            val content = args.getString("content")
            if (content.length > 20000) "Ditolak: isi lebih dari 20000 karakter, pecah jadi beberapa file"
            else if (!allowed("Tulis ${args.getString("path")}?", content)) "Ditolak oleh user"
            else {
                f.parentFile?.mkdirs(); f.writeText(content)
                runOnUiThread { if (file?.canonicalFile == f) editor.setText(content); listFiles() }
                "Tersimpan"
            }
        }
        "run_command" -> {
            val command = args.getString("command")
            if (!allowed("Jalankan perintah?", command)) "Ditolak oleh user" else {
                running = null
                val (code, text) = shell(command, 120)
                runOnUiThread { append(chat, "$ $command\n${text.take(1000)}\n") }
                "exit $code\n" + text.take(8000)
            }
        }
        else -> "Alat tidak dikenal"
    }

    private fun request(url: String, key: String, body: JSONObject): JSONObject {
        val c = URL("$url/chat/completions").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 20000; c.readTimeout = 300000
        c.setRequestProperty("Authorization", "Bearer $key")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}: ${c.errorStream?.bufferedReader()?.readText()?.take(300)}")
        return JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    }

    private fun ask(prompt: EditText) {
        val q = prompt.text.toString().trim()
        val a = active()
        val key = a.getString("key")
        val url = a.getString("url")
        val model = a.getString("model")
        if (q.isEmpty() || !prompt.isEnabled) return
        if (key.isEmpty()) return settings()
        if (!url.startsWith("https://")) return toast("Base URL harus https")
        save()
        prompt.setText(""); prompt.isEnabled = false
        stopped = false
        append(chat, "\nKamu: $q\n")
        val open = file?.let { "File yang sedang dibuka: ${it.relativeTo(root).path}." } ?: ""
        val user = JSONObject().put("role", "user").put("content", q)
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content",
            "Kamu agent coding di HP Android. Pakai alat untuk melihat, membaca, menulis file dan menjalankan perintah; jangan menebak isi proyek. run_command berjalan di bash Ubuntu (proot), cwd /root/workspace, penyimpanan HP di /sdcard. Paket bisa dipasang dengan apt-get -y. $open"))
        for (i in maxOf(0, history.length() - 10) until history.length()) messages.put(history.get(i))
        messages.put(user)
        val tools = JSONArray()
            .put(tool("list_files", "Daftar semua file di workspace"))
            .put(tool("read_file", "Baca file", "path"))
            .put(tool("write_file", "Buat atau timpa file dengan isi lengkap", "path", "content"))
            .put(tool("run_command", "Jalankan perintah shell di workspace", "command"))
        thread {
            val result = runCatching {
                var answer: String? = null
                var step = 0
                while (answer == null && !stopped && step++ < 20) {
                    val reply = request(url, key, JSONObject().put("model", model).put("messages", messages).put("tools", tools))
                    messages.put(reply)
                    val calls = reply.optJSONArray("tool_calls")
                    if (calls == null || calls.length() == 0) answer = if (reply.isNull("content")) "" else reply.getString("content")
                    else for (n in 0 until calls.length()) {
                        val call = calls.getJSONObject(n)
                        val f = call.getJSONObject("function")
                        val name = f.getString("name")
                        runOnUiThread { append(chat, "• $name\n") }
                        val output = if (stopped) "Dibatalkan user" else runCatching { execute(name, JSONObject(f.optString("arguments").ifBlank { "{}" })) }
                            .getOrElse { "Error: ${it.message}" }
                        messages.put(JSONObject().put("role", "tool").put("tool_call_id", call.getString("id")).put("content", output.take(30000)))
                    }
                }
                answer ?: if (stopped) "Dihentikan." else "Berhenti setelah 20 langkah. Ketik \"lanjut\" kalau perlu."
            }
            runOnUiThread {
                prompt.isEnabled = true
                result.onSuccess {
                    lastReply = it
                    history.put(user).put(JSONObject().put("role", "assistant").put("content", it))
                    append(chat, "\nAgent: $it\n")
                }.onFailure { append(chat, "\nGagal: ${it.message}\n") }
            }
        }
    }
    private fun applyReply() {
        val code = Regex("```[^\\n]*\\n([\\s\\S]*?)```").find(lastReply)?.groupValues?.get(1)
        val target = file
        if (code == null || target == null) return toast("Butuh file terbuka & blok kode")
        AlertDialog.Builder(this).setTitle("Timpa ${target.name}?").setMessage(code.take(1500))
            .setPositiveButton("Terapkan") { _, _ -> editor.setText(code); save(); show(1) }
            .setNegativeButton("Batal", null).show()
    }

    override fun onPause() { if (::editor.isInitialized) save(); super.onPause() }
}
