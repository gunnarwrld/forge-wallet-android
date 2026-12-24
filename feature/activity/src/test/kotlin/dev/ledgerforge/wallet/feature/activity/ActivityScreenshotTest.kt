package dev.ledgerforge.wallet.feature.activity

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** Activity with a failed row and a pending row. Record with recordRoborazziDebug; CI runs verifyRoborazziDebug. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h914dp-420dpi")
class ActivityScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun activityWithPendingAndFailed() {
        val sek = CurrencyCode.of("SEK")
        composeRule.setContent {
            ForgeTheme(darkTheme = false) {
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
                                    ActivityItem("3", "Bob", Money(700, sek), Instant.EPOCH, ActivityStatus.Posted),
                                ),
                        ),
                    onIntent = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage()
    }
}
