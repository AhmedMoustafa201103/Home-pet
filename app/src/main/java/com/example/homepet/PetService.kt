package com.example.homepet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.res.Configuration
import com.example.homepet.icons.ScreenMetrics
import com.example.homepet.character.CharacterController
import com.example.homepet.character.CharacterEvent
import com.example.homepet.character.CharacterRepository
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import com.example.homepet.PetView.Mood
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.random.Random

/** The pet's body + physics. Icons from World.platforms are solid ground (one-way platforms). */
class PetService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var theme: PetTheme
    private var pet: PetView? = null
    private val handler = Handler(Looper.getMainLooper())

    private var px = 0f; private var py = 0f      // window top-left (screen px)
    private var vx = 0f; private var vy = 0f      // px per tick
    private var onGround = false
    private var timer = 30
    private var idleRounds = 0
    private var walkTargetX = 0f

    private var d = 1f
    private var size = 0
    private var screenW = 0; private var screenH = 0
    private var foot = 0f            // distance from window top to the feet
    private var g = 0f; private var tol = 0f; private var maxFall = 0f
    private var floorY = 0f; private var topInset = 0f; private var walkSpeed = 0f

    private class Support(val y: Float, val plat: Platform?)
    private class Tgt(val x: Float, val top: Float)

    // --- keyboard platform ---------------------------------------------------------------------------------------
    // While a keyboard is visible it is the only ground (icons belong to another screen). Moves between grounds are a
    // short eased hop (Glide); everything else is the normal physics.
    private class Glide(
        val fromX: Float, val fromY: Float, val toX: Float, val toY: Float,
        val start: Long, val dur: Long, val arc: Float, val returning: Boolean
    )
    private var kb: Platform? = null               // keyboard platform the pet has adopted
    private var glide: Glide? = null
    private var preKbX = 0f; private var preKbY = 0f; private var hasPreKb = false   // where to go back to

    private val loop = object : Runnable {
        override fun run() { step(); handler.postDelayed(this, 33) }
    }

    private lateinit var repo: CharacterRepository
    private lateinit var controller: CharacterController

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                handler.removeCallbacks(loop); controller.pause()
            } else if (i.action == Intent.ACTION_SCREEN_ON) {
                handler.removeCallbacks(loop); handler.post(loop)
                controller.resume(); controller.fire(CharacterEvent.ON_SCREEN_WAKE)
            }
        }
    }

    companion object {
        @Volatile var running = false
        fun reloadIfRunning(ctx: Context) {
            if (running) ctx.startForegroundService(Intent(ctx, PetService::class.java).setAction("RELOAD"))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        startInForeground()
        if (pet == null) spawn() else if (intent?.action == "RELOAD") applyTheme()
        return START_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pet", "Home pet", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, PetService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "pet")
            .setSmallIcon(android.R.drawable.star_on)
            .setContentTitle("Your pet is out playing")
            .setContentText("Tap Stop to send it to bed")
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun spawn() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        computeMetrics()

        repo = CharacterRepository.create(this)
        theme = PetTheme.load(this)
        val ch = repo.active()
        size = (((ch?.sizeDp) ?: theme.sizeDp) * d).toInt()
        foot = size * (ch?.footY ?: theme.footY) / 100f
        px = (screenW - size) / 2f
        py = screenH * 0.2f

        // Same screen-origin overlay setup as the icon debug overlay, so detected icon rectangles (screen coordinates)
        // and the pet's window coordinates are the same space regardless of status bar / nav bar / cutout.
        lp = ScreenMetrics.overlayParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )

        val v = PetView(this)
        v.theme = theme
        controller = CharacterController(v)
        v.character = controller
        controller.setCharacter(ch, ch?.let { repo.dir(it.id) })
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var offX = 0f; var offY = 0f; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    offX = px - e.rawX; offY = py - e.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot(e.rawX - downX, e.rawY - downY) > slop) {
                        moved = true; v.mood = Mood.DRAGGED; vx = 0f; vy = 0f; onGround = false
                        controller.fire(CharacterEvent.ON_DRAG_START)
                    }
                    if (moved) {
                        px = (e.rawX + offX).coerceIn(0f, (screenW - size).toFloat())
                        py = (e.rawY + offY).coerceIn(0f, floorY - foot)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) { v.mood = Mood.AIR; vx = 0f; vy = 0f; onGround = false; controller.fire(CharacterEvent.ON_DRAG_END) }
                    else {                                  // tap: a real hop
                        v.mood = Mood.HAPPY
                        controller.fire(CharacterEvent.ON_TAP)
                        if (onGround) { vy = -sqrt(2f * g * 30f * d); onGround = false }
                    }
                }
                MotionEvent.ACTION_CANCEL -> { v.mood = Mood.AIR; vx = 0f; vy = 0f; onGround = false }
            }
            true
        }

        lp.x = px.toInt(); lp.y = py.toInt()
        try {
            wm.addView(v, lp)
            pet = v
            handler.post(loop)
            running = true
            val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, f)
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun computeMetrics() {
        d = resources.displayMetrics.density
        val b = ScreenMetrics.bounds(wm)
        screenW = b.width(); screenH = b.height()
        g = 0.5f * d; maxFall = 28f * d; tol = 4f * d; walkSpeed = 2.2f * d; topInset = 4f * d
        floorY = screenH - 24f * d
    }

    /** Rotation / display-size / density change: re-measure the screen so physics matches the new icon coordinates. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val v = pet ?: return
        computeMetrics()
        val ch = repo.active()
        size = (((ch?.sizeDp) ?: theme.sizeDp) * d).toInt()
        foot = size * (ch?.footY ?: theme.footY) / 100f
        lp.width = size; lp.height = size
        px = px.coerceIn(0f, (screenW - size).toFloat().coerceAtLeast(0f))
        py = py.coerceIn(0f, (floorY - foot).coerceAtLeast(0f))
        vx = 0f; vy = 0f                 // gravity re-settles the pet against the freshly scanned icons
        v.invalidate()
    }

    private fun applyTheme() {
        val v = pet ?: return
        theme = PetTheme.load(this)
        val ch = repo.active()
        size = (((ch?.sizeDp) ?: theme.sizeDp) * d).toInt()
        foot = size * (ch?.footY ?: theme.footY) / 100f
        lp.width = size; lp.height = size
        v.theme = theme
        controller.setCharacter(ch, ch?.let { repo.dir(it.id) })   // releases the old character's resources
    }

    private fun setIdle(frames: Int) { pet?.mood = Mood.IDLE; timer = frames; controller.fire(CharacterEvent.ON_IDLE) }

    /** Highest surface the feet are resting on / landing on this tick (icons are one-way platforms). */
    private fun findSupport(prevFeet: Float, feet: Float): Support? {
        val cx = px + size / 2f
        var best: Support? = null
        for (pl in groundPlatforms()) {
            if (cx < pl.rect.left || cx > pl.rect.right) continue
            val top = surfaceY(pl)
            if (top >= prevFeet - tol && top <= feet + tol && (best == null || top < best.y)) best = Support(top, pl)
        }
        if (floorY <= feet + tol && (best == null || floorY < best.y)) best = Support(floorY, null)
        return best
    }

    private fun startWalk() {
        val v = pet ?: return
        val feet = py + foot
        val pl = findSupport(feet - 1f, feet + 1f)?.plat
        walkTargetX = if (pl != null) {
            val lo = pl.rect.left + 8f * d
            val hi = pl.rect.right - 8f * d
            if (hi > lo) Random.nextFloat() * (hi - lo) + lo else pl.rect.exactCenterX()
        } else Random.nextFloat() * (screenW - size) + size / 2f
        v.mood = Mood.WALK
    }

    private fun tryJump(): Boolean {
        if (kb != null) return false               // never hop off the keyboard: stay on it while it is visible
        val v = pet ?: return false
        val feet = py + foot
        val cx = px + size / 2f
        val targets = ArrayList<Tgt>()
        for (pl in World.platforms) {
            val top = pl.rect.top + topInset
            if (abs(top - feet) < tol * 2 && cx >= pl.rect.left && cx <= pl.rect.right) continue
            if (feet - top > 320f * d) continue
            val lo = pl.rect.left + 8f * d
            val hi = pl.rect.right - 8f * d
            val x = if (hi > lo) Random.nextFloat() * (hi - lo) + lo else pl.rect.exactCenterX()
            targets.add(Tgt(x, top))
        }
        if (feet < floorY - tol * 2) targets.add(Tgt(Random.nextFloat() * (screenW - size) + size / 2f, floorY))
        if (targets.isEmpty()) return false
        targets.sortBy { abs(it.x - cx) + abs(it.top - feet) }
        val t = targets.take(6).random()

        val tx = t.x.coerceIn(size / 2f, screenW - size / 2f)
        val h = feet - t.top                       // >0 = target is higher
        val big = maxOf(h, 0f) + 36f * d           // apex height above current feet
        vy = -sqrt(2f * g * big)
        val up = sqrt(2f * big / g)
        val down = sqrt(2f * (big - h) / g)
        val dx = tx - cx
        vx = dx / (up + down)
        onGround = false
        v.mood = Mood.AIR
        if (abs(dx) > 4f) v.facing = if (dx > 0) 1 else -1
        return true
    }

    private fun decide() {
        val v = pet ?: return
        idleRounds++
        val r = Random.nextInt(100)
        when {
            idleRounds >= 4 && r < 35 -> { idleRounds = 0; v.mood = Mood.SLEEP; timer = Random.nextInt(150, 300) }
            r < 45 -> startWalk()
            else -> if (!tryJump()) startWalk()
        }
    }

    /** Surfaces the feet can land on right now: just the keyboard while it is up, otherwise the home screen icons. */
    private fun groundPlatforms(): List<Platform> = kb?.let { listOf(it) } ?: World.platforms

    /** Y of the surface. The keyboard edge is used exactly (feet on the real top edge); icons keep their small sink. */
    private fun surfaceY(pl: Platform): Float =
        if (pl.type == PlatformType.KEYBOARD_GROUND) pl.rect.top.toFloat() else pl.rect.top + topInset

    private fun validKeyboard(p: Platform?): Platform? {
        if (p == null) return null
        val r = p.rect
        // Re-check against the pet's current screen size: a rectangle from before a rotation must not be trusted.
        return if (r.width() > 0 && r.height() > 0 && r.left >= 0 && r.right <= screenW && r.top > 0 && r.bottom <= screenH) p else null
    }

    private fun sameRect(a: Platform, b: Platform) = a.rect == b.rect

    /** Adopt / update / drop the keyboard platform published in World. Cheap: two reads and a compare per tick. */
    private fun syncKeyboard(v: PetView) {
        val cur = validKeyboard(World.keyboard)
        val old = kb
        when {
            cur == null && old == null -> {}
            old == null && cur != null -> {
                // Keyboard appeared. Remember where the pet was so it can return there (keep the earlier spot if we
                // were already on our way back when the keyboard reappeared).
                val g = glide
                if (g != null && g.returning) { preKbX = g.toX; preKbY = g.toY } else { preKbX = px; preKbY = py }
                hasPreKb = true
                kb = cur
                if (v.mood != Mood.DRAGGED) moveOntoKeyboardIfNeeded(v, cur)
            }
            old != null && cur != null -> {
                if (!sameRect(old, cur)) {                     // height / position / width changed: re-target smoothly
                    kb = cur
                    if (v.mood != Mood.DRAGGED) { onGround = false; moveOntoKeyboard(v, cur) }
                }
            }
            else -> {                                           // keyboard gone: hop back to where the pet was
                kb = null
                onGround = false
                if (hasPreKb && v.mood != Mood.DRAGGED) {
                    val tx = preKbX.coerceIn(0f, (screenW - size).toFloat().coerceAtLeast(0f))
                    val ty = preKbY.coerceIn(0f, (floorY - foot).coerceAtLeast(0f))
                    startGlide(v, tx, ty, returning = true)
                }
                hasPreKb = false
            }
        }
        // Rescue: pet ended up behind the keyboard or beside a floating one (drag, rotation, resize): hop onto it.
        val k = kb
        if (k != null && glide == null && v.mood != Mood.DRAGGED) {
            val cx = px + size / 2f
            if (py + foot > k.rect.top + tol * 2 || cx < k.rect.left || cx > k.rect.right) moveOntoKeyboard(v, k)
        }
    }

    /** Pet already above the keyboard and inside its width: gravity lands it. Otherwise hop onto it. */
    private fun moveOntoKeyboardIfNeeded(v: PetView, k: Platform) {
        val cx = px + size / 2f
        val below = py + foot > k.rect.top + tol
        if (below || cx < k.rect.left || cx > k.rect.right) moveOntoKeyboard(v, k)
    }

    private fun moveOntoKeyboard(v: PetView, k: Platform) {
        val margin = minOf(size / 2f, k.rect.width() / 2f)
        val cx = (px + size / 2f).coerceIn(k.rect.left + margin, k.rect.right - margin)
        val tx = (cx - size / 2f).coerceIn(0f, (screenW - size).toFloat().coerceAtLeast(0f))
        startGlide(v, tx, k.rect.top - foot, returning = false)   // feet exactly on the keyboard's top edge
    }

    private fun startGlide(v: PetView, tx: Float, ty: Float, returning: Boolean) {
        val dist = hypot(tx - px, ty - py)
        if (dist < 1f) { px = tx; py = ty; return }
        val dur = (320f + dist / d * 0.9f).toLong().coerceIn(320L, 800L)
        glide = Glide(px, py, tx, ty, SystemClock.uptimeMillis(), dur, minOf(dist * 0.25f, 28f * d), returning)
        if (abs(tx - px) > 4f) v.facing = if (tx > px) 1 else -1
        vx = 0f; vy = 0f; onGround = false
        v.mood = Mood.AIR
    }

    /** Advance an active glide. Returns true when this tick was fully handled by it. */
    private fun runGlide(v: PetView): Boolean {
        val g = glide ?: return false
        if (v.mood == Mood.DRAGGED) { glide = null; return false }     // the user grabbed the pet: they win
        val t = ((SystemClock.uptimeMillis() - g.start).toFloat() / g.dur).coerceIn(0f, 1f)
        val e = t * t * (3f - 2f * t)                                   // smoothstep: eases in and out
        px = g.fromX + (g.toX - g.fromX) * e
        py = g.fromY + (g.toY - g.fromY) * e - sin(PI * t).toFloat() * g.arc   // small arc = a hop, not a slide
        vx = 0f; vy = 0f; onGround = false
        if (v.mood != Mood.AIR) v.mood = Mood.AIR
        if (t >= 1f) { glide = null; px = g.toX; py = g.toY }           // exact end; next tick's physics lands the feet
        return true
    }

    private fun step() {
        val v = pet ?: return
        v.t += 1f

        syncKeyboard(v)
        if (runGlide(v)) {
            lp.x = px.toInt(); lp.y = py.toInt()
            try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
            v.invalidate()
            return
        }

        if (v.mood != Mood.DRAGGED) {
            val prevFeet = py + foot
            vy = (vy + g).coerceAtMost(maxFall)
            py += vy
            px = (px + vx).coerceIn(0f, (screenW - size).toFloat())
            val sy = findSupport(prevFeet, py + foot)
            if (sy != null && vy >= 0f) {
                py = sy.y - foot
                vy = 0f
                if (!onGround && (v.mood == Mood.AIR || v.mood == Mood.HAPPY)) {
                    vx = 0f; setIdle(Random.nextInt(25, 60))
                }
                onGround = true
            } else {
                onGround = false
                if (v.mood == Mood.IDLE || v.mood == Mood.WALK || v.mood == Mood.SLEEP) v.mood = Mood.AIR
            }
        }

        if (onGround) {
            when (v.mood) {
                Mood.IDLE -> { vx = 0f; if (--timer <= 0) decide() }
                Mood.SLEEP -> { vx = 0f; if (--timer <= 0) setIdle(20) }
                Mood.WALK -> {
                    val dx = walkTargetX - (px + size / 2f)
                    if (abs(dx) <= walkSpeed) { vx = 0f; setIdle(Random.nextInt(30, 100)) }
                    else { vx = sign(dx) * walkSpeed; v.facing = if (dx > 0) 1 else -1 }
                }
                else -> {}
            }
        }

        lp.x = px.toInt(); lp.y = py.toInt()
        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
        v.invalidate()
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        running = false
        kb = null; glide = null
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        if (::controller.isInitialized) controller.release()
        pet?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        pet = null
        super.onDestroy()
    }
}
