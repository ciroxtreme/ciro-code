package id.ciro.code

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

private val BG = Color.parseColor("#0d1117")
private val PANEL = Color.parseColor("#151b26")
private val TEXT = Color.parseColor("#e6edf3")
private val MUTED = Color.parseColor("#8b98ad")
private val CARD = Color.parseColor("#1a2231")
private val BLUE = Color.parseColor("#58a6ff")
private val GREEN = Color.parseColor("#2ea043")

class MainActivity : Activity() {
    private val root by lazy { File(filesDir, "workspace").apply { mkdirs() } }
    private val prefs by lazy { getSharedPreferences("router", MODE_PRIVATE) }
    private lateinit var dir: File
    private var file: File? = null

    private lateinit var fileList: LinearLayout
    private lateinit var editor: EditText
    private lateinit var termOut: TextView
    private lateinit var chat: TextView
    private lateinit var pages: List<View>
    private val tabs = mutableListOf<TextView>()
    private lateinit var heading: TextView
    private val history = JSONArray()
    private var lastReply = ""
    private var shell: Process? = null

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
        termOut = output().apply { typeface = Typeface.MONOSPACE }
        chat = output().apply { text = "Halo! Atur RouterAI lewat tombol ⚙, lalu tanya apa saja.\n" }

        val files = column(bar(action("plus", "File baru") { newEntry(false) }, action("files", "Folder baru") { newEntry(true) }), scroll(fileList))
        val cmd = input("ketik perintah…").apply {
            typeface = mono; setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, _, _ -> run(text.toString()); setText(""); true }
        }
        termOut.typeface = mono; termOut.textSize = 13f; editor.typeface = mono
        val term = column(scroll(termOut), boxed(cmd), bar(action("refresh", "Restart") { startShell() }, action("trash", "Bersihkan") { termOut.text = "" }))
        val prompt = input("Suruh agent ngapain?")
        val agent = column(scroll(chat), boxed(prompt), bar(
            action("send", "Kirim", GREEN) { ask(prompt) },
            action("check", "Terapkan ke file") { applyReply() }))

        pages = listOf(files, editor, agent, term)
        val body = FrameLayout(this).apply { pages.forEach { addView(it, -1, -1) } }
        heading = label("ciro-code", 17f, bold)
        val header = LinearLayout(this).apply {
            setBackgroundColor(PANEL); setGravity(16); setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(ImageView(context).apply { setImageResource(res("app")); clipToOutline = true; background = round(GREEN) }, dp(34), dp(34))
            addView(heading.apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconButton("save") { save(); toast("Tersimpan") }, dp(44), dp(44))
            addView(iconButton("gear") { settings() }, dp(44), dp(44))
            addView(action("play", "Run", GREEN) { runFile() }, -2, dp(40))
        }
        val nav = bar(*listOf("Files" to "files", "Code" to "code", "Agent" to "bot", "Terminal" to "term").mapIndexed { i, item ->
            label(item.first, 11f, bold).apply {
                setGravity(17); setPadding(0, dp(6), 0, dp(4)); setOnClickListener { show(i) }
                setCompoundDrawablesWithIntrinsicBounds(0, res("ic_" + item.second), 0, 0)
                tabs.add(this)
            }
        }.toTypedArray())
        setContentView(column().apply {
            setBackgroundColor(BG)
            addView(header); addView(body, LinearLayout.LayoutParams(-1, 0, 1f)); addView(nav)
        })
        startShell(); listFiles(); show(0)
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
    }

    private fun listFiles() {
        fileList.removeAllViews()
        fun item(name: String, icon: String, color: Int, onTap: () -> Unit) = fileList.addView(label(name, 15f, ui).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12)); compoundDrawablePadding = dp(12); setGravity(16)
            setCompoundDrawablesWithIntrinsicBounds(res("ic_$icon"), 0, 0, 0)
            compoundDrawables[0]?.mutate()?.setTint(color)
            setOnClickListener { onTap() }
        })
        if (dir != root) item("..", "up", MUTED) { dir = dir.parentFile!!; listFiles() }
        dir.listFiles().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name })).forEach { f ->
            item(f.name, if (f.isDirectory) "files" else "file", if (f.isDirectory) BLUE else MUTED) {
                if (f.isDirectory) { dir = f; listFiles() } else open(f)
            }
        }
    }
    private fun open(f: File) {
        if (f.length() > 500_000) return toast("File terlalu besar")
        save(); file = f; heading.text = f.name; editor.setText(f.readText()); show(1)
    }
    private fun save() { file?.writeText(editor.text.toString()) }
    private fun newEntry(folder: Boolean) {
        val name = input("nama")
        AlertDialog.Builder(this).setTitle(if (folder) "Folder baru" else "File baru").setView(name)
            .setPositiveButton("Buat") { _, _ ->
                val f = File(dir, name.text.toString().trim())
                if (f.parentFile != dir || f.name == ".." || f.exists()) toast("Nama tidak valid / sudah ada")
                else { if (folder) f.mkdir() else f.createNewFile(); listFiles() }
            }.show()
    }

    private fun startShell() {
        shell?.destroy()
        val p = ProcessBuilder("/system/bin/sh").directory(root).redirectErrorStream(true).start()
        shell = p
        append(termOut, "[shell HP siap · ${root.name}]\n")
        thread {
            val buf = CharArray(2048)
            val reader = p.inputStream.reader()
            try {
                while (true) {
                    val n = reader.read(buf); if (n < 0) break
                    val s = String(buf, 0, n)
                    runOnUiThread {
                        append(termOut, s)
                        if (termOut.length() > 20000) termOut.text = termOut.text.takeLast(10000)
                    }
                }
            } catch (_: java.io.IOException) { }
        }
    }
    private fun run(command: String) {
        append(termOut, "$ $command\n")
        try { shell!!.outputStream.apply { write("$command\n".toByteArray()); flush() } }
        catch (_: java.io.IOException) { startShell() }
    }
    private fun runFile() {
        val f = file ?: return toast("Belum ada file")
        save()
        if (f.extension != "sh") return toast("Run baru mendukung file .sh")
        show(3); run("sh '" + f.absolutePath.replace("'", "'\\''") + "'")
    }

    private fun settings() {
        val url = input("Base URL").apply { setText(prefs.getString("url", "https://routerai.ru/api/v1")) }
        val key = input("API key").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        val model = input("Model ID").apply { setText(prefs.getString("model", "anthropic/claude-sonnet-5")) }
        AlertDialog.Builder(this).setTitle("RouterAI").setView(column(url, key, model))
            .setPositiveButton("Simpan") { _, _ ->
                prefs.edit().putString("url", url.text.toString().trim().trimEnd('/'))
                    .putString("key", key.text.toString().trim())
                    .putString("model", model.text.toString().trim()).apply()
            }.show()
    }

    private fun ask(prompt: EditText) {
        val q = prompt.text.toString().trim()
        val key = prefs.getString("key", "")!!
        val url = prefs.getString("url", "https://routerai.ru/api/v1")!!
        val model = prefs.getString("model", "anthropic/claude-sonnet-5")!!
        if (q.isEmpty()) return
        if (key.isEmpty()) return settings()
        if (!url.startsWith("https://")) return toast("Base URL harus https")
        prompt.setText(""); prompt.isEnabled = false
        append(chat, "\nKamu: $q\n…\n")
        val context = file?.let { "\n\nFile terbuka ${it.name}:\n${editor.text.take(30000)}" } ?: ""
        val user = JSONObject().put("role", "user").put("content", q)
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content",
            "Kamu asisten coding. Jika mengubah file, beri isi file LENGKAP dalam satu blok ```.$context"))
        for (i in maxOf(0, history.length() - 10) until history.length()) messages.put(history.get(i))
        messages.put(user)
        thread {
            val result = runCatching {
                val c = URL("$url/chat/completions").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.connectTimeout = 20000; c.readTimeout = 120000
                c.setRequestProperty("Authorization", "Bearer $key")
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("model", model).put("messages", messages).toString().toByteArray()) }
                if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}: ${c.errorStream?.bufferedReader()?.readText()?.take(300)}")
                JSONObject(c.inputStream.bufferedReader().readText())
                    .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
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
    override fun onDestroy() { shell?.destroy(); super.onDestroy() }
}
