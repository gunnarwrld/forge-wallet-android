package dev.ledgerforge.wallet.feature.send

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SendAccessibilityTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val sek = CurrencyCode.of("SEK")
    private val alice = Wallet(AccountId("alice"), "Alice", Money(100_000, sek), Money(98_750, sek))
    private val bob = Wallet(AccountId("bob"), "Bob", Money(25_000, sek), Money(25_000, sek))

    @Test
    fun `edit step names back, the amount field, and review`() {
        composeRule.setContent {
            ForgeTheme {
                SendContent(
                    state = SendUiState(listOf(alice, bob), alice, bob, amountText = "12.50"),
                    onIntent = {},
                    onCancel = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Back").assertHasClickAction()
        composeRule.onNodeWithText("Amount").assertIsDisplayed()
        composeRule.onNodeWithText("12.50").assertIsDisplayed()
        composeRule.onNodeWithText("Review").assertHasClickAction().assertIsEnabled()
        composeRule.onNodeWithText("From").assertIsDisplayed()
        composeRule.onNodeWithText("To").assertIsDisplayed()
    }

    @Test
    fun `review step names the wallets, the amount, and confirm`() {
        composeRule.setContent {
            ForgeTheme {
                SendContent(
                    state =
                        SendUiState(
                            wallets = listOf(alice, bob),
                            source = alice,
                            destination = bob,
                            amountText = "12.50",
                            step = SendStep.Review,
                            reviewAmount = Money(1_250, sek),
                        ),
                    onIntent = {},
                    onCancel = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription("Back").assertHasClickAction()
        composeRule.onNodeWithText("Alice").assertIsDisplayed()
        composeRule.onNodeWithText("Bob").assertIsDisplayed()
        composeRule.onNodeWithText("12.50", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Confirm and send").assertHasClickAction().assertIsEnabled()
        composeRule.onNodeWithText("Edit").assertHasClickAction()
    }
}
