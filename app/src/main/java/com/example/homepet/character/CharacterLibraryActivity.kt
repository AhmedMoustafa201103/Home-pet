package com.example.homepet.character

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.example.homepet.PetService
import java.io.File

class CharacterLibraryActivity : Activity() {
    private lateinit var repo: CharacterRepository
    private lateinit var importer: CharacterImporter
    private lateinit var ui: Ui
    private lateinit var list: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private var staged: CharacterImporter.Stage.Ok? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = CharacterRepository.create(this)
        importer = CharacterImporter(repo.root)
        ui = Ui(this)
        val root = ui.column().apply { setPadding(ui.dp(16), ui.dp(40), ui.dp(16), ui.dp(16)) }
        root.addView(ui.text("🎭 Characters", 26f, true))
        root.addView(ui.text("Import ZIP packages with PNG and/or Lottie animations.", 13f))
        root.addView(ui.button("Import character (.zip)") { pickZip() })
        root.addView(ui.button("Use built-in pet") { repo.activeId = null; PetService.reloadIfRunning(this); refresh() })
        list = ui.column()
        root.addView(list)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun refresh() {
        list.removeAllViews()
        val chars = repo.list()
        if (chars.isEmpty()) { list.addView(ui.text("\nNo characters yet. Import a ZIP to get started.", 14f)); return }
        for (m in chars) {
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = ui.dp(12)
            list.addView(card(m, m.id == repo.activeId), lp)
        }
    }

    private fun card(m: CharacterManifest, isActive: Boolean): View {
        val c = ui.column().apply { setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(8)); setBackgroundColor(0x14000000) }
        val top = ui.row()
        val img = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)); scaleType = ImageView.ScaleType.FIT_CENTER
        }
        m.preview?.let { p ->
            RenderUtil.IO.execute {
                val b = RenderUtil.decodeScaled(File(repo.dir(m.id), p), 160)
                main.post { img.setImageBitmap(b) }
            }
        }
        val info = ui.column().apply { setPadding(ui.dp(12), 0, 0, 0) }
        info.addView(ui.text(m.name + if (isActive) "  ✅ active" else "", 17f, true))
        val fmts = m.animations.map { it.format.name.lowercase() }.distinct().joinToString(" + ")
        info.addView(ui.text("${m.animations.size} animations" + if (fmts.isNotEmpty()) " · $fmts" else "", 13f))
        top.addView(img); top.addView(info); c.addView(top)

        val r1 = ui.row()
        r1.addView(ui.small("Select") { repo.activeId = m.id; PetService.reloadIfRunning(this); refresh() })
        r1.addView(ui.small("Edit") {
            startActivity(Intent(this, CharacterEditorActivity::class.java).putExtra("id", m.id))
        })
        r1.addView(ui.small("Rename") { rename(m) })
        val r2 = ui.row()
        r2.addView(ui.small("Info") { info(m) })
        r2.addView(ui.small("Delete") { delete(m) })
        c.addView(r1); c.addView(r2)
        return c
    }

    private fun rename(m: CharacterManifest) {
        val et = EditText(this).apply { setText(m.name); setSelectAllOnFocus(true) }
        AlertDialog.Builder(this).setTitle("Rename character").setView(et)
            .setPositiveButton("Save") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isEmpty()) toast("Name can't be empty")
                else { repo.rename(m.id, n); if (repo.activeId == m.id) PetService.reloadIfRunning(this); refresh() }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun info(m: CharacterManifest) {
        val size = repo.dir(m.id).walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1024
        val msg = buildString {
            append("ID: ${m.id}\nSchema version: ${m.schemaVersion}\n")
            if (m.description.isNotBlank()) append("Description: ${m.description}\n")
            append("Default animation: ${m.defaultAnimation ?: "(none)"}\nSize on disk: $size KB\n\nAnimations:\n")
            m.animations.forEach { append("• ${it.name} (${it.id}) — ${it.format.name.lowercase()}, loop ${if (it.loop) "on" else "off"}\n") }
            append("\nMapped events: ${m.mappings.size}")
        }
        AlertDialog.Builder(this).setTitle(m.name).setMessage(msg).setPositiveButton("OK", null).show()
    }

    private fun delete(m: CharacterManifest) {
        AlertDialog.Builder(this).setTitle("Delete ${m.name}?").setMessage("This removes the character and its files.")
            .setPositiveButton("Delete") { _, _ ->
                val wasActive = repo.activeId == m.id
                repo.delete(m.id)
                if (wasActive) PetService.reloadIfRunning(this)
                refresh()
            }.setNegativeButton("Cancel", null).show()
    }

    // ---- import ----
    private fun pickZip() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/zip"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }, 77)
    }

    @Deprecated("fine for a plain Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 77 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        toast("Importing…")
        RenderUtil.IO.execute {
            val s = try {
                contentResolver.openInputStream(uri)?.use { importer.stage(it) }
                    ?: CharacterImporter.Stage.Fail(listOf("Could not open the file"))
            } catch (e: Exception) { CharacterImporter.Stage.Fail(listOf("Could not read the file: ${e.message}")) }
            main.post { handleStage(s) }
        }
    }

    private fun handleStage(s: CharacterImporter.Stage) {
        when (s) {
            is CharacterImporter.Stage.Fail ->
                AlertDialog.Builder(this).setTitle("Import failed")
                    .setMessage(s.errors.take(15).joinToString("\n• ", "• ")).setPositiveButton("OK", null).show()
            is CharacterImporter.Stage.Ok -> {
                if (!importer.exists(s.manifest.id)) { commit(s, CharacterImporter.Conflict.REJECT); return }
                staged = s
                AlertDialog.Builder(this).setTitle("Character already exists")
                    .setMessage("A character with id '${s.manifest.id}' is already imported.")
                    .setPositiveButton("Replace") { _, _ -> commit(s, CharacterImporter.Conflict.REPLACE) }
                    .setNeutralButton("Keep both") { _, _ -> commit(s, CharacterImporter.Conflict.RENAME) }
                    .setNegativeButton("Cancel") { _, _ -> importer.discard(s); staged = null }
                    .setOnCancelListener { importer.discard(s); staged = null }
                    .show()
            }
        }
    }

    private fun commit(s: CharacterImporter.Stage.Ok, policy: CharacterImporter.Conflict) {
        RenderUtil.IO.execute {
            val res = try { importer.commit(s, policy) } catch (e: Exception) { null }
            main.post {
                staged = null
                if (res == null) toast("Import failed")
                else {
                    toast("Imported ${res.name}")
                    if (repo.activeId == res.id) PetService.reloadIfRunning(this)
                    refresh()
                }
            }
        }
    }
}
