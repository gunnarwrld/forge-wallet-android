package dev.ledgerforge.wallet.feature.send

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** On the phone size of the screenshots: on Robolectric's small default screen the taps can land on another control. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h914dp-420dpi")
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

    @Test
    fun `typing an amount, then review, then confirm sends those intents in order`() {
        val intents = mutableListOf<SendIntent>()
        var state by mutableStateOf(SendUiState(listOf(alice, bob), alice, bob))
        composeRule.setContent {
            ForgeTheme {
                SendContent(
                    state = state,
                    onIntent = { intent ->
                        intents += intent
                        state =
                            when (intent) {
                                is SendIntent.EditAmount -> state.copy(amountText = intent.text)
                                SendIntent.Review -> state.copy(step = SendStep.Review, reviewAmount = Money(1_250, sek))
                                else -> state
                            }
                    },
                    onCancel = {},
                )
            }
        }

        composeRule.onNode(hasSetTextAction()).performTextReplacement("12.50")
        composeRule.onNodeWithText("Review").performClick()
        composeRule.onNodeWithText("Confirm and send").performClick()

        assertEquals(listOf(SendIntent.EditAmount("12.50"), SendIntent.Review, SendIntent.Confirm), intents)
    }

    @Test
    fun `back leaves the form, while edit and back on review return to the form`() {
        val intents = mutableListOf<SendIntent>()
        var cancels = 0
        var step by mutableStateOf(SendStep.Edit)
        composeRule.setContent {
            ForgeTheme {
                SendContent(
                    state =
                        SendUiState(
                            wallets = listOf(alice, bob),
                            source = alice,
                            destination = bob,
                            amountText = "12.50",
                            step = step,
                            reviewAmount = Money(1_250, sek),
                        ),
                    onIntent = { intents += it },
                    onCancel = { cancels++ },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, cancels)
        assertEquals(emptyList<SendIntent>(), intents)

        step = SendStep.Review
        composeRule.onNodeWithText("Edit").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(SendIntent.BackToEdit, SendIntent.BackToEdit), intents)
        assertEquals(1, cancels)
    }

    @Test
    fun `the duplicate prompt sends confirm or dismiss`() {
        val intents = mutableListOf<SendIntent>()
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
                            confirmDuplicate = true,
                        ),
                    onIntent = { intents += it },
                    onCancel = {},
                )
            }
        }

        composeRule.onNodeWithText("Send again").performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        assertEquals(listOf(SendIntent.ConfirmDuplicate, SendIntent.DismissDuplicate), intents)
    }
}
