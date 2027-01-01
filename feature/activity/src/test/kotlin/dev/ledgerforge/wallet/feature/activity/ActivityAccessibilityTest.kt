package dev.ledgerforge.wallet.feature.activity

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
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
class ActivityAccessibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `activity names back, a failed row's actions, and a pending row`() {
        val sek = CurrencyCode.of("SEK")
        composeRule.setContent {
            ForgeTheme {
                ActivityContent(
                    state =
                        ActivityUiState(
                            isLoading = false,
                            items =
                                listOf(
                                    ActivityItem(
                                        "1",
                                        "Alice",
                                        Money(-400, sek),
                                        Instant.EPOCH,
                                        ActivityStatus.Failed(TransferFailure.AccountNotFound),
                                    ),
                                    ActivityItem("2", "Alice", Money(-1_250, sek), Instant.now(), ActivityStatus.Pending),
                                ),
                        ),
                    onIntent = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Back").assertHasClickAction()
        composeRule.onNodeWithText("Failed: account not found").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertHasClickAction()
        composeRule.onNodeWithText("Dismiss").assertHasClickAction()
        composeRule.onNodeWithText("Pending").assertIsDisplayed()
    }

    @Test
    fun `an old pending row shows the stuck text and still cannot be dismissed`() {
        val sek = CurrencyCode.of("SEK")
        composeRule.setContent {
            ForgeTheme {
                ActivityContent(
                    state =
                        ActivityUiState(
                            isLoading = false,
                            items =
                                listOf(
                                    ActivityItem(
                                        "stuck-1",
                                        "Alice",
                                        Money(-1_250, sek),
                                        Instant.EPOCH,
                                        ActivityStatus.Pending,
                                        attemptCount = 5,
                                    ),
                                ),
                        ),
                    onIntent = {},
                    onBack = {},
                )
            }
        }

        composeRule
            .onNodeWithText("Still can't reach Ledger Forge. Your money has not been confirmed as moved.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").assertDoesNotExist()
        composeRule.onNodeWithText("Retry").assertDoesNotExist()
        composeRule.onNodeWithText("Failed: refused by Ledger Forge").assertDoesNotExist()
    }

    @Test
    fun `retry and dismiss name the failed row, and back leaves`() {
        val sek = CurrencyCode.of("SEK")
        val intents = mutableListOf<ActivityIntent>()
        var backs = 0
        composeRule.setContent {
            ForgeTheme {
                ActivityContent(
                    state =
                        ActivityUiState(
                            isLoading = false,
                            items =
                                listOf(
                                    ActivityItem(
                                        "failed-1",
                                        "Alice",
                                        Money(-400, sek),
                                        Instant.EPOCH,
                                        ActivityStatus.Failed(TransferFailure.AccountNotFound),
                                    ),
                                    ActivityItem("pending-2", "Alice", Money(-1_250, sek), Instant.now(), ActivityStatus.Pending),
                                ),
                        ),
                    onIntent = { intents += it },
                    onBack = { backs++ },
                )
            }
        }

        composeRule.onNodeWithText("Retry").performClick()
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(ActivityIntent.Retry("failed-1"), ActivityIntent.Dismiss("failed-1")), intents)
        assertEquals(1, backs)
    }
}
