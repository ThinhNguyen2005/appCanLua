package com.giathinh.canlua.util

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * Haptic feedback utility for confirming user actions (save, lock, error).
 * Respects system haptic settings, checks vibrator availability, and coalesces
 * duplicate triggers within a 45ms window to avoid double-buzzing.
 */
object HapticUtil {

    private const val DEDUP_WINDOW_MS = 45L
    private const val PRIORITY_TICK = 1
    private const val PRIORITY_IMPORTANT = 2

    @Volatile
    private var lastHapticUptimeMs: Long = 0L

    @Volatile
    private var lastPriority: Int = 0

    private fun getVibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private fun isSystemHapticEnabled(context: Context): Boolean = runCatching {
        @Suppress("DEPRECATION")
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    }.getOrDefault(true)

    private fun acquireVibrator(context: Context, priority: Int): Vibrator? {
        if (!isSystemHapticEnabled(context)) return null
        val vibrator = getVibrator(context) ?: return null
        val hasHardware = runCatching { vibrator.hasVibrator() }.getOrDefault(true)
        if (!hasHardware) return null

        val now = runCatching { SystemClock.uptimeMillis() }.getOrDefault(0L)
        if (now > 0L && now - lastHapticUptimeMs < DEDUP_WINDOW_MS && priority <= lastPriority) {
            return null
        }
        lastHapticUptimeMs = now
        lastPriority = priority
        return vibrator
    }

    /** Heavy click — khi lưu thành công, chốt giao dịch */
    fun confirm(context: Context) {
        val vibrator = acquireVibrator(context, PRIORITY_IMPORTANT) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(50)
            }
        }
    }

    /** Light tick — khi nhập số, chuyển tab */
    fun tick(context: Context) {
        val vibrator = acquireVibrator(context, PRIORITY_TICK) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(20)
            }
        }
    }

    /** Error pattern — khi validation lỗi */
    fun error(context: Context) {
        val vibrator = acquireVibrator(context, PRIORITY_IMPORTANT) ?: return
        val pattern = longArrayOf(0, 80, 100, 80)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(pattern, -1)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }
    }

    /**
     * Texture tick — phản hồi cực nhẹ khi gõ từng chữ số trong input lớn.
     */
    fun textHandleMove(context: Context) {
        val vibrator = acquireVibrator(context, PRIORITY_TICK) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(10, 60)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(10)
            }
        }
    }

    /** Phản hồi hoàn thành cột lúa — rung 2 nhịp ngắn cách nhau 80ms */
    fun success(context: Context) {
        val vibrator = acquireVibrator(context, PRIORITY_IMPORTANT) ?: return
        val pattern = longArrayOf(0, 80, 80, 80)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(pattern, -1)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, -1)
            }
        }
    }
}
