package dev.ledgerforge.wallet.feature.send

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Send edit and review. Record with recordRoborazziDebug; CI runs verifyRoborazziDebug. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h914dp-420dpi")
class SendScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val sek = CurrencyCode.of("SEK")
    private val alice = Wallet(AccountId("alice"), "Alice", Money(100_000, sek), Money(98_750, sek))
    private val bob = Wallet(AccountId("bob"), "Bob", Money(25_000, sek), Money(25_000, sek))

    @Test
    fun edit() {
        capture(SendUiState(listOf(alice, bob), alice, bob, amountText = "12.50"))
    }

    @Test
    fun review() {
        capture(
            SendUiState(
                wallets = listOf(alice, bob),
                source = alice,
                destination = bob,
                amountText = "12.50",
                step = SendStep.Review,
                reviewAmount = Money(1_250, sek),
            ),
        )
    }

    private fun capture(state: SendUiState) {
        composeRule.setContent {
            ForgeTheme(darkTheme = false) {
                SendContent(state = state, onIntent = {}, onCancel = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage()
    }
}
