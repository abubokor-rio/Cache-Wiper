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
            canvas.drawArc(box, (SystemClock.uptimeMillis() % 1100) * 360f / 1100, 90f, false, paint)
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

data class CustomPath(val path: String, val enabled: Boolean)

private data class CustomProbe(
    val inputPath: String,
    val canonicalPath: String?,
    val sizeKb: Long,
    val internalCacheOverlapKb: Long = 0L,
    val externalCacheOverlapKb: Long = 0L,
    val blocked: Boolean = false,
    val missing: Boolean = false,
)

/**
 * Simple allow-list safety policy for user-supplied paths.
 * A path must be absolute, normalized, have no wildcards/control chars, not be a
 * whole storage volume root, and sit inside shared/removable storage or one app's
 * data folder. The typed path and the on-device resolved (symlink) target are both
 * checked before anything is measured or cleared.
 */
object PathGuard {
    private const val SHARED_ROOT = "/data/media/0"
    private const val MEDIA_ROOT = "/data/media"
    private const val SDCARD_ALIAS = "/sdcard"
    private const val SELF_PRIMARY_ALIAS = "/storage/self/primary"
    private val storageUserAliasPrefixes = listOf("/storage/emulated/", "/storage/self/")
    private val forbiddenCharacters = setOf('*', '?', '[', ']')

    private val allowedRoots = listOf(
        Regex("^/data/data/[^/]+(?:/.*)?$"),
        Regex("^/data/user/0/[^/]+(?:/.*)?$"),
        Regex("^/data/user_de/0/[^/]+(?:/.*)?$"),
        Regex("^/data/media/[0-9]+/.+"),
        Regex("^/storage/[^/]+/.+"),
        Regex("^/mnt/media_rw/[^/]+/.+"),
    )

    /** Returns the cleaned-up canonical path, or null if it is unsafe. */
    fun check(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty() || !raw.startsWith("/") || raw.any { it in forbiddenCharacters }) return null
        if (raw.any { it.code < 0x20 || it.code == 0x7F }) return null

        val pieces = raw.split('/').filter { it.isNotEmpty() }
        if (pieces.size < 2 || pieces.any { it == "." || it == ".." }) return null

        val typedPath = "/" + pieces.joinToString("/")
        val path = canonicalizeStorageAlias(typedPath)
        val lowerPath = path.lowercase()
        val lowerPieces = lowerPath.split('/').filter { it.isNotEmpty() }

        if (isUnder(lowerPath, "/storage/emulated") || isUnder(lowerPath, "/storage/self")) return null
        if (isVolumeRoot(lowerPieces)) return null
        if (allowedRoots.none { it.matches(lowerPath) }) return null
        return path
    }

    /** Maps /data/media/0/... to /storage/emulated/0/... for display only. */
    fun toDisplayPath(path: String): String = when {
        path == SHARED_ROOT -> "/storage/emulated/0"
        path.startsWith("$SHARED_ROOT/") -> "/storage/emulated/0" + path.removePrefix(SHARED_ROOT)
        else -> path
    }

    fun quote(path: String) = "'" + path.replace("'", "'\\''") + "'"

    private fun isUnder(path: String, root: String): Boolean = path == root || path.startsWith("$root/")

    private fun canonicalizeStorageAlias(path: String): String {
        val lower = path.lowercase()
        if (isUnder(lower, SDCARD_ALIAS)) return SHARED_ROOT + path.substring(SDCARD_ALIAS.length)
        if (isUnder(lower, SELF_PRIMARY_ALIAS)) return SHARED_ROOT + path.substring(SELF_PRIMARY_ALIAS.length)
        for (prefix in storageUserAliasPrefixes) {
            if (!lower.startsWith(prefix)) continue
            val originalTail = path.substring(prefix.length)
            val separator = originalTail.indexOf('/')
            val user = if (separator >= 0) originalTail.substring(0, separator) else originalTail
            if (user.isNotEmpty() && user.all { it in '0'..'9' }) {
                val rest = if (separator >= 0) originalTail.substring(separator) else ""
                return "$MEDIA_ROOT/$user$rest"
            }
        }
        return path
    }

    private fun isVolumeRoot(lowerPieces: List<String>): Boolean {
        if (lowerPieces.size == 2) {
            if (lowerPieces[0] == "storage") return true
            if (lowerPieces[0] == "mnt" && lowerPieces[1] == "media_rw") return true
            return false
        }
        if (lowerPieces.size != 3) return false
        val first = lowerPieces[0]
        val second = lowerPieces[1]
        val third = lowerPieces[2]
        return when {
            first == "data" && second == "media" && third.all { it in '0'..'9' } -> true
            first == "storage" && second in setOf("emulated", "self") -> true
            first == "mnt" && second == "media_rw" -> true
            else -> false
        }
    }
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
    private var customProbes = listOf<CustomProbe>()
    private val showFound = Runnable {
        if (baseKb == null) { total.text = format(lifetimeKb()); caption.text = "total cleaned" }
        else { total.text = foundText; caption.text = "cache found" }
    }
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

    private fun button(parent: LinearLayout, name: String, color: Int, end: Int? = null, action: () -> Unit) {
        val b = Button(this).apply {
            text = name; isAllCaps = false; textSize = 14f; setTextColor(onButton); typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color, end ?: blend(color, pick("#818CF8", "#2563EB")))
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
        caption = label("cache found", 12f, muted).apply { gravity = Gravity.CENTER }
        inner.addView(caption)
        showFound.run()
        meter.addView(inner, FrameLayout.LayoutParams(-1, -1))
        root.addView(meter, LinearLayout.LayoutParams(dp(150), dp(150)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(14) })
        status = label("", 13f, muted).apply {
            gravity = Gravity.CENTER; background = rounded(card, 14); setPadding(dp(14), dp(6), dp(14), dp(6))
            visibility = View.GONE
            // The chip only shows while it has a message.
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    visibility = if (e.isNullOrBlank()) View.GONE else View.VISIBLE
                }
            })
        }
        root.addView(status, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(10) })
        button(root, "Scan", pick("#34D399", "#059669"), pick("#10B981", "#047857")) { scan() }

        val cache = section(root, "Cache Clean", "App cache, logs, reports and other junk")
        customList = column()
        cache.addView(customList)
        showCustomSizes()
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
        val custom = section(root, "Custom Paths  \u203A", "Tap to add or edit your own paths")
        custom.isClickable = true
        custom.setOnClickListener { editPaths() }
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

    private fun loadPaths(): List<CustomPath> = try {
        val array = JSONArray(getPreferences(MODE_PRIVATE).getString("customPaths", "[]"))
        val seen = linkedSetOf<String>()
        (0 until array.length()).mapNotNull { index ->
            val item = array.getJSONObject(index)
            val path = PathGuard.check(item.getString("path")) ?: return@mapNotNull null
            if (!seen.add(path)) null else CustomPath(path, item.getBoolean("on"))
        }
    } catch (e: Exception) { emptyList() }

    private fun savePaths(list: List<CustomPath>) {
        val seen = linkedSetOf<String>()
        val clean = list.mapNotNull { item ->
            val path = PathGuard.check(item.path) ?: return@mapNotNull null
            if (!seen.add(path)) null else CustomPath(path, item.enabled)
        }
        val array = JSONArray()
        clean.forEach { array.put(JSONObject().put("path", it.path).put("on", it.enabled)) }
        getPreferences(MODE_PRIVATE).edit().putString("customPaths", array.toString()).apply()
    }

    /** After a scan: every saved path with its size and a tick to include it. */
    private fun showCustomSizes() {
        customList.removeAllViews()
        if (customProbes.isEmpty()) return
        val saved = loadPaths()
        customList.addView(label("Custom paths", 13f, muted), spaced(8))
        customProbes.forEach { probe ->
            val item = saved.firstOrNull { it.path == probe.inputPath } ?: return@forEach
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val box = CheckBox(this).apply {
                text = PathGuard.toDisplayPath(probe.inputPath)
                textSize = 12f; setTextColor(fg); isChecked = item.enabled
                buttonTintList = ColorStateList.valueOf(accent)
                setOnCheckedChangeListener { _, on ->
                    savePaths(loadPaths().map { if (it.path == probe.inputPath) it.copy(enabled = on) else it })
                    updateTotal()
                }
            }
            row.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(statusText(probe), 12f, fg).apply { setPadding(dp(8), 0, 0, 0) })
            customList.addView(row, spaced(4))
        }
    }

    private fun statusText(probe: CustomProbe): String = when {
        probe.blocked -> "Blocked"
        probe.missing -> "Not found"
        probe.canonicalPath != null && covered(probe.canonicalPath) -> "Already counted"
        else -> format(probe.sizeKb)
    }

    /** Cache found = built-in cache plus the ticked custom paths (minus overlap). */
    private fun updateTotal() {
        val base = baseKb ?: return
        val ticked = loadPaths().filter { it.enabled }.map { it.path }.toSet()
        foundText = format(base + countedKb(customProbes, ticked))
        total.removeCallbacks(showFound)
        showFound.run()
    }

    private fun editPaths() {
        if (buttons.any { !it.isEnabled }) return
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
                setText(PathGuard.toDisplayPath(item.path)); hint = "/sdcard/MyFolder/cache"; textSize = 13f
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

        val original = loadPaths()
        original.forEach { addRow(it) }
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
        // Save only when something actually changed, then rescan.
        dialog.setOnDismissListener {
            val newList = entries.mapNotNull {
                val path = PathGuard.check(it.second.text.toString()) ?: return@mapNotNull null
                CustomPath(path, it.first.isChecked)
            }.distinctBy { it.path }
            if (newList != original) {
                savePaths(newList)
                scan()
            }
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
        for (i in 0 until customList.childCount) {
            val row = customList.getChildAt(i) as? LinearLayout ?: continue
            row.getChildAt(0).isEnabled = false
        }
        Thread {
            val update = work()
            runOnUiThread { ring.busy = false; update(); showCustomSizes(); buttons.forEach { it.isEnabled = true } }
        }.start()
    }

    private val duKb = """
        du_kb() {
          line=$(du -csk "$@" 2>/dev/null | tail -n 1)
          value=${'$'}{line%%[!0-9]*}
          echo "${'$'}{value:-0}"
        }
    """.trimIndent() + "\n"

    private val clearFunction = """
        clear_path() {
          p="${'$'}1"
          clear_rc=0
          if [ -L "${'$'}p" ]; then
            rm -f "${'$'}p" || clear_rc=1
          elif [ -d "${'$'}p" ]; then
            for e in "${'$'}p"/* "${'$'}p"/.[!.]* "${'$'}p"/..?*; do
              [ -e "${'$'}e" ] || [ -L "${'$'}e" ] || continue
              rm -rf "${'$'}e" || clear_rc=1
            done
          elif [ -f "${'$'}p" ]; then
            rm -f "${'$'}p" || clear_rc=1
          fi
          return "${'$'}clear_rc"
        }
    """.trimIndent() + "\n"

    private fun size(t: Target): Long =
        su(duKb + "du_kb ${t.paths.joinToString(" ")}").second.lineSequence().lastOrNull { it.trim().isNotEmpty() }
            ?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L

    @Volatile private var rootOk = false

    private fun hasRoot(): Boolean {
        if (!rootOk) rootOk = su("id").second.lineSequence().any { it.trim() == "uid=0" || it.trim().contains("uid=0(") }
        return rootOk
    }

    private val internalAppCache = Regex("^/data/(?:data|user/0|user_de/0)/[^/]+/cache(?:/.*)?$")
    private val externalAppCache = Regex("^/data/media/0/Android/data/[^/]+/cache(?:/.*)?$")

    /** True when a built-in Cache Clean item already covers this canonical path. */
    private fun covered(real: String): Boolean {
        val roots = cacheTargets.flatMap { it.paths }.filter { '*' !in it }
        val overlapsStaticRoot = roots.any { real == it || real.startsWith("$it/") || it.startsWith("$real/") }
        return overlapsStaticRoot || internalAppCache.matches(real) || externalAppCache.matches(real)
    }

    /** Probe a custom path on device: validates typed+resolved path and measures size/overlap. */
    private fun probeCustom(entry: CustomPath): CustomProbe {
        val typed = PathGuard.check(entry.path) ?: return CustomProbe(entry.path, null, 0L, blocked = true)
        val q = PathGuard.quote(typed)
        val script = buildString {
            append(duKb)
            append("p=$q\n")
            append("if [ -e \"\$p\" ] || [ -L \"\$p\" ]; then ex=1; else ex=0; fi\n")
            append("real=\$(readlink -f \"\$p\" 2>/dev/null)\n")
            // If readlink -f is unavailable, fall back to the typed path.
            append("if [ -z \"\$real\" ]; then real=\"\$p\"; fi\n")
            append("v=0; io=0; eo=0\n")
            append("if [ \"\$ex\" = \"1\" ]; then\n")
            append("  v=\$(du_kb \"\$real\")\n")
            append("  case \"\$real\" in\n")
            append("    /data/data/*/*|/data/user/0/*/*|/data/user_de/0/*/*) ;;\n")
            append("    /data/data/*|/data/user/0/*|/data/user_de/0/*) io=\$(du_kb \"\$real/cache\") ;;\n")
            append("  esac\n")
            append("  case \"\$real\" in\n")
            append("    /data/media/0/Android/data/*/*|/storage/emulated/0/Android/data/*/*|/storage/self/primary/Android/data/*/*|/sdcard/Android/data/*/*) ;;\n")
            append("    /data/media/0/Android/data/*|/storage/emulated/0/Android/data/*|/storage/self/primary/Android/data/*|/sdcard/Android/data/*) eo=\$(du_kb \"\$real/cache\") ;;\n")
            append("  esac\n")
            append("fi\n")
            append("echo \"__CS__ \$ex \$v \$io \$eo \$real\"\n")
        }
        val out = su(script).second
        val line = out.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("__CS__ ") } ?: ""
        val parts = line.split(' ', limit = 6)
        if (parts.size < 6) return CustomProbe(entry.path, typed, 0L, missing = true)
        val exists = parts[1] == "1"
        val size = parts[2].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val io = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val eo = parts[4].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val realRaw = parts[5]
        val resolved = when {
            realRaw == "__CS_UNSAFE__" -> null
            realRaw != realRaw.trim() -> null
            realRaw.startsWith("/") -> PathGuard.check(realRaw)
            else -> null
        }
        if (resolved == null) return CustomProbe(entry.path, null, 0L, blocked = true)
        if (!exists) return CustomProbe(entry.path, resolved, 0L, missing = true)
        return CustomProbe(entry.path, resolved, size, io, eo)
    }

    /** Effective counted KB for a measured, non-covered custom path (subtracts selected-cache overlap). */
    private fun effectiveKb(probe: CustomProbe): Long {
        if (probe.blocked || probe.missing || probe.canonicalPath == null) return 0L
        if (covered(probe.canonicalPath)) return 0L
        val overlap = probe.internalCacheOverlapKb + probe.externalCacheOverlapKb
        return (probe.sizeKb - overlap).coerceAtLeast(0L)
    }

    /** Size of the ticked paths, counting a folder inside another ticked folder only once. */
    private fun countedKb(probes: List<CustomProbe>, ticked: Set<String>): Long {
        val on = probes.filter { it.inputPath in ticked && !it.blocked && !it.missing && it.canonicalPath != null && !covered(it.canonicalPath!!) }
        return on.filter { a -> on.none { b -> b !== a && a.canonicalPath!!.startsWith(b.canonicalPath!! + "/") } }
            .sumOf { effectiveKb(it) }
    }

    /** Enabled custom paths to clean, re-checked and deduped, excluding ones covered by built-ins. */
    private fun activeCustom(): List<CustomProbe> {
        val ticked = loadPaths().filter { it.enabled }.map { it.path }.toSet()
        val measured = customProbes.filter { it.inputPath in ticked && !it.blocked && !it.missing && it.canonicalPath != null && !covered(it.canonicalPath!!) }
            .distinctBy { it.canonicalPath }
        return measured.filter { a -> measured.none { b -> b !== a && a.canonicalPath!!.startsWith(b.canonicalPath!! + "/") } }
    }

    private fun cleanCustom(canonicalPath: String): Boolean {
        val q = PathGuard.quote(canonicalPath)
        val script = clearFunction + "if clear_path $q; then echo __OK__; else echo __FAIL__; fi"
        return su(script).second.lineSequence().any { it.trim() == "__OK__" }
    }

    /** Measures sizes (background thread) and returns the UI update. */
    private fun measure(message: String, showTotal: Boolean = false): () -> Unit {
        val custom = loadPaths().map { probeCustom(it) }
        val base = cacheTargets.sumOf { size(it) }
        val ticked = loadPaths().filter { it.enabled }.map { it.path }.toSet()
        val cacheKb = base + countedKb(custom, ticked)
        val artKb = size(art)
        return {
            baseKb = base
            foundText = format(cacheKb)
            customProbes = custom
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

    /** Deletes immediately, then rescans automatically. */
    private fun clean(chosen: List<Target>) = task("Cleaning...", cleanColor) {
        if (!hasRoot()) return@task ({ status.text = "Root not found. Grant root access to use CacheSweep." })
        val isCache = chosen == cacheTargets
        val custom = if (isCache) activeCustom() else emptyList()

        fun used() = chosen.sumOf { size(it) } + custom.sumOf {
            val q = PathGuard.quote(it.canonicalPath!!)
            su(duKb + "du_kb $q").second.lineSequence().lastOrNull { l -> l.trim().isNotEmpty() }?.trim()?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        }

        val before = used()

        val targetFailures = mutableListOf<String>()
        for (t in chosen) {
            val script = buildString {
                append(clearFunction)
                append("ok=1\n")
                append("for p in ${t.paths.joinToString(" ")}; do\n")
                append("  if [ -e \"\$p\" ] || [ -L \"\$p\" ]; then\n")
                append("    clear_path \"\$p\" || ok=0\n")
                append("  fi\n")
                append("done\n")
                append("if [ \"\$ok\" = \"1\" ]; then echo __OK__; else echo __FAIL__; fi\n")
            }
            val ok = su(script).second.lineSequence().any { it.trim() == "__OK__" }
            if (!ok) targetFailures.add(t.name)
        }

        val customFailures = mutableListOf<String>()
        for (probe in custom) {
            val canonical = probe.canonicalPath ?: continue
            if (!cleanCustom(canonical)) customFailures.add(probe.inputPath)
        }

        val after = used()
        val freed = maxOf(0L, before - after)
        if (isCache && freed > 0L) {
            getPreferences(MODE_PRIVATE).edit().putLong("cacheFreedKb", lifetimeKb() + freed).apply()
        }
        val allFailed = targetFailures + customFailures.map { PathGuard.toDisplayPath(it) }
        runOnUiThread { status.text = "Re-scanning..."; ring.busyColor = scanColor }
        measure(
            if (allFailed.isEmpty()) "Done! Freed ${format(freed)}"
            else "Freed ${format(freed)}. Some failed: " + allFailed.joinToString(),
            isCache,
        )
    }

    private fun format(kb: Long) = if (kb >= 1048576) "%.2f GB".format(Locale.US, kb / 1048576.0) else if (kb >= 1024) "%.1f MB".format(Locale.US, kb / 1024.0) else "$kb KB"
}
