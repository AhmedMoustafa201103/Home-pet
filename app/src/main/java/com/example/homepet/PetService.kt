package com.example.homepet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class PetService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var pet: PetView? = null
    private val handler = Handler(Looper.getMainLooper())

    private var px = 0f
    private var py = 0f
    private var tx = 0f
    private var ty = 0f
    private var timer = 60
    private val happyTotal = 30
    private var idleRounds = 0
    private var size = 0
    private var screenW = 0
    private var screenH = 0
    private var speed = 0f

    private val loop = object : Runnable {
        override fun run() { step(); handler.postDelayed(this, 33) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        startInForeground()
        if (pet == null) spawn()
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
        val d = resources.displayMetrics
        size = (110 * d.density).toInt()
        screenW = d.widthPixels
        screenH = d.heightPixels
        speed = 2.6f * d.density
        px = (screenW - size) / 2f
        py = screenH / 2f

        lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        val v = PetView(this)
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
                        moved = true; v.mood = PetView.Mood.DRAGGED; v.hop = 0f
                    }
                    if (moved) {
                        px = (e.rawX + offX).coerceIn(0f, (screenW - size).toFloat())
                        py = (e.rawY + offY).coerceIn(0f, (screenH - size).toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) setIdle(40) else { v.mood = PetView.Mood.HAPPY; timer = happyTotal }
                }
                MotionEvent.ACTION_CANCEL -> setIdle(40)
            }
            true
        }

        lp.x = px.toInt(); lp.y = py.toInt()
        try {
            wm.addView(v, lp)
            pet = v
            handler.post(loop)
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun setIdle(frames: Int) {
        pet?.mood = PetView.Mood.IDLE
        timer = frames
    }

    private fun pickTarget() {
        tx = Random.nextInt((screenW - size).coerceAtLeast(1)).toFloat()
        ty = (screenH / 8 + Random.nextInt((screenH * 3 / 4 - size).coerceAtLeast(1))).toFloat()
    }

    private fun step() {
        val v = pet ?: return
        v.t += 1f
        when (v.mood) {
            PetView.Mood.IDLE -> {
                v.hop = 0f
                if (--timer <= 0) {
                    idleRounds++
                    if (idleRounds >= 4 && Random.nextInt(3) == 0) {
                        idleRounds = 0
                        v.mood = PetView.Mood.SLEEP
                        timer = Random.nextInt(150, 300)
                    } else {
                        pickTarget()
                        v.mood = PetView.Mood.WALK
                    }
                }
            }
            PetView.Mood.SLEEP -> if (--timer <= 0) setIdle(20)
            PetView.Mood.WALK -> {
                val dx = tx - px
                val dy = ty - py
                val dist = hypot(dx, dy)
                if (dist <= speed) setIdle(Random.nextInt(30, 100))
                else {
                    px += dx / dist * speed
                    py += dy / dist * speed
                    if (abs(dx) > speed) v.facing = if (dx > 0) 1 else -1
                }
            }
            PetView.Mood.HAPPY -> {
                timer--
                v.hop = sin(PI * (1f - timer.toFloat() / happyTotal)).toFloat() * size * 0.2f
                if (timer <= 0) { v.hop = 0f; setIdle(20) }
            }
            PetView.Mood.DRAGGED -> {}
        }
        lp.x = px.toInt(); lp.y = py.toInt()
        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
        v.invalidate()
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        pet?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        pet = null
        super.onDestroy()
    }
}
