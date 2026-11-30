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
data class Target(val name: String, val paths: List<String>)

class MainActivity : Activity() {
    private val cacheTargets = listOf(
        Target("Internal app cache", listOf("/data/data/*/cache", "/data/user_de/0/*/cache")),
        Target("External app cache", listOf("/data/media/0/Android/data/*/cache")),
        Target("Temporary files", listOf("/data/local/tmp")),
        Target("System logs", listOf("/data/log", "/data/logger")),
        Target("Dropbox reports", listOf("/data/system/dropbox")),
        Target("Tombstones", listOf("/data/tombstones")),
        Target("ANR traces", listOf("/data/anr")),
        Target("Gallery thumbnails", listOf("/data/media/0/DCIM/.thumbnails"))
    )
    private val art = Target("ART/Dalvik cache", listOf("/data/dalvik-cache"))

    private val buttons = mutableListOf<Button>()
    private lateinit var status: TextView
    private lateinit var total: TextView
    private lateinit var details: LinearLayout
    private lateinit var artSize: TextView

    private val bg = Color.parseColor("#0B111C")
    private val card = Color.parseColor("#161F30")
    private val accent = Color.parseColor("#2DD4BF")
    private val muted = Color.parseColor("#94A3B8")
    private val warn = Color.parseColor("#FB7185")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 22) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun spaced(top: Int = 14) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun label(value: String, sp: Float, color: Int) = TextView(this).apply { text = value; textSize = sp; setTextColor(color) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun button(parent: LinearLayout, name: String, color: Int, action: () -> Unit) {
        val b = Button(this).apply {
            text = name; isAllCaps = false; textSize = 16f; setTextColor(bg); typeface = Typeface.DEFAULT_BOLD
            background = rounded(color, 14); stateListAnimator = null; setOnClickListener { action() }
        }
        buttons.add(b); parent.addView(b, spaced())
    }

    private fun section(root: LinearLayout, title: String, info: String) = column().also { c ->
        c.background = rounded(card); c.setPadding(dp(18), dp(18), dp(18), dp(18))
        c.addView(label(title, 18f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD })
        c.addView(label(info, 13f, muted), spaced(4))
        root.addView(c, spaced())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = column().apply { setPadding(dp(20), dp(20), dp(20), dp(20)) }
        root.addView(label("CacheSweep", 26f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD })

        val circle = column().apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(card); setStroke(dp(8), accent) }
        }
        total = label("--", 34f, Color.WHITE).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        circle.addView(total)
        circle.addView(label("cache found", 13f, muted).apply { gravity = Gravity.CENTER })
        root.addView(circle, LinearLayout.LayoutParams(dp(200), dp(200)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(20) })
        status = label("Root access required", 14f, muted).apply { gravity = Gravity.CENTER }
        root.addView(status, spaced())
        button(root, "Scan", accent) { scan() }

        val cache = section(root, "Cache Clean", "App cache, logs, crash reports and thumbnails")
        details = column()
        cache.addView(details)
        button(cache, "Clean cache", accent) { confirm("Clean cache?", "App cache, temp files, logs, crash reports and thumbnails will be deleted.", cacheTargets) }

        val dalvik = section(root, art.name, "Risky: apps may open slowly. Reboot after cleaning.")
        artSize = label("", 15f, Color.WHITE)
        dalvik.addView(artSize, spaced(8))
        button(dalvik, "Clean ART/Dalvik", warn) { confirm("Clean ART/Dalvik cache?", "Back up first. Reboot right after; the next boot may be slow.", listOf(art)) }

        val trim = section(root, "FSTRIM", "Trims unused storage blocks")
        button(trim, "Run FSTRIM", Color.parseColor("#A5B4FC")) { task("Trimming...") {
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

    private fun size(t: Target) =
        su("du -csk ${t.paths.joinToString(" ")} 2>/dev/null | tail -n1").second.split(Regex("\\s+")).first().toLongOrNull() ?: 0L

    private fun scan() = task("Scanning...") {
        if (!su("id").second.contains("uid=0")) return@task ({ status.text = "Root access not available" })
        val sizes = cacheTargets.map { size(it) }
        val artKb = size(art)
        ({
            details.removeAllViews()
            cacheTargets.forEachIndexed { i, t ->
                val row = LinearLayout(this)
                row.addView(label(t.name, 14f, muted), LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(label(format(sizes[i]), 14f, Color.WHITE))
                details.addView(row, spaced(10))
            }
            total.text = format(sizes.sum())
            artSize.text = "Size: ${format(artKb)}"
            status.text = "Scan complete"
        })
    }

    private fun confirm(title: String, message: String, chosen: List<Target>) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Delete") { _, _ -> task("Cleaning...") {
                val failed = chosen.filter { t -> !t.paths.map { su("rm -rf $it/*").first }.all { it } }
                ({ status.text = if (failed.isEmpty()) "Done. Scan again to verify."
                    else "Failed: " + failed.joinToString { it.name } })
            } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun format(kb: Long) = if (kb >= 1048576) "%.2f GB".format(kb / 1048576.0) else if (kb >= 1024) "%.1f MB".format(kb / 1024.0) else "$kb KB"
}
