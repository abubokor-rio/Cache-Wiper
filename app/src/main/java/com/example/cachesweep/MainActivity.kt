package com.example.cachesweep

import android.app.Activity
import android.animation.ObjectAnimator
import android.os.Bundle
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
        Target("Gallery thumbnails", listOf("/data/media/0/DCIM/.thumbnails")),
        Target("Usage stats", listOf("/data/system/usagestats")),
        Target("Partition cache", listOf("/cache"))
    )
    private val art = Target("ART/Dalvik cache", listOf("/data/dalvik-cache"))

    private val buttons = mutableListOf<Button>()
    private lateinit var status: TextView
    private lateinit var total: TextView
    private lateinit var pulse: ObjectAnimator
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
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color, Color.argb(255, Color.red(color) * 3 / 4, Color.green(color), Color.blue(color)))
            ).apply { cornerRadius = dp(26).toFloat() }
            stateListAnimator = null; setOnClickListener { action() }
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
        root.addView(label("CacheSweep", 28f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER })
        root.addView(label("Fast root cleaner", 13f, accent).apply { gravity = Gravity.CENTER }, spaced(2))

        val circle = column().apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#1E3A46"), card)
            ).apply { shape = GradientDrawable.OVAL; setStroke(dp(8), accent) }
        }
        total = label("--", 34f, Color.WHITE).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        circle.addView(total)
        circle.addView(label("cache found", 13f, muted).apply { gravity = Gravity.CENTER })
        root.addView(circle, LinearLayout.LayoutParams(dp(200), dp(200)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(20) })
        pulse = ObjectAnimator.ofFloat(circle, "alpha", 1f, 0.45f).apply {
            duration = 650; repeatCount = ObjectAnimator.INFINITE; repeatMode = ObjectAnimator.REVERSE
        }
        status = label("Root access required", 14f, muted).apply { gravity = Gravity.CENTER }
        root.addView(status, spaced())
        button(root, "Scan", accent) { scan() }

        val cache = section(root, "Cache Clean", "App cache, logs, reports and other junk")
        button(cache, "Clean cache", accent) { clean(cacheTargets) }

        val dalvik = section(root, art.name, "Reboot after cleaning. Next boot may be slow.")
        artSize = label("", 15f, Color.WHITE)
        dalvik.addView(artSize, spaced(8))
        button(dalvik, "Clean ART/Dalvik", warn) { clean(listOf(art)) }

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
        pulse.start()
        Thread {
            val update = work()
            runOnUiThread { pulse.end(); (pulse.target as? android.view.View)?.alpha = 1f; update(); buttons.forEach { it.isEnabled = true } }
        }.start()
    }

    private fun size(t: Target) =
        su("du -csk ${t.paths.joinToString(" ")} 2>/dev/null | tail -n1").second.split(Regex("\\s+")).first().toLongOrNull() ?: 0L

    private fun hasRoot() = su("id").second.contains("uid=0")

    /** Measures sizes (background thread) and returns the UI update. */
    private fun measure(message: String): () -> Unit {
        val cacheKb = cacheTargets.sumOf { size(it) }
        val artKb = size(art)
        return {
            total.text = format(cacheKb)
            artSize.text = "Size: ${format(artKb)}"
            status.text = message
        }
    }

    private fun scan() = task("Scanning...") {
        if (!hasRoot()) ({ status.text = "Root access not available" }) else measure("Scan complete")
    }

    /** Deletes immediately, then rescans automatically. */
    private fun clean(chosen: List<Target>) = task("Cleaning...") {
        if (!hasRoot()) return@task ({ status.text = "Root access not available" })
        val before = chosen.sumOf { size(it) }
        val failed = chosen.filter { t -> !t.paths.map { su("rm -rf $it/*").first }.all { it } }
        val freed = maxOf(0L, before - chosen.sumOf { size(it) })
        measure(if (failed.isEmpty()) "Done! Freed ${format(freed)}"
            else "Freed ${format(freed)}. Some failed: " + failed.joinToString { it.name })
    }

    private fun format(kb: Long) = if (kb >= 1048576) "%.2f GB".format(kb / 1048576.0) else if (kb >= 1024) "%.1f MB".format(kb / 1024.0) else "$kb KB"
}
