package com.example.cachesweep

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*

/** Paths are fixed constants; user input never reaches the root shell. */
data class Target(val name: String, val path: String, val safe: Boolean = true)

class MainActivity : Activity() {
    private val targets = listOf(
        Target("Internal app cache", "/data/data/*/cache /data/user_de/0/*/cache"),
        Target("External app cache", "/data/media/0/Android/data/*/cache"),
        Target("Temporary files", "/data/local/tmp", false),
        Target("Log", "/data/log"),
        Target("Logger", "/data/logger"),
        Target("Dropbox reports", "/data/system/dropbox"),
        Target("Tombstones", "/data/tombstones"),
        Target("ANR traces", "/data/anr"),
        Target("Usage stats (erases history)", "/data/system/usagestats", false),
        Target("Gallery thumbnails", "/data/media/0/DCIM/.thumbnails"),
        Target("LOST.DIR (recovered files)", "/data/media/0/LOST.DIR", false),
        Target("Partition cache (risky)", "/cache", false),
        Target("ART/Dalvik cache (risky, reboot after)", "/data/dalvik-cache", false)
    )
    private val boxes = mutableListOf<CheckBox>()
    private val buttons = mutableListOf<Button>()
    private lateinit var status: TextView

    private val accent = Color.parseColor("#2DD4BF")
    private val card = Color.parseColor("#1A2332")
    private lateinit var total: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(18).toFloat() }
    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        val bg = Color.parseColor("#0B111C")
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(20)) }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = rounded(card); setPadding(dp(16), dp(28), dp(16), dp(28))
        }
        hero.addView(label("CacheSweep", 16f, Color.LTGRAY))
        total = label("--", 44f, accent).apply { typeface = Typeface.DEFAULT_BOLD }
        hero.addView(total)
        status = label("Tap Scan (root required)", 14f, Color.LTGRAY)
        hero.addView(status)
        root.addView(hero)
        targets.forEach { t ->
            val box = CheckBox(this).apply {
                text = t.name; isChecked = t.safe; textSize = 15f; setTextColor(Color.WHITE)
                buttonTintList = ColorStateList.valueOf(accent)
                background = rounded(card); setPadding(dp(10), dp(14), dp(10), dp(14))
            }
            boxes.add(box); root.addView(box, spaced())
        }
        fun button(name: String, color: Int, action: () -> Unit) {
            val b = Button(this).apply {
                text = name; isAllCaps = false; textSize = 16f; setTextColor(bg)
                background = rounded(color); setOnClickListener { action() }
            }
            buttons.add(b); root.addView(b, spaced())
        }
        button("Scan", accent) { scan() }
        button("Clean selected", Color.parseColor("#FBBF24")) { confirmClean() }
        button("FSTRIM", Color.LTGRAY) { task("Trimming...") {
            val ok = listOf("/data", "/cache").map { su("fstrim -v $it").first }.any { it }
            ({ status.text = if (ok) "Trim completed" else "Trim failed" })
        } }
        setContentView(ScrollView(this).apply { setBackgroundColor(bg); fitsSystemWindows = true; addView(root) })
    }

    /** Global mount namespace, so other apps' folders are visible. */
    private val suArgs: List<String> by lazy {
        if (run(listOf("su", "-mm"), "id").second.contains("uid=0")) listOf("su", "-mm") else listOf("su")
    }

    private fun su(command: String) = run(suArgs, command)

    /** Returns (success, output). */
    private fun run(args: List<String>, command: String): Pair<Boolean, String> = try {
        val p = ProcessBuilder(args).redirectErrorStream(true).start()
        p.outputStream.bufferedWriter().use { it.write("$command\nexit\n") }
        val out = p.inputStream.bufferedReader().readText().trim()
        Pair(p.waitFor() == 0, out)
    } catch (e: Exception) { Pair(false, e.message ?: "su not found") }

    /** Runs work off the UI thread; work returns the UI update. */
    private fun task(message: String, work: () -> (() -> Unit)) {
        status.text = message
        buttons.forEach { it.isEnabled = false }
        Thread {
            val update = work()
            runOnUiThread { update(); buttons.forEach { it.isEnabled = true } }
        }.start()
    }

    private fun scan() = task("Scanning...") {
        if (!su("id").second.contains("uid=0")) return@task ({ status.text = "Root access not available" })
        val sizes = targets.map { t ->
            su("du -csk ${t.path} 2>/dev/null | tail -n1").second.split(Regex("\\s+")).first().toLongOrNull() ?: 0L
        }
        ({
            sizes.forEachIndexed { i, kb -> boxes[i].text = "${targets[i].name}  •  ${format(kb)}" }
            total.text = format(sizes.sum())
            status.text = "Found in all listed items"
        })
    }

    private fun confirmClean() {
        val chosen = targets.filterIndexed { i, _ -> boxes[i].isChecked }
        if (chosen.isEmpty()) { status.text = "Nothing selected"; return }
        AlertDialog.Builder(this)
            .setTitle("Delete permanently?")
            .setMessage(chosen.joinToString("\n") { "• ${it.name}" })
            .setPositiveButton("Delete") { _, _ -> task("Cleaning...") {
                val failed = chosen.filter { t -> !t.path.split(" ").all { su("rm -rf $it/*").first } }
                ({ status.text = if (failed.isEmpty()) "Done. Scan again to verify."
                    else "Failed: " + failed.joinToString { it.name } })
            } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun format(kb: Long) = if (kb >= 1048576) "%.2f GB".format(kb / 1048576.0) else if (kb >= 1024) "%.1f MB".format(kb / 1024.0) else "$kb KB"
}
