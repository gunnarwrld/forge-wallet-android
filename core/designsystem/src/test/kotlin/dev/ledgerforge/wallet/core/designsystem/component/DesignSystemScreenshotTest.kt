package dev.ledgerforge.wallet.core.designsystem.component

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goldens for the shared components. Record with recordRoborazziDebug; CI runs verifyRoborazziDebug. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h914dp-420dpi")
class DesignSystemScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val sek = CurrencyCode.of("SEK")

    @Test
    fun amountText() {
        capture { AmountText(money = Money(123_450, sek), style = ForgeTheme.amounts.balance) }
    }

    @Test
    fun balanceCard() {
        capture { BalanceCard(name = "Alice", balance = Money(97_250, sek), supportingText = "SEK 3.00 pending") }
    }

    @Test
    fun primaryButton() {
        capture { PrimaryButton(text = "Send", onClick = {}) }
    }

    @Test
    fun transactionRow() {
        capture {
            Column {
                TransactionRow(title = "Bob", amount = Money(700, sek))
                TransactionRow(title = "Alice", amount = Money(-1_250, sek), supportingText = "Pending")
                TransactionRow(
                    title = "Alice",
                    amount = Money(-400, sek),
                    supportingText = "Failed: account not found",
                    actions = { TextButton(onClick = {}) { Text("Retry") } },
                )
            }
        }
    }

    @Test
    fun sectionHeader() {
        capture { SectionHeader(title = "Activity", actionLabel = "See all") }
    }

    @Test
    fun emptyState() {
        capture { EmptyState(message = "No wallets yet.") }
    }

    private fun capture(content: @Composable () -> Unit) {
        composeRule.setContent { ForgeTheme(darkTheme = false) { content() } }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage()
    }
}
