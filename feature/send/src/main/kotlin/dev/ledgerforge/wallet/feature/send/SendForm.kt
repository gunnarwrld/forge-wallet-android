package dev.ledgerforge.wallet.feature.send

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
internal fun EditForm(
    model: SendModel,
    form: SendStep.Editing,
    onEvent: (SendEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = ForgeTheme.spacing
    val source = model.source
    val destination = model.destination
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        WalletPicker(stringResource(R.string.send_from), model.wallets, source) { onEvent(SendEvent.SelectSource(it)) }
        if (source != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(stringResource(R.string.send_available), style = MaterialTheme.typography.bodyMedium)
                AmountText(source.availableBalance, style = MaterialTheme.typography.bodyMedium)
            }
        }
        WalletPicker(stringResource(R.string.send_to), model.wallets, destination) { onEvent(SendEvent.SelectDestination(it)) }
        OutlinedTextField(
            value = form.amountText,
            onValueChange = { onEvent(SendEvent.EditAmount(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.send_amount)) },
            suffix = { if (source != null) Text(source.availableBalance.currency.code) },
            isError = form.error != null,
            supportingText = { form.error?.let { Text(stringResource(it.message())) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onEvent(SendEvent.Continue) }),
        )
        PrimaryButton(
            text = stringResource(R.string.send_continue),
            onClick = { onEvent(SendEvent.Continue) },
            enabled = source != null && destination != null,
        )
        Text(
            text = stringResource(R.string.send_works_offline),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                    selected = wallet.id == selected?.id,
                    onClick = { onSelect(wallet.id) },
                    label = { Text(wallet.name) },
                )
            }
        }
    }
}

private fun SendError.message(): Int =
    when (this) {
        SendError.AmountEmpty -> R.string.send_error_empty
        SendError.AmountInvalid -> R.string.send_error_invalid
        SendError.TooManyDecimals -> R.string.send_error_decimals
        SendError.AmountTooLarge -> R.string.send_error_too_large
        SendError.AmountNotPositive -> R.string.send_error_not_positive
        SendError.InsufficientFunds -> R.string.send_error_funds
        SendError.SameWallet -> R.string.send_error_same_wallet
        SendError.CurrencyMismatch -> R.string.send_error_currency
    }
