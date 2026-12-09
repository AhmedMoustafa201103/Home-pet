package com.example.homepet.character

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.example.homepet.PetService
import java.io.File

/** Draws a single animation for previewing inside the editor. */
private class PreviewView(ctx: Context) : View(ctx), CharacterAnimationRenderer.Listener {
    var renderer: CharacterAnimationRenderer? = null
    private val dest = RectF()
    fun show(def: AnimationDef, reg: AnimationRegistry) {
        renderer?.release()
        renderer = reg.createRenderer(def)?.also { it.load(def, reg.dir, this); it.play() }
        invalidate()
    }
    fun stop() { renderer?.release(); renderer = null; invalidate() }
    override fun onInvalidate() { invalidate() }
    override fun onComplete() {}
    override fun onDraw(c: Canvas) {
        dest.set(16f, 16f, width - 16f, height - 16f)
        renderer?.takeIf { it.isReady }?.draw(c, dest)
    }
}

class CharacterEditorActivity : Activity() {
    private lateinit var repo: CharacterRepository
    private lateinit var ui: Ui
    private lateinit var dir: File
    private lateinit var original: CharacterManifest
    private lateinit var originalJson: String
    private lateinit var draft: CharacterManifest
    private lateinit var content: LinearLayout
    private lateinit var nameField: EditText
    private lateinit var previewView: PreviewView
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = CharacterRepository.create(this)
        ui = Ui(this)
        val id = intent.getStringExtra("id") ?: return finish()
        val m = repo.load(id) ?: return finish()
        dir = repo.dir(id); original = m; draft = m; originalJson = ManifestParser.toJson(m)

        val root = ui.column().apply { setPadding(ui.dp(16), ui.dp(32), ui.dp(16), ui.dp(8)) }
        root.addView(ui.text("✏️ Character editor", 22f, true))
        previewView = PreviewView(this)
        root.addView(previewView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(180)))
        val tr = ui.row()
        tr.addView(ui.small("▶ Play") { previewView.renderer?.resume() })
        tr.addView(ui.small("⏸ Pause") { previewView.renderer?.pause() })
        tr.addView(ui.small("↻ Restart") { previewView.renderer?.restart() })
        root.addView(tr)
        content = ui.column()
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val bar = ui.row()
        bar.addView(ui.small("Discard changes") { discard() })
        bar.addView(ui.small("Save") { save() })
        root.addView(bar)
        setContentView(root)
        render(false)
    }

    override fun onPause() { super.onPause(); if (::previewView.isInitialized) previewView.renderer?.pause() }
    override fun onDestroy() { if (::previewView.isInitialized) previewView.stop(); super.onDestroy() }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun current() = draft.copy(name = nameField.text.toString().trim())
    private fun dirty() = ManifestParser.toJson(current()) != originalJson

    private fun render(captureName: Boolean = true) {
        if (captureName && ::nameField.isInitialized) draft = current()
        content.removeAllViews()
        val ids = draft.animations.map { it.id }

        // ---- overview ----
        content.addView(ui.section("Overview"))
        val ov = ui.row()
        val img = ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(72), ui.dp(72)) }
        draft.preview?.let { p ->
            RenderUtil.IO.execute { val b = RenderUtil.decodeScaled(File(dir, p), 200); main.post { img.setImageBitmap(b) } }
        }
        nameField = EditText(this).apply { setText(draft.name); hint = "Character name"; setSingleLine() }
        val oc = ui.column().apply { setPadding(ui.dp(12), 0, 0, 0) }
        oc.addView(nameField)
        val fmts = draft.animations.map { it.format.name.lowercase() }.distinct().joinToString(" + ").ifEmpty { "none" }
        oc.addView(ui.text("${draft.animations.size} animations · $fmts", 13f))
        ov.addView(img); ov.addView(oc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(ov)

        // ---- default animation ----
        content.addView(ui.section("Default animation"))
        content.addView(ui.spinner(listOf("(none)") + ids, ids.indexOf(draft.defaultAnimation) + 1) { pos ->
            draft = draft.copy(defaultAnimation = if (pos == 0) null else ids[pos - 1])
        })

        // ---- animations ----
        content.addView(ui.section("Animations (${draft.animations.size})"))
        if (draft.animations.isEmpty()) content.addView(ui.text("This character has no animations.", 13f))
        for (a in draft.animations) content.addView(animRow(a))

        // ---- event mapping ----
        content.addView(ui.section("Event mapping"))
        for (ev in CharacterEvent.values()) {
            val row = ui.row()
            row.addView(ui.text(ev.name, 13f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(ui.spinner(listOf("(unmapped)") + ids, ids.indexOf(draft.mappings[ev.name]) + 1) { pos ->
                val mm = draft.mappings.toMutableMap()
                if (pos == 0) mm.remove(ev.name) else mm[ev.name] = ids[pos - 1]
                draft = draft.copy(mappings = mm)
            })
            content.addView(row)
        }
    }

    private fun animRow(a: AnimationDef): View {
        val c = ui.column().apply { setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(4)); setBackgroundColor(0x14000000) }
        c.addView(ui.text(a.name, 15f, true))
        val kind = if (a.format == AnimFormat.PNG) "png/${a.type.name.lowercase()}" else "lottie"
        c.addView(ui.text("id: ${a.id} · $kind · loop: ${if (a.loop) "yes" else "no"}", 12f))
        val r = ui.row()
        r.addView(ui.small("Preview") { previewAnim(a) })
        r.addView(ui.small("Edit") { editAnim(a) })
        r.addView(ui.small("Delete") { deleteAnim(a) })
        c.addView(r)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = ui.dp(8)
        c.layoutParams = lp
        return c
    }

    private fun previewAnim(a: AnimationDef) {
        val m = current()
        RenderUtil.IO.execute {
            val errs = AssetValidator.checkAssets(m.copy(preview = null, animations = listOf(a), defaultAnimation = null, mappings = emptyMap()), dir)
            main.post {
                if (errs.isNotEmpty()) toast(errs.first()) else previewView.show(a, AnimationRegistry(m, dir))
            }
        }
    }

    private fun deleteAnim(a: AnimationDef) {
        AlertDialog.Builder(this).setTitle("Delete '${a.name}'?")
            .setMessage("Event mappings and the default animation that use it will be cleared. You can still discard changes before saving.")
            .setPositiveButton("Delete") { _, _ ->
                draft = current().let { d ->
                    d.copy(
                        animations = d.animations.filter { it.id != a.id },
                        defaultAnimation = d.defaultAnimation?.takeIf { it != a.id },
                        mappings = d.mappings.filterValues { it != a.id }
                    )
                }
                previewView.stop()
                render(false)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun editAnim(a: AnimationDef) {
        val col = ui.column().apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val f = HashMap<String, EditText>()
        fun field(key: String, label: String, v: String, num: Boolean = false) {
            col.addView(ui.text(label, 12f))
            val et = EditText(this).apply {
                setText(v); setSingleLine()
                if (num) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
            f[key] = et; col.addView(et)
        }
        field("name", "Name", a.name)
        field("speed", "Playback speed (0.1 – 10)", a.speed.toString(), true)
        val loop = CheckBox(this).apply { text = "Loop"; isChecked = a.loop }
        col.addView(loop)
        var dirSel = a.direction
        var ordSel = a.ordering
        if (a.format == AnimFormat.PNG) {
            field("fps", "FPS (1 – 120)", a.fps.toString(), true)
            col.addView(ui.text("Playback direction", 12f))
            col.addView(ui.spinner(listOf("Forward", "Reverse"), dirSel.ordinal) { dirSel = Direction.values()[it] })
            if (a.type == PngType.SEQUENCE) {
                col.addView(ui.text("Frame ordering", 12f))
                col.addView(ui.spinner(listOf("As listed in manifest", "Natural file-name order"), ordSel.ordinal) { ordSel = FrameOrdering.values()[it] })
            } else a.sheet?.let { s ->
                field("fw", "Sprite sheet: frame width (px)", s.frameWidth.toString(), true)
                field("fh", "Sprite sheet: frame height (px)", s.frameHeight.toString(), true)
                field("rows", "Sprite sheet: rows", s.rows.toString(), true)
                field("cols", "Sprite sheet: columns", s.columns.toString(), true)
                field("count", "Sprite sheet: total frames", s.frameCount.toString(), true)
            }
        }
        val errView = TextView(this).apply { setTextColor(Color.RED); textSize = 12f }
        col.addView(errView)

        fun build(): AnimationDef {
            fun n(k: String, what: String) = f[k]?.text?.toString()?.trim()?.toFloatOrNull()
                ?: throw IllegalArgumentException("$what must be a number")
            var nd = a.copy(name = f["name"]!!.text.toString().trim(), loop = loop.isChecked, speed = n("speed", "Speed"))
            if (a.format == AnimFormat.PNG) {
                nd = nd.copy(fps = n("fps", "FPS"), direction = dirSel, ordering = ordSel)
                val s = a.sheet
                if (a.type == PngType.SPRITESHEET && s != null) nd = nd.copy(sheet = s.copy(
                    frameWidth = n("fw", "Frame width").toInt(), frameHeight = n("fh", "Frame height").toInt(),
                    rows = n("rows", "Rows").toInt(), columns = n("cols", "Columns").toInt(), frameCount = n("count", "Total frames").toInt()
                ))
            }
            return nd
        }

        val dlg = AlertDialog.Builder(this).setTitle("Edit ${a.name}")
            .setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Apply", null).setNegativeButton("Cancel", null).create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val nd = build()
                    val base = current()
                    val updated = base.copy(animations = base.animations.map { if (it.id == a.id) nd else it })
                    val errs = ManifestParser.validate(updated)
                    if (errs.isNotEmpty()) errView.text = errs.joinToString("\n")
                    else { draft = updated; dlg.dismiss(); render(false) }
                } catch (e: IllegalArgumentException) { errView.text = e.message }
            }
        }
        dlg.show()
    }

    private fun showErrors(title: String, errs: List<String>) {
        AlertDialog.Builder(this).setTitle(title).setMessage(errs.take(12).joinToString("\n• ", "• "))
            .setPositiveButton("OK", null).show()
    }

    private fun save() {
        val m = current()
        val errs = ManifestParser.validate(m)
        if (errs.isNotEmpty()) { showErrors("Can't save", errs); return }
        RenderUtil.IO.execute {
            val ae = AssetValidator.checkAssets(m, dir)
            main.post {
                if (ae.isNotEmpty()) showErrors("Missing or invalid assets", ae)
                else try {
                    repo.save(m)
                    original = m; originalJson = ManifestParser.toJson(m); draft = m
                    if (repo.activeId == m.id) PetService.reloadIfRunning(this)
                    toast("Saved"); render(false)
                } catch (e: Exception) { showErrors("Save failed", listOf(e.message ?: "unknown error")) }
            }
        }
    }

    private fun discard() {
        if (!dirty()) { toast("No changes"); return }
        AlertDialog.Builder(this).setTitle("Discard changes?")
            .setPositiveButton("Discard") { _, _ -> draft = original; previewView.stop(); render(false) }
            .setNegativeButton("Keep editing", null).show()
    }

    @Deprecated("fine for a plain Activity")
    override fun onBackPressed() {
        if (!dirty()) { super.onBackPressed(); return }
        AlertDialog.Builder(this).setTitle("Unsaved changes")
            .setPositiveButton("Save") { _, _ -> save() }
            .setNegativeButton("Discard") { _, _ -> finish() }
            .setNeutralButton("Cancel", null).show()
    }
}
