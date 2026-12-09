package com.example.homepet.character

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import java.io.File

/**
 * Plays the active character inside the EXISTING overlay view.
 * Keeps at most two renderers alive: the resting ("base") animation and one event animation.
 */
class CharacterController(private val view: View) {
    private var registry: AnimationRegistry? = null
    private var base: CharacterAnimationRenderer? = null
    private var event: CharacterAnimationRenderer? = null
    private var eventBy: CharacterEvent? = null
    private var locked = false          // a non-looping event animation is playing
    private var preview: Bitmap? = null
    private var gen = 0
    private val dest = RectF()
    private val fit = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    val active: Boolean get() = registry != null
    val canDraw: Boolean get() = registry != null &&
        (preview != null || base?.isReady == true || event?.isReady == true)

    fun setCharacter(m: CharacterManifest?, dir: File?) {
        gen++
        base?.release(); event?.release()
        base = null; event = null; locked = false; eventBy = null; preview = null
        registry = if (m != null && dir != null) AnimationRegistry(m, dir) else null
        val reg = registry
        if (reg == null) { view.invalidate(); return }
        reg.manifest.preview?.let { p ->
            val g = gen
            RenderUtil.IO.execute {
                val b = RenderUtil.decodeScaled(File(reg.dir, p), 512)
                view.post { if (g == gen) { preview = b; view.invalidate() } }
            }
        }
        reg.baseId()?.let { id -> base = load(id, null)?.also { it.play() } }
        view.invalidate()
    }

    private fun load(id: String, by: CharacterEvent?): CharacterAnimationRenderer? {
        val reg = registry ?: return null
        val def = reg.get(id) ?: return null
        val r = reg.createRenderer(def) ?: return null
        r.load(def, reg.dir, object : CharacterAnimationRenderer.Listener {
            override fun onInvalidate() { view.invalidate() }
            override fun onComplete() { if (by != null) view.post { if (event === r) eventDone() } }
        })
        return r
    }

    fun fire(ev: CharacterEvent) {
        val reg = registry ?: return
        if (ev == CharacterEvent.ON_IDLE) { if (!locked) returnToBase(); return }
        val id = reg.idFor(ev)
        if (id == null) {
            if (ev == CharacterEvent.ON_DRAG_END || ev == CharacterEvent.ON_INTERACTION_COMPLETE) returnToBase()
            return
        }
        playEvent(id, ev)
    }

    private fun playEvent(id: String, ev: CharacterEvent) {
        val def = registry?.get(id) ?: return
        event?.release(); event = null
        val r = load(id, ev) ?: return
        event = r; eventBy = ev; locked = !def.loop
        base?.pause()
        r.play()
    }

    private fun eventDone() {
        locked = false
        // An animation started by ON_INTERACTION_COMPLETE never chains again (avoids endless loops).
        if (eventBy == CharacterEvent.ON_INTERACTION_COMPLETE) returnToBase()
        else fire(CharacterEvent.ON_INTERACTION_COMPLETE)
    }

    private fun returnToBase() {
        if (event == null) return
        event?.release(); event = null; eventBy = null; locked = false
        base?.resume()
    }

    fun pause() { base?.pause(); event?.pause() }
    fun resume() { if (event != null) event?.resume() else base?.resume() }

    fun draw(cv: Canvas, w: Float, h: Float) {
        val reg = registry ?: return
        dest.set(0f, 0f, w, h * reg.manifest.footY / 100f)
        val r = event?.takeIf { it.isReady } ?: base?.takeIf { it.isReady }
        if (r != null) { r.draw(cv, dest); return }
        preview?.let { RenderUtil.fit(it.width.toFloat(), it.height.toFloat(), dest, fit); cv.drawBitmap(it, null, fit, paint) }
    }

    fun release() {
        gen++
        base?.release(); event?.release()
        base = null; event = null; registry = null; preview = null
    }
}
