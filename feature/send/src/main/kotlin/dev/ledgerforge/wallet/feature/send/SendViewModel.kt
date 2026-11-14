package dev.ledgerforge.wallet.feature.send

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Feeds events to [SendReducer] and runs the effects it asks for. */
@HiltViewModel
class SendViewModel
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sendMoney: SendMoney,
    ) : ViewModel() {
        val state: StateFlow<SendModel> get() = TODO()

        /** Transfers the screen must confirm with a fingerprint before they can be queued. */
        val authenticationRequests: Flow<TransferDraft> get() = TODO()

        fun onEvent(event: SendEvent): Unit = TODO()
    }
