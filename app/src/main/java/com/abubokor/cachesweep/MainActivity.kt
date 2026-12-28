package com.abubokor.cachesweep

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.os.Bundle
import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.TimeUnit
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*

data class Target(val name: String, val paths: List<String>)

class RingView(context: Context, private val track: Int, private val color: Int) : View(context) {
    var busy = false
        set(value) { field = value; invalidate() }
    var busyColor = color
    var iconColor = color
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val stroke = 7 * resources.displayMetrics.density
        paint.strokeWidth = stroke
        box.set(stroke, stroke, width - stroke, height - stroke)
        paint.color = if (busy) track else color
        canvas.drawOval(box, paint)
        if (busy) {
            paint.color = busyColor
            canvas.drawArc(box, (SystemClock.uptimeMillis() % 1100) * 360f / 1100, 90f, false, paint)
            postInvalidateOnAnimation()
        }
        val cx = width / 2f
        val cy = height / 2f
        val r = width * 0.09f
        iconPaint.strokeWidth = width * 0.018f
        iconPaint.color = iconColor
        if (busy) {
            iconPaint.style = Paint.Style.STROKE
            val a = (SystemClock.uptimeMillis() % 1100) * 360f / 1100
            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), a, 270f, false, iconPaint)
        } else {
            iconPaint.style = Paint.Style.STROKE
            canvas.drawCircle(cx, cy, r, iconPaint)
            iconPaint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, r * 0.35f, iconPaint)
        }
    }
}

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

data class CustomPath(val path: String, val enabled: Boolean)

object PathGuard {
    private const val SHARED = "/data/media/0"
    private val sharedAliases = listOf("/sdcard", "/storage/emulated/0", "/storage/self/primary", "/mnt/sdcard")
    private val blockedTrees = listOf("/system", "/system_ext", "/vendor", "/product", "/odm", "/apex", "/proc",
        "/sys", "/dev", "/data/system", "/data/system_ce", "/data/system_de", "/data/misc", "/data/adb", "/data/app")
    private val blockedExact = setOf("/data/data", "/data/user", "/data/user/0", "/data/user_de", "/data/user_de/0",
        "/data/media", "/data/local", "/storage/emulated", "/storage/self", "/mnt/media_rw", SHARED) +
        listOf("Android", "Android/data", "Android/obb", "Android/media", "DCIM", "DCIM/Camera", "Pictures",
            "Download", "Documents", "Movies", "Music").map { "$SHARED/$it" }

    fun check(input: String): String? {
        val raw = input.trim()
        if (!raw.startsWith("/") || raw.any { it in "*?[]\n\r" }) return null
        val parts = raw.split("/").filter { it.isNotEmpty() }
        if (parts.size < 2 || parts.any { it == "." || it == ".." }) return null
        var path = "/" + parts.joinToString("/")
        sharedAliases.firstOrNull { path == it || path.startsWith("$it/") }?.let { path = SHARED + path.removePrefix(it) }
        if (path in blockedExact || blockedTrees.any { path == it || path.startsWith("$it/") }) return null
        if (parts.size == 2 && parts[0] == "storage") return null
        if (parts.size == 3 && path.startsWith("/mnt/media_rw/")) return null
        return path
    }

    fun quote(path: String) = "'" + path.replace("'", "'\\''") + "'"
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
    private lateinit var caption: TextView
    private lateinit var customList: LinearLayout
    private var foundText = "--"
    private var baseKb: Long? = null
    private var customSizes = listOf<Pair<String, Long>>()
    private val showFound = Runnable {
        if (baseKb == null) { total.text = format(lifetimeKb()); caption.text = "total cleaned" }
        else { total.text = foundText; caption.text = "cache found" }
    }
    private var dark = true
    private lateinit var artSize: TextView

    private fun pickRes(nightId: Int, dayId: Int) = resources.getColor(if (dark) nightId else dayId)
    private val bg get() = pickRes(R.color.dark_bg, R.color.light_bg)
    private val card get() = pickRes(R.color.dark_card, R.color.light_card)
    private val fg get() = pickRes(R.color.dark_fg, R.color.light_fg)
    private val accent get() = pickRes(R.color.dark_accent, R.color.light_accent)
    private val muted get() = pickRes(R.color.dark_muted, R.color.light_muted)
    private val warn get() = pickRes(R.color.dark_warn, R.color.light_warn)
    private val violet get() = pickRes(R.color.dark_violet, R.color.light_violet)
    private val onButton get() = pickRes(R.color.dark_on_button, R.color.light_on_button)
    private val strokeColor get() = pickRes(R.color.dark_stroke, R.color.light_stroke)
    private val ringTrack get() = pickRes(R.color.dark_ring_track, R.color.light_ring_track)
    private val navColor get() = pickRes(R.color.dark_nav, R.color.light_nav)
    private val scanColor get() = pickRes(R.color.dark_scan, R.color.light_scan)
    private val cleanColor get() = pickRes(R.color.dark_clean, R.color.light_clean)
    private val scanEndColor get() = pickRes(R.color.dark_scan_end, R.color.light_scan_end)
    private val scanBtnColor get() = pickRes(R.color.dark_scan_btn, R.color.light_scan_btn)
    private val scanBtnEndColor get() = pickRes(R.color.dark_scan_btn_end, R.color.light_scan_btn_end)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 18) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), strokeColor)
    }
    private fun spaced(top: Int = 10) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun label(value: String, sp: Float, color: Int) = TextView(this).apply { text = value; textSize = sp; setTextColor(color) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun blend(a: Int, b: Int) = Color.rgb(
        (Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

    private fun button(parent: LinearLayout, name: String, color: Int, end: Int? = null, action: () -> Unit) {
        val b = Button(this).apply {
            text = name; isAllCaps = false; textSize = 14f; setTextColor(onButton); typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color, end ?: blend(color, scanEndColor))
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
        Thread {
            val ok = hasRoot()
            runOnUiThread {
                if (!ok && status.text.isEmpty()) status.text = "Root not found. Grant root access to use CacheSweep."
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun buildUi() {
        buttons.clear()
        window.decorView.systemUiVisibility = if (dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.statusBarColor = bg
        window.navigationBarColor = if (!dark && android.os.Build.VERSION.SDK_INT < 26) Color.BLACK else navColor
        val root = column().apply { setPadding(dp(18), dp(12), dp(18), dp(18)) }

        val hero = column().apply {
            background = rounded(card, 20)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val heroHeader = FrameLayout(this)
        heroHeader.minimumHeight = dp(32)
        val toggle = Button(this).apply {
            text = if (dark) "\u2600" else "\u263E"; textSize = 15f; setTextColor(fg)
            contentDescription = "Switch light or dark mode"
            background = rounded(card, 16); stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0)
            setOnClickListener { toggleTheme() }
        }
        buttons.add(toggle)
        val reboot = Button(this).apply {
            text = ""; foreground = PowerIcon(warn)
            contentDescription = "Reboot phone"
            background = rounded(card, 16); stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0)
            setOnClickListener { confirmReboot() }
        }
        buttons.add(reboot)
        heroHeader.addView(label("CacheSweep", 18f, fg).apply {
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER_VERTICAL
        }, FrameLayout.LayoutParams(-1, dp(32)))
        heroHeader.addView(toggle, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.END).apply {
            rightMargin = dp(38)
        })
        heroHeader.addView(reboot, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.END))
        hero.addView(heroHeader)

        val meter = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { if (!ring.busy) scan() }
        }
        ring = RingView(this, ringTrack, accent)
        ring.iconColor = fg
        meter.addView(ring, FrameLayout.LayoutParams(-1, -1))
        val inner = column().apply { gravity = Gravity.CENTER }
        total = label("--", 24f, fg).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        inner.addView(total)
        caption = label("cache found", 11f, muted).apply { gravity = Gravity.CENTER }
        inner.addView(caption)
        showFound.run()
        meter.addView(inner, FrameLayout.LayoutParams(-1, -1))
        hero.addView(meter, LinearLayout.LayoutParams(dp(120), dp(120)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(2)
        })

        status = label("", 12f, muted).apply {
            gravity = Gravity.CENTER; background = rounded(card, 12); setPadding(dp(12), dp(4), dp(12), dp(4))
            visibility = View.GONE
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    visibility = if (e.isNullOrBlank()) View.GONE else View.VISIBLE
                }
            })
        }
        hero.addView(status, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(4)
        })

        root.addView(hero, spaced())

        val cache = section(root, "Cache Clean", "App cache, logs, reports and other junk")
        customList = column()
        cache.addView(customList)
        showCustomSizes()
        button(cache, "Clean cache", accent) { clean(cacheTargets, isCache = true) }

        val dalvik = section(root, art.name, "Reboot after cleaning. Next boot may be slow.")
        artSize = label("", 13f, fg)
        dalvik.addView(artSize, spaced(8))
        button(dalvik, "Clean ART/Dalvik", warn) { clean(listOf(art), isCache = false) }

        val trim = section(root, "FSTRIM", "Trims unused storage blocks")
        button(trim, "Run FSTRIM", violet) { task("Trimming...") {
            val ok = listOf("/data", "/cache").map { su("fstrim -v $it").first }.any { it }
            ({ status.text = if (ok) "Trim completed" else "Trim failed" })
        } }
        val custom = section(root, "Custom Paths  \u203A", "Tap to add or edit your own paths")
        custom.isClickable = true
        custom.setOnClickListener { editPaths() }
        setContentView(ScrollView(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(bg, navColor)); fitsSystemWindows = true; addView(root) })
    }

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

    private fun loadPaths(): List<CustomPath> = try {
        val array = JSONArray(getPreferences(MODE_PRIVATE).getString("customPaths", "[]"))
        (0 until array.length()).map { array.getJSONObject(it) }.map { CustomPath(it.getString("path"), it.getBoolean("on")) }
    } catch (e: Exception) { emptyList() }

    private fun savePaths(list: List<CustomPath>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("path", it.path).put("on", it.enabled)) }
        getPreferences(MODE_PRIVATE).edit().putString("customPaths", array.toString()).apply()
    }

    private fun showCustomSizes() {
        customList.removeAllViews()
        if (customSizes.isEmpty()) return
        val saved = loadPaths()
        customList.addView(label("Custom paths", 13f, muted), spaced(8))
        customSizes.forEach { (path, kb) ->
            val item = saved.firstOrNull { it.path == path } ?: return@forEach
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val box = CheckBox(this).apply {
                text = path; textSize = 12f; setTextColor(fg); isChecked = item.enabled
                buttonTintList = ColorStateList.valueOf(accent)
                setOnCheckedChangeListener { _, on ->
                    savePaths(loadPaths().map { if (it.path == path) it.copy(enabled = on) else it })
                    updateTotal()
                }
            }
            row.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(when { kb == -1L -> "Blocked"; kb == -2L -> "Already counted"; else -> format(kb) }, 12f, fg).apply { setPadding(dp(8), 0, 0, 0) })
            customList.addView(row, spaced(4))
        }
    }

    private fun updateTotal() {
        val base = baseKb ?: return
        val ticked = loadPaths().filter { it.enabled }.map { it.path }.toSet()
        foundText = format(base + countedKb(customSizes, ticked))
        total.removeCallbacks(showFound)
        showFound.run()
    }

    private fun editPaths() {
        if (buttons.any { !it.isEnabled }) return
        val before = loadPaths()
        val dialog = Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar)
        val page = column().apply { setPadding(dp(18), dp(14), dp(18), dp(18)) }
        page.addView(label("Custom Paths", 22f, fg).apply { typeface = Typeface.DEFAULT_BOLD })
        page.addView(label("Ticked paths are cleaned with Clean cache, without confirmation. Folder contents or the file will be deleted.", 12f, muted), spaced(4))
        val rows = column()
        page.addView(rows)
        val entries = mutableListOf<Pair<CheckBox, EditText>>()

        fun addRow(item: CustomPath) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; background = rounded(card, 12); setPadding(dp(6), 0, dp(6), 0)
            }
            val box = CheckBox(this).apply { isChecked = item.enabled; buttonTintList = ColorStateList.valueOf(accent) }
            val input = EditText(this).apply {
                setText(item.path); hint = "/sdcard/MyFolder/cache"; textSize = 13f
                setTextColor(fg); setHintTextColor(muted); backgroundTintList = ColorStateList.valueOf(accent)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            val entry = box to input
            val remove = label("\u00D7", 24f, warn).apply {
                contentDescription = "Delete path"; setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { entries.remove(entry); rows.removeView(row) }
            }
            row.addView(box)
            row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(remove)
            entries.add(entry)
            rows.addView(row, spaced(8))
        }

        loadPaths().forEach { addRow(it) }
        if (entries.isEmpty()) addRow(CustomPath("", true))

        fun action(name: String, color: Int, onTap: () -> Unit) = Button(this).apply {
            text = name; isAllCaps = false; setTextColor(onButton); background = rounded(color, 20)
            stateListAnimator = null; setOnClickListener { onTap() }
            page.addView(this, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
        }
        action("+ Add path", violet) { addRow(CustomPath("", true)) }
        action("Save", accent) {
            val bad = entries.map { it.second }.filter { it.text.isNotBlank() && PathGuard.check(it.text.toString()) == null }
            bad.forEach { it.error = "Unsafe or invalid path" }
            if (bad.isEmpty()) dialog.dismiss()
            else Toast.makeText(this, "Fix or delete the marked paths", Toast.LENGTH_LONG).show()
        }
        dialog.setOnDismissListener {
            val after = entries.filter { PathGuard.check(it.second.text.toString()) != null }
                .map { CustomPath(it.second.text.toString().trim(), it.first.isChecked) }
            savePaths(after)
            if (after != before) scan()
        }
        dialog.setContentView(ScrollView(this).apply { setBackgroundColor(bg); fitsSystemWindows = true; addView(page) })
        dialog.show()
        dialog.window?.setLayout(-1, -1)
    }

    private fun toggleTheme() {
        total.removeCallbacks(showFound)
        val old = listOf(status, artSize).map { it.text }
        dark = !dark
        getPreferences(MODE_PRIVATE).edit().putBoolean("dark", dark).apply()
        buildUi()
        listOf(status, artSize).forEachIndexed { i, v -> v.text = old[i] }
    }

    private val suArgs: List<String> by lazy {
        if (run(listOf("su", "-mm"), "id").second.contains("uid=0")) listOf("su", "-mm") else listOf("su")
    }

    private fun su(command: String) = run(suArgs, command)

    private fun run(args: List<String>, command: String): Pair<Boolean, String> {
        return try {
            val p = ProcessBuilder(args).redirectErrorStream(true).start()
            p.outputStream.bufferedWriter().use { it.write("$command\nexit\n") }
            val out = StringBuilder()
            val reader = Thread {
                try { p.inputStream.bufferedReader().use { r -> out.append(r.readText()) } } catch (_: Exception) {}
            }
            reader.isDaemon = true
            reader.start()
            val finished = p.waitFor(30, TimeUnit.SECONDS)
            if (!finished) {
                p.destroyForcibly()
                reader.join(1000)
                return Pair(false, "su timed out")
            }
            reader.join(2000)
            Pair(p.exitValue() == 0, out.toString().trim())
        } catch (e: Exception) { Pair(false, e.message ?: "su not found") }
    }

    private fun task(message: String, color: Int = scanColor, work: () -> (() -> Unit)) {
        status.text = message
        buttons.forEach { it.isEnabled = false }
        ring.busyColor = color
        ring.busy = true
        for (i in 0 until customList.childCount) {
            val row = customList.getChildAt(i) as? LinearLayout ?: continue
            row.getChildAt(0).isEnabled = false
        }
        Thread {
            val update = work()
            runOnUiThread {
                total.removeCallbacks(showFound)
                ring.busy = false; update(); showCustomSizes(); buttons.forEach { it.isEnabled = true }
            }
        }.start()
    }

    private fun size(t: Target) =
        su("du -csk ${t.paths.joinToString(" ")} 2>/dev/null | tail -n1").second.split(Regex("\\s+")).first().toLongOrNull() ?: 0L

    @Volatile private var rootOk = false

    private fun hasRoot(): Boolean {
        if (!rootOk) rootOk = su("id").second.contains("uid=0")
        return rootOk
    }

    private fun covered(real: String): Boolean {
        val roots = cacheTargets.flatMap { it.paths }.filter { '*' !in it }
        val patterns = listOf(Regex("^/data/(data|user/0|user_de/0)/[^/]+/cache(/.*)?$"),
            Regex("^/data/media/0/Android/data/[^/]+/cache(/.*)?$"))
        return roots.any { real == it || real.startsWith("$it/") || it.startsWith("$real/") } || patterns.any { it.matches(real) }
    }

    private fun countedKb(sizes: List<Pair<String, Long>>, ticked: Set<String>): Long {
        val on = sizes.filter { it.first in ticked && it.second >= 0 }
        fun norm(p: String) = PathGuard.check(p) ?: p
        return on.filter { a -> on.none { b -> b !== a && norm(a.first).startsWith(norm(b.first) + "/") } }.sumOf { it.second }
    }

    private fun activeCustom(): List<Pair<String, String>> = loadPaths().filter { it.enabled }
        .mapNotNull { item -> resolve(item.path)?.let { item.path to it } }
        .filter { !covered(it.second) }.distinctBy { it.second }
        .let { list -> list.filter { a -> list.none { b -> b !== a && a.second.startsWith(b.second + "/") } } }

    private fun resolve(path: String): String? {
        val safe = PathGuard.check(path) ?: return null
        val real = su("readlink -f ${PathGuard.quote(safe)} 2>/dev/null").second
        return if (real.isEmpty()) safe else PathGuard.check(real)
    }

    private fun customSize(path: String) =
        su("du -sk ${PathGuard.quote(path)} 2>/dev/null | tail -n1").second.split(Regex("\\s+")).first().toLongOrNull() ?: 0L

    private fun cleanCustom(path: String): Boolean {
        val safe = PathGuard.check(path) ?: return false
        val q = PathGuard.quote(safe)
        val command = "p=\$(readlink -f $q 2>/dev/null); p=\${p:-\$q}; " +
            "if [ -d \"\$p\" ]; then rm -rf \"\$p\"/* \"\$p\"/.[!.]* \"\$p\"/..?*; " +
            "elif [ -f \"\$p\" ]; then rm -f \"\$p\"; fi"
        return su(command).first
    }

    private fun measure(message: String, showTotal: Boolean = false): () -> Unit {
        val custom = loadPaths().map { item -> item.path to (resolve(item.path)?.let { if (covered(it)) -2L else customSize(it) } ?: -1L) }
        val base = cacheTargets.sumOf { size(it) }
        val ticked = loadPaths().filter { it.enabled }.map { it.path }.toSet()
        val cacheKb = base + countedKb(custom, ticked)
        val artKb = size(art)
        return {
            baseKb = base
            foundText = format(cacheKb)
            customSizes = custom
            showCustomSizes()
            total.removeCallbacks(showFound)
            if (showTotal) {
                total.text = format(lifetimeKb())
                caption.text = "total cleaned"
                total.postDelayed(showFound, 3000)
            } else showFound.run()
            artSize.text = "Size: ${format(artKb)}"
            status.text = message
        }
    }

    private fun scan() = task("Scanning...", scanColor) {
        if (!hasRoot()) ({ status.text = "Root not found. Grant root access to use CacheSweep." }) else measure("Scan complete")
    }

    private fun clean(chosen: List<Target>, isCache: Boolean) = task("Cleaning...", cleanColor) {
        if (!hasRoot()) return@task ({ status.text = "Root not found. Grant root access to use CacheSweep." })
        val custom = if (isCache) activeCustom() else emptyList()
        fun used() = chosen.sumOf { size(it) } + custom.sumOf { customSize(it.second) }
        val before = used()
        val failed = chosen.filter { t -> !t.paths.map { su("rm -rf $it/* $it/.[!.]* $it/..?*").first }.all { it } }
            .map { it.name } + custom.filter { !cleanCustom(it.first) }.map { it.first }
        val freed = maxOf(0L, before - used())
        if (isCache) getPreferences(MODE_PRIVATE).edit().putLong("cacheFreedKb", lifetimeKb() + freed).apply()
        runOnUiThread { status.text = "Re-scanning..."; ring.busyColor = scanColor }
        measure(if (failed.isEmpty()) "Done! Freed ${format(freed)}"
            else "Freed ${format(freed)}. Some failed: " + failed.joinToString(), isCache)
    }

    private fun format(kb: Long) = if (kb >= 1048576) "%.2f GB".format(Locale.US, kb / 1048576.0) else if (kb >= 1024) "%.1f MB".format(Locale.US, kb / 1024.0) else "$kb KB"
}
