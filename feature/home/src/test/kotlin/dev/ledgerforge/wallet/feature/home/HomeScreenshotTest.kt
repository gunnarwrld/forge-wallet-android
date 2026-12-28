package dev.ledgerforge.wallet.feature.home

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** Home with wallets and recent activity. Record with recordRoborazziDebug; CI runs verifyRoborazziDebug. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h914dp-420dpi")
class HomeScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeWithWallets() {
        val sek = CurrencyCode.of("SEK")
        composeRule.setContent {
            ForgeTheme(darkTheme = false) {
                HomeContent(
                    state =
                        HomeUiState(
                            isLoading = false,
                            wallets =
                                listOf(
                                    Wallet(AccountId("alice"), "Alice", Money(100_000, sek), Money(98_750, sek)),
                                    Wallet(AccountId("bob"), "Bob", Money(25_000, sek), Money(25_000, sek)),
                                ),
                            activity =
                                listOf(
                                    ActivityItem("1", "Alice", Money(-1_250, sek), Instant.EPOCH, ActivityStatus.Pending),
                                    ActivityItem("2", "Bob", Money(700, sek), Instant.EPOCH, ActivityStatus.Posted),
                                ),
                        ),
                    onIntent = {},
                    onSendClick = {},
                    onSeeAllActivity = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage()
    }
}
