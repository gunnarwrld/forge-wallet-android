package dev.ledgerforge.wallet

import android.app.Activity
import android.view.WindowManager

/**
 * Release builds hide the window from screenshots, screen capture and the Recents preview.
 * Debug builds leave capture on so screenshot tests and README pictures still work.
 * This is the only place that decides.
 */
internal fun hideBalancesFromCapture(debug: Boolean = BuildConfig.DEBUG): Boolean = !debug

internal fun Activity.applyCaptureProtection() {
    if (hideBalancesFromCapture()) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
