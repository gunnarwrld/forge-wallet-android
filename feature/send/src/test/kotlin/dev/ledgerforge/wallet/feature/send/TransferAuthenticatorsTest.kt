package dev.ledgerforge.wallet.feature.send

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import org.junit.Test
import kotlin.test.assertEquals

class TransferAuthenticatorsTest {
    @Test
    fun `API 30 and up accept a strong biometric or the screen lock`() {
        assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, transferAuthenticators(sdkInt = 30))
        assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, transferAuthenticators(sdkInt = 35))
    }

    @Test
    fun `below API 30 a weak biometric or the screen lock, so a phone with only a PIN can send`() {
        assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL, transferAuthenticators(sdkInt = 29))
        assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL, transferAuthenticators(sdkInt = 26))
    }

    @Test
    fun `a phone without a screen lock is told to set one up`() {
        assertEquals(ScreenLockStatus.NoScreenLock, screenLockStatus(deviceSecure = false, BiometricManager.BIOMETRIC_SUCCESS))
        assertEquals(
            ScreenLockStatus.NoScreenLock,
            screenLockStatus(deviceSecure = true, BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED),
        )
    }

    @Test
    fun `a secure phone that can authenticate shows the prompt, anything else is a failure`() {
        assertEquals(ScreenLockStatus.Ready, screenLockStatus(deviceSecure = true, BiometricManager.BIOMETRIC_SUCCESS))
        assertEquals(
            ScreenLockStatus.Unavailable,
            screenLockStatus(deviceSecure = true, BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE),
        )
        assertEquals(
            ScreenLockStatus.Unavailable,
            screenLockStatus(deviceSecure = true, BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED),
        )
    }
}
