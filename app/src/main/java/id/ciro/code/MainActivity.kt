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
import java.util.concurrent.CountDownLatch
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
        val term = column(scroll(termOut), boxed(cmd), bar(action("term", "Ubuntu", GREEN) { startActivity(android.content.Intent(this, LinuxActivity::class.java)) }, action("refresh", "Restart") { startShell() }, action("trash", "Bersihkan") { termOut.text = "" }))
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

    private fun allowed(title: String, detail: String): Boolean {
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
                val p = ProcessBuilder("/system/bin/sh", "-c", command).directory(root).redirectErrorStream(true).start()
                p.outputStream.close()
                val out = StringBuffer()
                val reader = thread(isDaemon = true) {
                    runCatching {
                        val r = p.inputStream.reader(); val b = CharArray(2048)
                        while (true) { val n = r.read(b); if (n < 0) break; if (out.length < 8000) out.append(b, 0, n) }
                    }
                }
                reader.join(30000)
                val done = !reader.isAlive
                if (!done) p.destroy()
                val text = out.toString()
                runOnUiThread { append(termOut, "[agent] $ $command\n$text\n") }
                (if (done) "exit ${p.waitFor()}" else "timeout 30 detik") + "\n" + text
            }
        }
        else -> "Alat tidak dikenal"
    }

    private fun request(url: String, key: String, body: JSONObject): JSONObject {
        val c = URL("$url/chat/completions").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 20000; c.readTimeout = 120000
        c.setRequestProperty("Authorization", "Bearer $key")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}: ${c.errorStream?.bufferedReader()?.readText()?.take(300)}")
        return JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    }

    private fun ask(prompt: EditText) {
        val q = prompt.text.toString().trim()
        val key = prefs.getString("key", "")!!
        val url = prefs.getString("url", "https://routerai.ru/api/v1")!!
        val model = prefs.getString("model", "anthropic/claude-sonnet-5")!!
        if (q.isEmpty() || !prompt.isEnabled) return
        if (key.isEmpty()) return settings()
        if (!url.startsWith("https://")) return toast("Base URL harus https")
        save()
        prompt.setText(""); prompt.isEnabled = false
        append(chat, "\nKamu: $q\n")
        val open = file?.let { "File yang sedang dibuka: ${it.relativeTo(root).path}." } ?: ""
        val user = JSONObject().put("role", "user").put("content", q)
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content",
            "Kamu agent coding di HP Android. Pakai alat untuk melihat, membaca, menulis file dan menjalankan perintah; jangan menebak isi proyek. Shell-nya /system/bin/sh tanpa root; node, python, git umumnya tidak ada. $open"))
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
                while (answer == null && step++ < 8) {
                    val reply = request(url, key, JSONObject().put("model", model).put("messages", messages).put("tools", tools))
                    messages.put(reply)
                    val calls = reply.optJSONArray("tool_calls")
                    if (calls == null || calls.length() == 0) answer = if (reply.isNull("content")) "" else reply.getString("content")
                    else for (n in 0 until calls.length()) {
                        val call = calls.getJSONObject(n)
                        val f = call.getJSONObject("function")
                        val name = f.getString("name")
                        runOnUiThread { append(chat, "• $name\n") }
                        val output = runCatching { execute(name, JSONObject(f.optString("arguments").ifBlank { "{}" })) }
                            .getOrElse { "Error: ${it.message}" }
                        messages.put(JSONObject().put("role", "tool").put("tool_call_id", call.getString("id")).put("content", output.take(30000)))
                    }
                }
                answer ?: "Berhenti setelah 8 langkah. Ketik \"lanjut\" kalau perlu."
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
