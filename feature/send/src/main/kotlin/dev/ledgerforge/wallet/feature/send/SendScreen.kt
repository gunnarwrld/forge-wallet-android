package dev.ledgerforge.wallet.feature.send

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ledgerforge.wallet.core.designsystem.component.AmountText
import dev.ledgerforge.wallet.core.designsystem.component.PrimaryButton
import dev.ledgerforge.wallet.core.designsystem.icon.ForgeIcons
import dev.ledgerforge.wallet.core.designsystem.theme.ForgeTheme
import dev.ledgerforge.wallet.core.domain.model.AccountId
import dev.ledgerforge.wallet.core.domain.model.Wallet
import dev.ledgerforge.wallet.core.money.CurrencyCode
import dev.ledgerforge.wallet.core.money.Money
import dev.ledgerforge.wallet.core.money.MoneyFormatter
import dev.ledgerforge.wallet.core.ui.failureLabel

@Composable
fun SendScreen(
    onDone: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SendViewModel = hiltViewModel(),
) {
    val model by viewModel.state.collectAsStateWithLifecycle()
    val authenticator = rememberBiometricAuthenticator()
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(viewModel, authenticator) {
        viewModel.authenticationRequests.collect { draft ->
            val result =
                authenticator.authenticate(
                    title = resources.getString(R.string.send_auth_title),
                    // What you see is what you confirm: the amount and the recipient, not just "confirm".
                    subtitle =
                        resources.getString(
                            R.string.send_auth_subtitle,
                            MoneyFormatter.format(draft.amount, locale),
                            draft.destination.name,
                        ),
                    cancel = resources.getString(R.string.send_auth_cancel),
                )
            viewModel.onEvent(SendEvent.AuthFinished(result))
        }
    }
    SendContent(model = model, onEvent = viewModel::onEvent, onDone = onDone, onBack = onBack, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SendContent(
    model: SendModel,
    onEvent: (SendEvent) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val step = model.step
    val goBack: () -> Unit =
        when (step) {
            is SendStep.Editing -> onBack

            is SendStep.Reviewing -> ({ onEvent(SendEvent.Edit) })

            // The outbox write is a moment away: stay until it's done.
            is SendStep.AwaitingAuth, is SendStep.Queuing -> ({})

            is SendStep.Queued, is SendStep.Settled, is SendStep.Failed -> onDone
        }
    BackHandler(enabled = step !is SendStep.Editing, onBack = goBack)
    val reviewing = step is SendStep.Reviewing || step is SendStep.AwaitingAuth || step is SendStep.Queuing
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (reviewing) R.string.send_review_title else R.string.send_title)) },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(ForgeIcons.Back, contentDescription = stringResource(R.string.send_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        val content =
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                // Scaffold leaves the keyboard out of its insets, so keep Continue above it ourselves.
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(ForgeTheme.spacing.md)
        when (step) {
            is SendStep.Editing -> {
                EditForm(model, step, onEvent, content)
            }

            is SendStep.Reviewing -> {
                Review(step.draft, step.authProblem, busy = false, onEvent = onEvent, modifier = content)
            }

            is SendStep.AwaitingAuth -> {
                Review(step.draft, authProblem = null, busy = true, onEvent = onEvent, modifier = content)
            }

            is SendStep.Queuing -> {
                Review(step.draft, authProblem = null, busy = true, onEvent = onEvent, modifier = content)
            }

            is SendStep.Queued -> {
                Outcome(step.draft, R.string.send_queued_title, stringResource(R.string.send_queued_body), onDone, content)
            }

            is SendStep.Settled -> {
                Outcome(step.draft, R.string.send_settled_title, stringResource(R.string.send_settled_body), onDone, content)
            }

            is SendStep.Failed -> {
                val body = stringResource(R.string.send_failed_body, failureLabel(step.reason))
                Outcome(step.draft, R.string.send_failed_title, body, onDone, content)
            }
        }
    }
}

private val previewWallets =
    CurrencyCode.of("SEK").let { sek ->
        listOf(
            Wallet(AccountId("alice"), "Alice", Money(100_000, sek), Money(98_750, sek)),
            Wallet(AccountId("bob"), "Bob", Money(25_000, sek), Money(25_000, sek)),
        )
    }

@Preview
@Composable
private fun EditFormPreview() {
    ForgeTheme {
        SendContent(SendModel(previewWallets, SendStep.Editing(amountText = "12.50")), onEvent = {}, onDone = {}, onBack = {})
    }
}

@Preview
@Composable
private fun ReviewPreview() {
    val draft = TransferDraft(previewWallets[0], previewWallets[1], Money(15_000, CurrencyCode.of("SEK")))
    ForgeTheme {
        SendContent(SendModel(previewWallets, SendStep.Reviewing(draft)), onEvent = {}, onDone = {}, onBack = {})
    }
}

@Preview
@Composable
private fun QueuedPreview() {
    val draft = TransferDraft(previewWallets[0], previewWallets[1], Money(1_250, CurrencyCode.of("SEK")))
    ForgeTheme {
        SendContent(SendModel(previewWallets, SendStep.Queued(draft, "t1")), onEvent = {}, onDone = {}, onBack = {})
    }
}
