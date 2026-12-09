package com.example.homepet

import android.graphics.Rect

/** A thing the pet can stand on: one home screen icon (screen coordinates). */
class Platform(val label: String, val rect: Rect)

object World {
    @Volatile var platforms: List<Platform> = emptyList()
    @Volatile var foreground: String = ""   // package in front (used by the conversation update later)
}
