package com.Two.assistant.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.Two.assistant.safety.MoneyBlock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

class TwoAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: TwoAccessibilityService? = null
            private set

        @Volatile
        var lastActivePackage: String? = null
            private set

        fun isConnected(): Boolean {
            return instance != null
        }

        fun isServiceEnabled(context: Context): Boolean {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices.contains(context.packageName)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        lastActivePackage = pkg
        // Real-time lowest-layer safety check: if banking/UPI app opened, refuse interaction
        if (MoneyBlock.isBlockedPackage(pkg)) {
            return
        }
    }

    override fun onInterrupt() {
        instance = null
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun isCurrentScreenBlockedBySafety(): Boolean {
        val activePkg = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
            null
        } ?: lastActivePackage ?: ""
        if (activePkg.isNotBlank() && MoneyBlock.isBlockedPackage(activePkg)) {
            return true
        }
        return try {
            windows?.any { win ->
                val pkg = win.root?.packageName?.toString() ?: ""
                pkg.isNotBlank() && MoneyBlock.isBlockedPackage(pkg)
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun getRootNode(): AccessibilityNodeInfo? {
        if (isCurrentScreenBlockedBySafety()) {
            return null // Never leak or operate on financial/banking screens
        }
        val activeRoot = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }
        if (activeRoot != null) {
            val pkg = activeRoot.packageName?.toString() ?: ""
            if (!MoneyBlock.isBlockedPackage(pkg)) return activeRoot
        }
        return getRootNodes().firstOrNull()
    }

    fun getRootNodes(): List<AccessibilityNodeInfo> {
        if (isCurrentScreenBlockedBySafety()) {
            return emptyList()
        }
        val roots = mutableListOf<AccessibilityNodeInfo>()
        try {
            rootInActiveWindow?.let { active ->
                val pkg = active.packageName?.toString() ?: ""
                if (!MoneyBlock.isBlockedPackage(pkg)) {
                    roots.add(active)
                }
            }
        } catch (_: Exception) {}

        try {
            val allWins = windows ?: emptyList()
            for (win in allWins) {
                val r = win.root ?: continue
                val pkg = r.packageName?.toString() ?: ""
                if (pkg.isNotBlank() && MoneyBlock.isBlockedPackage(pkg)) continue
                if (roots.none { it == r }) {
                    roots.add(r)
                }
            }
        } catch (_: Exception) {}

        return roots
    }

    suspend fun captureScreenJpegBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (isCurrentScreenBlockedBySafety()) return null

        return withTimeoutOrNull(3000L) {
            suspendCancellableCoroutine { cont ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                try {
                                    val hwBuf = screenshot.hardwareBuffer
                                    val colorSpace = screenshot.colorSpace
                                    val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuf, colorSpace)
                                    if (hwBitmap == null) {
                                        hwBuf.close()
                                        if (cont.isActive) cont.resume(null)
                                        return
                                    }
                                    val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    hwBitmap.recycle()
                                    hwBuf.close()

                                    if (softBitmap == null) {
                                        if (cont.isActive) cont.resume(null)
                                        return
                                    }

                                    val maxDim = maxOf(softBitmap.width, softBitmap.height)
                                    val scaled = if (maxDim > 960) {
                                        val ratio = 960f / maxDim.toFloat()
                                        val w = (softBitmap.width * ratio).toInt().coerceAtLeast(1)
                                        val h = (softBitmap.height * ratio).toInt().coerceAtLeast(1)
                                        val s = Bitmap.createScaledBitmap(softBitmap, w, h, true)
                                        softBitmap.recycle()
                                        s
                                    } else {
                                        softBitmap
                                    }

                                    val baos = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos)
                                    scaled.recycle()
                                    val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                    if (cont.isActive) cont.resume(b64)
                                } catch (_: Exception) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    )
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }
}
