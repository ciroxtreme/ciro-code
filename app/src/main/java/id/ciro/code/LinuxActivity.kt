package id.ciro.code

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

@SuppressLint("StaticFieldLeak")
private object Client : TerminalSessionClient {
    var view: TerminalView? = null
    var session: TerminalSession? = null
    override fun onTextChanged(changedSession: TerminalSession) { view?.onScreenUpdated() }
    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onSessionFinished(finishedSession: TerminalSession) { view?.onScreenUpdated() }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clip = view?.context?.getSystemService(ClipboardManager::class.java)
        clip?.setPrimaryClip(ClipData.newPlainText("terminal", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession) {
        val clip = view?.context?.getSystemService(ClipboardManager::class.java)
        clip?.primaryClip?.getItemAt(0)?.text?.let { session.emulator?.paste(it.toString()) }
    }
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null
    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}

class UbuntuPane(private val host: Activity) : TerminalViewClient {
    private lateinit var term: TerminalView
    private lateinit var status: TextView
    private var ctrl = false
    private var size = 30

    lateinit var view: LinearLayout
    private var preparing = false
    private var startup: String? = null

    fun openWith(command: String) {
        if (preparing) return
        startup = command
        restart()
    }

    init { build() }

    private fun build() = with(host) {
        size = (13 * resources.displayMetrics.scaledDensity).toInt()
        status = TextView(this).apply { setTextColor(Color.parseColor("#8b98ad")); setPadding(24, 4, 24, 4) }
        term = TerminalView(this, null).apply {
            setTerminalViewClient(this@UbuntuPane); setTextSize(size)
            setTypeface(Typeface.createFromAsset(assets, "mono.ttf"))
            isFocusable = true; isFocusableInTouchMode = true
        }
        val keys = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row = LinearLayout(this)
        fun newRow() { row = LinearLayout(this); keys.addView(row) }
        fun key(label: String, tap: () -> Unit) = Button(this).apply {
            text = label; typeface = Typeface.createFromAsset(assets, "mono.ttf"); setAllCaps(false)
            setTextColor(Color.WHITE); setBackgroundColor(Color.parseColor("#1a2231")); setPadding(0, 0, 0, 0); setOnClickListener { tap() }
            row.addView(this, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(3, 3, 3, 3) })
        }
        newRow()
        key("ESC") { send("\u001b"); release() }
        key("TAB") { send(if (shift) "\u001b[Z" else "\t"); release() }
        ctrlKey = key("CTRL") { ctrl = !ctrl; mark() }
        altKey = key("ALT") { alt = !alt; mark() }
        shiftKey = key("SHIFT") { shift = !shift; mark() }
        newRow()
        key("HOME") { arrow('H') }; key("END") { arrow('F') }
        key("←") { arrow('D') }; key("↑") { arrow('A') }; key("↓") { arrow('B') }; key("→") { arrow('C') }
        view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
            addView(status); addView(term, LinearLayout.LayoutParams(-1, 0, 1f)); addView(keys)
        }
        Client.view = term
    }

    fun send(s: String) { Client.session?.write(s) }

    private var alt = false
    private var shift = false
    private lateinit var ctrlKey: Button
    private lateinit var altKey: Button
    private lateinit var shiftKey: Button

    private fun mark() {
        listOf(ctrlKey to ctrl, altKey to alt, shiftKey to shift).forEach { (button, on) ->
            button.setBackgroundColor(Color.parseColor(if (on) "#2ea043" else "#1a2231"))
        }
    }
    private fun release() { ctrl = false; alt = false; shift = false; mark() }
    private fun arrow(code: Char) {
        val mod = 1 + (if (shift) 1 else 0) + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)
        send(if (mod == 1) "\u001b[$code" else "\u001b[1;$mod$code")
        release()
    }

    fun open() {
        val old = Client.session
        if (old != null) { term.attachSession(old); term.onScreenUpdated() }
        else if (!preparing) { host.askStorage(); prepare() }
    }

    fun restart() {
        Client.session?.finishIfRunning(); Client.session = null
        open()
    }

    private fun Activity.askStorage() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            val p = "android.permission.WRITE_EXTERNAL_STORAGE"
            if (checkSelfPermission(p) != 0) requestPermissions(arrayOf(p, "android.permission.READ_EXTERNAL_STORAGE"), 1)
        } else if (!android.os.Environment.isExternalStorageManager()) {
            android.app.AlertDialog.Builder(this).setTitle("Akses semua file?")
                .setMessage("Ubuntu dan AI di dalamnya bisa membaca, mengubah, dan menghapus file di penyimpanan internal (/sdcard). Isi yang dibaca AI terkirim ke server model.")
                .setPositiveButton("Buka pengaturan") { _, _ ->
                    startActivity(android.content.Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", android.net.Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Nanti", null).show()
        }
    }

    private fun prepare() {
        preparing = true
        status.text = "Menyiapkan…"
        thread { with(host) {
            val result = runCatching {
                val tools = File(filesDir, "proot").apply { mkdirs() }
                assets.list("proot")!!.forEach { name ->
                    val out = File(tools, name)
                    assets.open("proot/$name").use { i -> out.outputStream().use { i.copyTo(it) } }
                    out.setExecutable(true)
                }
                val rootfs = File(filesDir, "ubuntu")
                val archive = File(filesDir, "ubuntu.tar.gz")
                if (!rootfs.exists()) {
                    val (hash, url) = assets.open("ubuntu.txt").bufferedReader().readText().trim().split(" ")
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    URL(url).openStream().use { input ->
                        archive.outputStream().use { out ->
                            val buf = ByteArray(65536)
                            var shown = -1L
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                out.write(buf, 0, n); digest.update(buf, 0, n); total += n
                                val mb = total shr 20
                                if (mb != shown) { shown = mb; runOnUiThread { status.text = "Mengunduh Ubuntu… $mb MB" } }
                            }
                        }
                    }
                    check(digest.digest().joinToString("") { "%02x".format(it) } == hash) { "Checksum tidak cocok" }
                }
                val workspace = File(filesDir, "workspace").apply { mkdirs() }
                File(filesDir, "start.sh").apply { writeText(script(tools, rootfs, archive, workspace)) }
            }
            runOnUiThread {
                preparing = false
                result.onSuccess { start(it) }.onFailure { status.text = "Gagal: ${it.message}. Tekan muat ulang." }
            }
        } }
    }

    private fun startShellArgs(): String {
        val c = startup ?: return "--login"
        startup = null
        return "-i -c '" + "$c; exec /bin/bash --login".replace("'", "'\\''") + "'"
    }

    private fun Activity.script(tools: File, rootfs: File, archive: File, workspace: File): String {
        val tmp = File(cacheDir, "proot").apply { mkdirs() }
        val r = rootfs.path
        return """
export LD_LIBRARY_PATH='${tools.path}' PROOT_LOADER='${tools.path}/loader' PROOT_TMP_DIR='${tmp.path}'
P='${tools.path}/proot'
if [ ! -d '$r' ]; then
  echo 'Mengekstrak Ubuntu…'
  rm -rf '$r.tmp'; mkdir -p '$r.tmp'
  "${'$'}P" --link2symlink -0 /system/bin/tar -xzf '${archive.path}' -C '$r.tmp' --exclude='dev/*' || { echo 'Ekstrak gagal'; exit 1; }
  printf 'nameserver 8.8.8.8\nnameserver 1.1.1.1\n' > '$r.tmp/etc/resolv.conf'
  echo 'APT::Sandbox::User "root";' > '$r.tmp/etc/apt/apt.conf.d/99ciro'
  mv '$r.tmp' '$r'; rm -f '${archive.path}'
fi
mkdir -p '$r/root/workspace'
unset LD_PRELOAD
exec "${'$'}P" --kill-on-exit --link2symlink -0 -r '$r' -b /dev -b /proc -b /sys -b '$r/tmp:/dev/shm' -b '${workspace.path}:/root/workspace' -b /storage/emulated/0:/sdcard -w /root/workspace /usr/bin/env -i HOME=/root TERM=xterm-256color LANG=C.UTF-8 PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin /bin/bash ${startShellArgs()}
"""
    }

    private fun start(script: File) = with(host) {
        status.text = ""
        val env = System.getenv().map { "${it.key}=${it.value}" }.toTypedArray()
        val session = TerminalSession("/system/bin/sh", filesDir.path, arrayOf("sh", script.path), env, 3000, Client)
        Client.session = session
        term.attachSession(session)
        term.requestFocus()
    }

    override fun onSingleTapUp(e: MotionEvent) {
        term.requestFocus()
        host.getSystemService(InputMethodManager::class.java).showSoftInput(term, 0)
    }
    override fun onScale(scale: Float): Float {
        if (scale < 0.9f || scale > 1.1f) { size = (size + if (scale > 1f) 2 else -2).coerceIn(16, 72); term.setTextSize(size); return 1f }
        return scale
    }
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ENTER && !session.isRunning) { Client.session = null; open(); return true }
        return false
    }
    override fun readControlKey(): Boolean { val c = ctrl; if (c) { ctrl = false; mark() }; return c }
    override fun readAltKey(): Boolean { val a = alt; if (a) { alt = false; mark() }; return a }
    override fun readShiftKey(): Boolean { val v = shift; if (v) { shift = false; mark() }; return v }
    override fun readFnKey() = false
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() {}
    override fun logError(tag: String?, message: String?) {}
    override fun logWarn(tag: String?, message: String?) {}
    override fun logInfo(tag: String?, message: String?) {}
    override fun logDebug(tag: String?, message: String?) {}
    override fun logVerbose(tag: String?, message: String?) {}
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {}
    override fun logStackTrace(tag: String?, e: Exception?) {}
}

fun ubuntuProcess(context: android.content.Context, command: String): Process {
    val files = context.filesDir.path
    val rootfs = File(files, "ubuntu")
    check(rootfs.exists()) { "Ubuntu belum terpasang. Buka tab Terminal dulu." }
    val tmp = File(context.cacheDir, "proot").apply { mkdirs() }
    val args = mutableListOf("$files/proot/proot", "--kill-on-exit", "--link2symlink", "-0", "-r", rootfs.path,
        "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "${rootfs.path}/tmp:/dev/shm", "-b", "$files/workspace:/root/workspace",
        "-b", "/storage/emulated/0:/sdcard", "-w", "/root/workspace", "/usr/bin/env", "-i", "HOME=/root", "LANG=C.UTF-8",
        "GIT_TERMINAL_PROMPT=0", "DEBIAN_FRONTEND=noninteractive", "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "/bin/bash", "-c", command)
    val builder = ProcessBuilder(args).redirectErrorStream(true)
    builder.environment().apply {
        put("LD_LIBRARY_PATH", "$files/proot"); put("PROOT_LOADER", "$files/proot/loader"); put("PROOT_TMP_DIR", tmp.path)
        remove("LD_PRELOAD")
    }
    return builder.start().also { it.outputStream.close() }
}
