package com.example.cachesweep

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.*

/** Paths are fixed constants; user input never reaches the root shell. */
data class Target(val name: String, val path: String, val safe: Boolean = true)

class MainActivity : Activity() {
    private val targets = listOf(
        Target("Internal app cache", "/data/data/*/cache"),
        Target("External app cache", "/sdcard/Android/data/*/cache"),
        Target("Temporary files", "/data/local/tmp", false),
        Target("Log", "/data/log"),
        Target("Logger", "/data/logger"),
        Target("Dropbox reports", "/data/system/dropbox"),
        Target("Tombstones", "/data/tombstones"),
        Target("ANR traces", "/data/anr"),
        Target("Usage stats (erases history)", "/data/system/usagestats", false),
        Target("Gallery thumbnails", "/sdcard/DCIM/.thumbnails"),
        Target("LOST.DIR (recovered files)", "/sdcard/LOST.DIR", false),
        Target("Partition cache (risky)", "/cache", false),
        Target("ART/Dalvik cache (risky, reboot after)", "/data/dalvik-cache", false)
    )
    private val boxes = mutableListOf<CheckBox>()
    private val buttons = mutableListOf<Button>()
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); fitsSystemWindows = true }
        status = TextView(this).apply { textSize = 18f; text = "Tap Scan (root required)" }
        root.addView(status)
        targets.forEach { t ->
            val box = CheckBox(this).apply { text = t.name; isChecked = t.safe }
            boxes.add(box); root.addView(box)
        }
        fun button(label: String, action: () -> Unit) {
            val b = Button(this).apply { text = label; setOnClickListener { action() } }
            buttons.add(b); root.addView(b)
        }
        button("Scan sizes") { scan() }
        button("Clean selected") { confirmClean() }
        button("FSTRIM") { task("Trimming...") {
            val ok = listOf("/data", "/cache").map { su("fstrim -v $it").first }.any { it }
            ({ status.text = if (ok) "Trim completed" else "Trim failed" })
        } }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    /** Returns (success, output). */
    private fun su(command: String): Pair<Boolean, String> = try {
        val p = ProcessBuilder("su").redirectErrorStream(true).start()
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
            status.text = "Total found: ${format(sizes.sum())}"
        })
    }

    private fun confirmClean() {
        val chosen = targets.filterIndexed { i, _ -> boxes[i].isChecked }
        if (chosen.isEmpty()) { status.text = "Nothing selected"; return }
        AlertDialog.Builder(this)
            .setTitle("Delete permanently?")
            .setMessage(chosen.joinToString("\n") { "• ${it.name}" })
            .setPositiveButton("Delete") { _, _ -> task("Cleaning...") {
                val failed = chosen.filter { !su("rm -rf ${it.path}/*").first }
                ({ status.text = if (failed.isEmpty()) "Done. Scan again to verify."
                    else "Failed: " + failed.joinToString { it.name } })
            } }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun format(kb: Long) = if (kb >= 1024) "%.1f MB".format(kb / 1024.0) else "$kb KB"
}
