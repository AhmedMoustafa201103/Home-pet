package com.example.homepet

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Reads icon names + positions from the launcher so the pet can treat them as solid ground. */
class IconScanService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var launchers: Set<String> = emptySet()
    private var pending = false

    override fun onServiceConnected() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launchers = packageManager.queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }.toSet()
        schedule()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.packageName == packageName) return
        schedule()
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        World.platforms = emptyList()
        return super.onUnbind(intent)
    }

    private fun schedule() {
        if (pending) return
        pending = true
        handler.postDelayed({ pending = false; scan() }, 250)
    }

    private fun scan() {
        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString().orEmpty()
        World.foreground = pkg
        if (pkg !in launchers) { World.platforms = emptyList(); return }
        val out = ArrayList<Platform>()
        collect(root, out, resources.displayMetrics.density, 0)
        World.platforms = out
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<Platform>, d: Float, depth: Int) {
        if (depth > 40) return
        val r = Rect()
        n.getBoundsInScreen(r)
        val label = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
        val w = r.width() / d
        val h = r.height() / d
        if (label.isNotEmpty() && n.isVisibleToUser && w in 32f..140f && h in 32f..170f) {
            out.add(Platform(label, r))
            return
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { collect(it, out, d, depth + 1) }
    }
}
