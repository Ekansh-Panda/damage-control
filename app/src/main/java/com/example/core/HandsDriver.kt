package com.example.core

/**
 * Unified eyes + hands command API shared by both the real FeriAccessibilityService
 * and the in-memory DemoHandsDriver.
 */
interface HandsDriver {
    val modeName: String
    fun currentPackageName(): String = snapshot().packageName
    fun snapshot(): ScreenSnapshot
    suspend fun tapText(label: String): HandResult
    suspend fun tapXY(x: Float, y: Float): HandResult
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): HandResult
    suspend fun type(text: String): HandResult
    suspend fun back(): HandResult
    suspend fun home(): HandResult
    suspend fun openApp(packageName: String): HandResult
    suspend fun longClickText(label: String): HandResult = tapText(label)
    suspend fun scroll(forward: Boolean): HandResult = swipe(540f, if (forward) 1600f else 600f, 540f, if (forward) 500f else 1700f, 320L)
    suspend fun openNotifications(): HandResult = HandResult.Err("unsupported", "Notifications action unsupported")
    suspend fun lockScreen(): HandResult = HandResult.Err("unsupported", "Lock screen unsupported")
}
