package dev.ledgerforge.wallet.feature.send

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.fragment.app.FragmentActivity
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

@Composable
fun SendScreen(
    onQueued: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SendViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnQueued by rememberUpdatedState(onQueued)
    val activity = LocalContext.current.findFragmentActivity()
    DisposableEffect(activity) {
        if (activity != null) viewModel.attachPrompt(activity)
        onDispose {
            if (activity != null) viewModel.detachPrompt(activity)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { currentOnQueued() }
    }
    SendContent(state = state, onIntent = viewModel::onIntent, onCancel = onCancel, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SendContent(
    state: SendUiState,
    onIntent: (SendIntent) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = ForgeTheme.spacing
    val busy = state.isSubmitting || state.isConfirming
    if (LocalOnBackPressedDispatcherOwner.current != null) {
        BackHandler(enabled = state.step == SendStep.Review && !busy) {
            onIntent(SendIntent.BackToEdit)
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    val title = if (state.step == SendStep.Review) R.string.send_review_title else R.string.send_title
                    Text(stringResource(title))
                },
                navigationIcon = {
                    val onBack = if (state.step == SendStep.Review) ({ onIntent(SendIntent.BackToEdit) }) else onCancel
                    IconButton(onClick = onBack, enabled = !busy) {
                        Icon(ForgeIcons.Back, contentDescription = stringResource(R.string.send_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        val contentModifier = Modifier.fillMaxSize().padding(innerPadding).padding(spacing.md)
        when (state.step) {
            SendStep.Edit -> EditContent(state, onIntent, contentModifier)
            SendStep.Review -> ReviewContent(state, onIntent, busy, contentModifier)
        }
    }
    if (state.confirmDuplicate) {
        AlertDialog(
            onDismissRequest = { onIntent(SendIntent.DismissDuplicate) },
            title = { Text(stringResource(R.string.send_duplicate_title)) },
            text = { Text(stringResource(R.string.send_duplicate_message)) },
            confirmButton = {
                TextButton(onClick = { onIntent(SendIntent.ConfirmDuplicate) }) {
                    Text(stringResource(R.string.send_duplicate_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(SendIntent.DismissDuplicate) }) {
                    Text(stringResource(R.string.send_duplicate_cancel))
                }
            },
        )
    }
}

@Composable
private fun EditContent(
    state: SendUiState,
    onIntent: (SendIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = ForgeTheme.spacing
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        WalletPicker(
            label = stringResource(R.string.send_from),
            wallets = state.wallets,
            selected = state.source,
            onSelect = { onIntent(SendIntent.SelectSource(it)) },
        )
        state.source?.let { source ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(stringResource(R.string.send_available), style = MaterialTheme.typography.bodyMedium)
                AmountText(source.availableBalance, style = MaterialTheme.typography.bodyMedium)
            }
        }
        WalletPicker(
            label = stringResource(R.string.send_to),
            wallets = state.wallets,
            selected = state.destination,
            onSelect = { onIntent(SendIntent.SelectDestination(it)) },
        )
        OutlinedTextField(
            value = state.amountText,
            onValueChange = { onIntent(SendIntent.EditAmount(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.send_amount)) },
            suffix = { state.source?.let { Text(it.availableBalance.currency.code) } },
            isError = state.error != null,
            supportingText = { state.error?.let { Text(stringResource(it.message())) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        PrimaryButton(
            text = stringResource(R.string.send_review),
            onClick = { onIntent(SendIntent.Review) },
            enabled = state.source != null && state.destination != null,
        )
        Text(
            text = stringResource(R.string.send_works_offline),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReviewContent(
    state: SendUiState,
    onIntent: (SendIntent) -> Unit,
    busy: Boolean,
    modifier: Modifier = Modifier,
) {
    val spacing = ForgeTheme.spacing
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        ReviewRow(stringResource(R.string.send_from)) { Text(state.source?.name.orEmpty()) }
        ReviewRow(stringResource(R.string.send_to)) { Text(state.destination?.name.orEmpty()) }
        state.reviewAmount?.let { amount ->
            ReviewRow(stringResource(R.string.send_amount)) {
                AmountText(amount, style = MaterialTheme.typography.titleLarge)
            }
        }
        state.error?.let { error ->
            Text(
                text = stringResource(error.message()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        PrimaryButton(
            text = stringResource(R.string.send_confirm),
            onClick = { onIntent(SendIntent.Confirm) },
            loading = busy,
        )
        TextButton(
            onClick = { onIntent(SendIntent.BackToEdit) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.send_edit))
        }
    }
}

@Composable
private fun ReviewRow(
    label: String,
    value: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        value()
    }
}

@Composable
private fun WalletPicker(
    label: String,
    wallets: List<Wallet>,
    selected: Wallet?,
    onSelect: (AccountId) -> Unit,
) {
    val spacing = ForgeTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            wallets.forEach { wallet ->
                FilterChip(
                    selected = wallet == selected,
                    onClick = { onSelect(wallet.id) },
                    label = { Text(wallet.name) },
                )
            }
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? =
    when (this) {
        is FragmentActivity -> this
        is ContextWrapper -> baseContext.findFragmentActivity()
        else -> null
    }

private fun SendError.message(): Int =
    when (this) {
        SendError.AmountEmpty -> R.string.send_error_empty
        SendError.AmountInvalid -> R.string.send_error_invalid
        SendError.TooManyDecimals -> R.string.send_error_decimals
        SendError.AmountTooLarge -> R.string.send_error_too_large
        SendError.AmountNotPositive -> R.string.send_error_not_positive
        SendError.InsufficientFunds -> R.string.send_error_funds
        SendError.InsufficientFundsUnrefreshed -> R.string.send_error_funds_unrefreshed
        SendError.UnknownAccount -> R.string.send_error_unknown_account
        SendError.ExceedsTransferLimit -> R.string.send_error_transfer_limit
        SendError.ExceedsDailyLimit -> R.string.send_error_daily_limit
        SendError.SameWallet -> R.string.send_error_same_wallet
        SendError.CurrencyMismatch -> R.string.send_error_currency
        SendError.ScreenLockRequired -> R.string.send_error_screen_lock
        SendError.ConfirmationFailed -> R.string.send_error_confirmation
    }

@Preview
@Composable
private fun SendContentPreview() {
    val sek = CurrencyCode.of("SEK")
    val alice = Wallet(AccountId("alice"), "Alice", Money(100_000, sek), Money(98_750, sek))
    val bob = Wallet(AccountId("bob"), "Bob", Money(25_000, sek), Money(25_000, sek))
    ForgeTheme {
        SendContent(
            state = SendUiState(listOf(alice, bob), alice, bob, amountText = "12.50"),
            onIntent = {},
            onCancel = {},
        )
    }
}

@Preview
@Composable
private fun SendReviewPreview() {
    val sek = CurrencyCode.of("SEK")
    val alice = Wallet(AccountId("alice"), "Alice", Money(100_000, sek), Money(98_750, sek))
    val bob = Wallet(AccountId("bob"), "Bob", Money(25_000, sek), Money(25_000, sek))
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
