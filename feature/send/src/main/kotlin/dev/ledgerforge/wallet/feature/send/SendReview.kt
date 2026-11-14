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
internal fun Review(
    draft: TransferDraft,
    authProblem: AuthProblem?,
    busy: Boolean,
    onEvent: (SendEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(ForgeTheme.spacing.md)) {
        TransferSummary(draft, showAvailableAfter = true)
        val notice =
            when {
                authProblem == AuthProblem.Failed -> R.string.send_auth_failed
                authProblem == AuthProblem.Unavailable -> R.string.send_auth_unavailable
                draft.needsAuthentication -> R.string.send_needs_fingerprint
                else -> null
            }
        if (notice != null) {
            Text(
                text = stringResource(notice),
                style = MaterialTheme.typography.bodyMedium,
                color = if (authProblem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PrimaryButton(text = stringResource(R.string.send_submit), onClick = { onEvent(SendEvent.Confirm) }, loading = busy)
        TextButton(onClick = { onEvent(SendEvent.Edit) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.send_edit))
        }
    }
}

@Composable
internal fun Outcome(
    draft: TransferDraft,
    @StringRes title: Int,
    body: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(ForgeTheme.spacing.md)) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.headlineMedium,
            // Announced when it changes from Queued to Sent, without the user looking for it.
            modifier =
                Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
        )
        Text(body, style = MaterialTheme.typography.bodyLarge)
        TransferSummary(draft, showAvailableAfter = false)
        PrimaryButton(text = stringResource(R.string.send_done), onClick = onDone)
    }
}

@Composable
private fun TransferSummary(
    draft: TransferDraft,
    showAvailableAfter: Boolean,
) {
    val spacing = ForgeTheme.spacing
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text(
                stringResource(R.string.send_sending),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AmountText(draft.amount, style = ForgeTheme.amounts.balance)
            SummaryRow(stringResource(R.string.send_from)) { Text(draft.source.name, style = MaterialTheme.typography.bodyLarge) }
            SummaryRow(stringResource(R.string.send_to)) { Text(draft.destination.name, style = MaterialTheme.typography.bodyLarge) }
            if (showAvailableAfter) {
                SummaryRow(stringResource(R.string.send_available_after)) {
                    AmountText(draft.availableAfter, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: @Composable () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        value()
    }
}
