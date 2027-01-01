package dev.ledgerforge.wallet.core.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import dev.ledgerforge.wallet.core.designsystem.component.TransactionRow
import dev.ledgerforge.wallet.core.domain.model.ActivityItem
import dev.ledgerforge.wallet.core.domain.model.ActivityStatus
import dev.ledgerforge.wallet.core.domain.model.TransferFailure
import kotlinx.coroutines.delay
import java.time.Instant

/** An [ActivityItem] as a row, with its status in words. Posted lines need no status. */
@Composable
fun ActivityItemRow(
    item: ActivityItem,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(item.id, item.status, item.attemptCount, item.at) {
        while (true) {
            delay(AGE_REFRESH_MS)
            now = Instant.now()
        }
    }
    val stuck = item.isStuck(now) || item.status is ActivityStatus.PendingStuck
    val status = if (stuck) ActivityStatus.PendingStuck else item.status
    val label =
        when (status) {
            ActivityStatus.Pending -> R.string.activity_pending
            ActivityStatus.PendingStuck -> R.string.activity_pending_stuck
            ActivityStatus.Settled -> R.string.activity_settled
            ActivityStatus.Posted -> null
            is ActivityStatus.Failed -> status.reason.label()
        }
    TransactionRow(
        title = item.accountName,
        amount = item.amount,
        modifier = modifier,
        supportingText = label?.let { stringResource(it) },
        supportingColor = if (status is ActivityStatus.Failed) MaterialTheme.colorScheme.error else Color.Unspecified,
        actions = if (status is ActivityStatus.PendingStuck) null else actions,
    )
}

private fun TransferFailure.label(): Int =
    when (this) {
        TransferFailure.InsufficientFunds -> R.string.activity_failed_funds
        TransferFailure.AccountNotFound -> R.string.activity_failed_account
        TransferFailure.Rejected -> R.string.activity_failed_rejected
        TransferFailure.Conflict -> R.string.activity_failed_conflict
    }

/** How often a visible pending row rechecks its age, without writing to the database. */
private const val AGE_REFRESH_MS = 60_000L
