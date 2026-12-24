package dev.ledgerforge.wallet.feature.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/** On the phone size of the screenshots: on Robolectric's small default screen the taps can land on another control. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h914dp-420dpi")
class HomeAccessibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `home names its wallets, send action, refresh, and activity heading`() {
        val sek = CurrencyCode.of("SEK")
        composeRule.setContent {
            ForgeTheme {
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
                                ),
                        ),
                    onIntent = {},
                    onSendClick = {},
                    onSeeAllActivity = {},
                )
            }
        }

        composeRule.onAllNodesWithText("Alice").assertCountEquals(2)
        composeRule.onNodeWithText("Bob").assertIsDisplayed()
        composeRule.onNodeWithText("Refresh").assertHasClickAction()
        composeRule.onNodeWithText("Send money").assertHasClickAction()
        composeRule.onNode(hasText("Activity") and isHeading()).assertIsDisplayed()
        composeRule.onNodeWithText("See all").assertHasClickAction()
    }

    @Test
    fun `refresh, send money and see all reach their handlers`() {
        val sek = CurrencyCode.of("SEK")
        val intents = mutableListOf<HomeIntent>()
        var sendClicks = 0
        var seeAllClicks = 0
        composeRule.setContent {
            ForgeTheme {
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
                                ),
                        ),
                    onIntent = { intents += it },
                    onSendClick = { sendClicks++ },
                    onSeeAllActivity = { seeAllClicks++ },
                )
            }
        }

        composeRule.onNodeWithText("Refresh").performClick()
        assertEquals(listOf<HomeIntent>(HomeIntent.Refresh), intents)

        composeRule.onNodeWithText("Send money").performClick()
        composeRule.onNodeWithText("See all").performClick()

        assertEquals(1, sendClicks)
        assertEquals(1, seeAllClicks)
        assertEquals(listOf<HomeIntent>(HomeIntent.Refresh), intents)
    }
}
