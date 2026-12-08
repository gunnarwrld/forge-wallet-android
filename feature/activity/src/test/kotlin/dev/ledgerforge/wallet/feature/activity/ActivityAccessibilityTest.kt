package dev.ledgerforge.wallet.feature.activity

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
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
                                    ActivityItem("2", "Alice", Money(-1_250, sek), Instant.EPOCH, ActivityStatus.Pending),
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
}
