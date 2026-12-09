package com.example.homepet

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.example.homepet.character.CharacterLibraryActivity
import com.example.homepet.character.CharacterRepository
import java.io.File

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        root.addView(TextView(this).apply { text = "🐾 Home Pet 2"; textSize = 30f; gravity = Gravity.CENTER })
        root.addView(TextView(this).apply {
            text = "Your pet lives on your home screen and stands on your real icons. Its look comes from a theme file you can edit."
            textSize = 14f; gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(16))
        })
        status = TextView(this).apply { textSize = 14f; setPadding(0, 0, 0, dp(16)) }
        root.addView(status)

        fun btn(label: String, action: () -> Unit) = Button(this).apply {
            text = label; setOnClickListener { action() }
        }
        root.addView(btn("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(btn("2. Enable icon vision (Accessibility)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "Find Home Pet and turn it on", Toast.LENGTH_LONG).show()
        })
        root.addView(btn("3. Wake up the pet") { startPet("START") })
        root.addView(btn("Choose theme file (.json)") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            }, 42)
        })
        root.addView(btn("Characters (import & edit)") {
            startActivity(Intent(this, CharacterLibraryActivity::class.java))
        })
        root.addView(btn("Reset to default theme") {
            File(filesDir, "theme.json").delete(); startPet("RELOAD", quiet = true); refresh()
        })
        root.addView(btn("Send pet to bed") { stopService(Intent(this, PetService::class.java)) })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun a11yOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return s?.contains("$packageName/") == true
    }

    private fun refresh() {
        val themeName = try { PetTheme.load(this).name } catch (_: Exception) { "?" }
        status.text = (if (Settings.canDrawOverlays(this)) "✅ Overlay permission\n" else "⚠️ Overlay permission needed (step 1)\n") +
            (if (a11yOn()) "✅ Icon vision on\n" else "⚠️ Icon vision off — pet will only stand on the screen bottom (step 2)\n") +
            "🎨 Theme: $themeName\n🎭 Character: ${CharacterRepository.create(this).active()?.name ?: "built-in pet"}"
    }

    @Deprecated("fine for a plain Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 42 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val th = PetTheme.parse(text)            // validates before saving
            File(filesDir, "theme.json").writeText(text)
            Toast.makeText(this, "Theme loaded: ${th.name}", Toast.LENGTH_SHORT).show()
            startPet("RELOAD", quiet = true)
        } catch (e: Exception) {
            Toast.makeText(this, "Invalid theme file: ${e.message}", Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun startPet(action: String, quiet: Boolean = false) {
        if (!Settings.canDrawOverlays(this)) {
            if (!quiet) Toast.makeText(this, "Grant overlay permission first", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        startForegroundService(Intent(this, PetService::class.java).setAction(action))
        if (!quiet) Toast.makeText(this, "Go home and say hi!", Toast.LENGTH_SHORT).show()
    }
}
