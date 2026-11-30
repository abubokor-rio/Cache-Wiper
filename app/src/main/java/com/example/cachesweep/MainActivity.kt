package com.abubokor.cachesweep

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.os.Bundle
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*

/** Paths are fixed constants; user input never reaches the root shell. */
data class Target(val name: String, val paths: List<String>)

/** Meter ring: a smooth arc travels around it while a task is running. */
class RingView(context: Context, private val track: Int, private val color: Int) : View(context) {
    var busy = false
        set(value) { field = value; invalidate() }
    var busyColor = color
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val stroke = 7 * resources.displayMetrics.density
        paint.strokeWidth = stroke
        box.set(stroke, stroke, width - stroke, height - stroke)
        paint.color = if (busy) track else color
        canvas.drawOval(box, paint)
        if (busy) {
            paint.color = busyColor
            canvas.drawArc(box, (System.currentTimeMillis() % 1100) * 360f / 1100, 90f, false, paint)
            postInvalidateOnAnimation()
        }
    }
}

/** Power symbol drawn in code, so it does not depend on device fonts. */
class PowerIcon(color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }

    override fun draw(canvas: Canvas) {
        val size = bounds.width().toFloat()
        val center = bounds.exactCenterX()
        val middle = bounds.exactCenterY()
        val r = size * 0.23f
        paint.strokeWidth = size * 0.065f
        canvas.drawArc(RectF(center - r, middle - r, center + r, middle + r), -55f, 290f, false, paint)
        canvas.drawLine(center, middle - r * 1.25f, center, middle - r * 0.15f, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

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
    private lateinit var ring: RingView
    private lateinit var lifetime: TextView
    private var dark = true
    private lateinit var artSize: TextView

    private fun pick(night: String, day: String) = Color.parseColor(if (dark) night else day)
    private val bg get() = pick("#0C0A1D", "#F5F3FF")
    private val card get() = pick("#1B1735", "#FFFFFF")
    private val fg get() = pick("#F5F3FF", "#1E1B4B")
    private val accent get() = pick("#22D3EE", "#7C3AED")
    private val muted get() = pick("#A5A1C8", "#625D84")
    private val warn get() = pick("#FB7185", "#BE123C")
    private val violet get() = pick("#C4B5FD", "#4F46E5")
    private val onButton get() = pick("#0C0A1D", "#FFFFFF")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 18) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), pick("#332C5E", "#DDD6FE"))
    }
    private fun spaced(top: Int = 10) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun label(value: String, sp: Float, color: Int) = TextView(this).apply { text = value; textSize = sp; setTextColor(color) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun blend(a: Int, b: Int) = Color.rgb(
        (Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

    private fun button(parent: LinearLayout, name: String, color: Int, action: () -> Unit) {
        val b = Button(this).apply {
            text = name; isAllCaps = false; textSize = 14f; setTextColor(onButton); typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color, blend(color, pick("#818CF8", "#2563EB")))
            ).apply { cornerRadius = dp(20).toFloat() }
            stateListAnimator = null; setOnClickListener { action() }
        }
        b.minHeight = 0; b.minimumHeight = 0; b.setPadding(0, 0, 0, 0)
        buttons.add(b); parent.addView(b, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(10) })
    }

    private fun section(root: LinearLayout, title: String, info: String) = column().also { c ->
        c.background = rounded(card); c.setPadding(dp(14), dp(12), dp(14), dp(12))
        c.addView(label(title, 15f, fg).apply { typeface = Typeface.DEFAULT_BOLD })
        c.addView(label(info, 12f, muted), spaced(2))
        root.addView(c, spaced())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        dark = getPreferences(MODE_PRIVATE).getBoolean("dark", true)
        buildUi()
    }

    @Suppress("DEPRECATION")
    private fun buildUi() {
        buttons.clear()
        window.decorView.systemUiVisibility = if (dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.statusBarColor = bg
        window.navigationBarColor = if (!dark && android.os.Build.VERSION.SDK_INT < 26) Color.BLACK else pick("#17112E", "#E0F2FE")
        val root = column().apply { setPadding(dp(18), dp(12), dp(18), dp(18)) }
        val header = FrameLayout(this)
        val toggle = Button(this).apply {
            text = if (dark) "\u2600" else "\u263E"; textSize = 18f; setTextColor(fg)
            contentDescription = "Switch light or dark mode"
            background = rounded(card, 19); stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0)
            setOnClickListener { toggleTheme() }
        }
        buttons.add(toggle)
        header.addView(label("CacheSweep", 22f, fg).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, dp(38)))
        header.addView(toggle, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.START))
        val reboot = Button(this).apply {
            text = ""; foreground = PowerIcon(warn)
            contentDescription = "Reboot phone"
            background = rounded(card, 19); stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0)
            setOnClickListener { confirmReboot() }
        }
        buttons.add(reboot)
        header.addView(reboot, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.END))
        root.addView(header)

        val meter = FrameLayout(this)
        ring = RingView(this, pick("#2A2256", "#DDD6FE"), accent)
        meter.addView(ring, FrameLayout.LayoutParams(-1, -1))
        val inner = column().apply { gravity = Gravity.CENTER }
        total = label("--", 28f, fg).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        inner.addView(total)
        inner.addView(label("cache found", 12f, muted).apply { gravity = Gravity.CENTER })
        meter.addView(inner, FrameLayout.LayoutParams(-1, -1))
        root.addView(meter, LinearLayout.LayoutParams(dp(150), dp(150)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(14) })
        status = label("Root access required", 14f, muted).apply { gravity = Gravity.CENTER }
        root.addView(status, spaced())
        button(root, "Scan", accent) { scan() }

        val cache = section(root, "Cache Clean", "App cache, logs, reports and other junk")
        val stat = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(pick("#262047", "#F5F3FF"), 12); setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        stat.addView(label("Total cleaned", 12f, muted), LinearLayout.LayoutParams(0, -2, 1f))
        lifetime = label("", 15f, accent).apply { typeface = Typeface.DEFAULT_BOLD }
        stat.addView(lifetime)
        cache.addView(stat, spaced(8))
        showLifetime()
        button(cache, "Clean cache", accent) { clean(cacheTargets) }

        val dalvik = section(root, art.name, "Reboot after cleaning. Next boot may be slow.")
        artSize = label("", 13f, fg)
        dalvik.addView(artSize, spaced(8))
        button(dalvik, "Clean ART/Dalvik", warn) { clean(listOf(art)) }

        val trim = section(root, "FSTRIM", "Trims unused storage blocks")
        button(trim, "Run FSTRIM", violet) { task("Trimming...") {
            val ok = listOf("/data", "/cache").map { su("fstrim -v $it").first }.any { it }
            ({ status.text = if (ok) "Trim completed" else "Trim failed" })
        } }
        setContentView(ScrollView(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(bg, pick("#17112E", "#E0F2FE"))); fitsSystemWindows = true; addView(root) })
    }

    private val scanColor get() = pick("#60A5FA", "#1D4ED8")
    private val cleanColor get() = pick("#F87171", "#DC2626")

    private fun confirmReboot() {
        AlertDialog.Builder(this)
            .setTitle("Reboot phone?")
            .setMessage("Unsaved work in other apps may be lost.")
            .setPositiveButton("Reboot") { _, _ -> task("Rebooting...") {
                val ok = su("svc power reboot || reboot").first
                ({ if (!ok) status.text = "Reboot failed. Check root access." })
            } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun lifetimeKb() = getPreferences(MODE_PRIVATE).getLong("cacheFreedKb", 0L)

    private fun showLifetime() { lifetime.text = format(lifetimeKb()) }

    private fun toggleTheme() {
        val old = listOf(total, status, artSize).map { it.text }
        dark = !dark
        getPreferences(MODE_PRIVATE).edit().putBoolean("dark", dark).apply()
        buildUi()
        listOf(total, status, artSize).forEachIndexed { i, v -> v.text = old[i] }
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
    private fun task(message: String, color: Int = scanColor, work: () -> (() -> Unit)) {
        status.text = message
        buttons.forEach { it.isEnabled = false }
        ring.busyColor = color
        ring.busy = true
        Thread {
            val update = work()
            runOnUiThread { ring.busy = false; update(); buttons.forEach { it.isEnabled = true } }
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

    private fun scan() = task("Scanning...", scanColor) {
        if (!hasRoot()) ({ status.text = "Root access not available" }) else measure("Scan complete")
    }

    /** Deletes immediately, then rescans automatically. */
    private fun clean(chosen: List<Target>) = task("Cleaning...", cleanColor) {
        if (!hasRoot()) return@task ({ status.text = "Root access not available" })
        val before = chosen.sumOf { size(it) }
        val failed = chosen.filter { t -> !t.paths.map { su("rm -rf $it/* $it/.[!.]* $it/..?*").first }.all { it } }
        val freed = maxOf(0L, before - chosen.sumOf { size(it) })
        if (chosen == cacheTargets) {
            getPreferences(MODE_PRIVATE).edit().putLong("cacheFreedKb", lifetimeKb() + freed).apply()
        }
        runOnUiThread { showLifetime(); status.text = "Re-scanning..."; ring.busyColor = scanColor }
        measure(if (failed.isEmpty()) "Done! Freed ${format(freed)}"
            else "Freed ${format(freed)}. Some failed: " + failed.joinToString { it.name })
    }

    private fun format(kb: Long) = if (kb >= 1048576) "%.2f GB".format(kb / 1048576.0) else if (kb >= 1024) "%.1f MB".format(kb / 1024.0) else "$kb KB"
}
