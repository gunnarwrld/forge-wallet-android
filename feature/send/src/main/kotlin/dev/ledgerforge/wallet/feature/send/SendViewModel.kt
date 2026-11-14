package dev.ledgerforge.wallet.feature.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.ledgerforge.wallet.core.domain.model.SyncRequester
import dev.ledgerforge.wallet.core.domain.model.WalletRepository
import dev.ledgerforge.wallet.core.domain.usecase.SendMoney
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Feeds events to [SendReducer] and runs the effects it asks for. It holds no rules of its own. */
@HiltViewModel
class SendViewModel
    @Inject
    constructor(
        private val repository: WalletRepository,
        private val sendMoney: SendMoney,
        private val sync: SyncRequester,
    ) : ViewModel() {
        private val model = MutableStateFlow(SendModel())
        private val authentication = Channel<TransferDraft>(Channel.BUFFERED)
        private var following: Job? = null

        val state: StateFlow<SendModel> = model.asStateFlow()

        /** Transfers the screen must confirm with a fingerprint before they can be queued. */
        val authenticationRequests: Flow<TransferDraft> = authentication.receiveAsFlow()

        init {
            viewModelScope.launch {
                repository.observeWallets().collect { onEvent(SendEvent.WalletsChanged(it)) }
            }
        }

        fun onEvent(event: SendEvent) {
            val next = SendReducer.reduce(model.value, event)
            model.value = next.model
            next.effect?.let(::run)
        }

        private fun run(effect: SendEffect) {
            when (effect) {
                is SendEffect.Authenticate -> {
                    authentication.trySend(effect.draft)
                }

                is SendEffect.Queue -> {
                    viewModelScope.launch {
                        val draft = effect.draft
                        onEvent(SendEvent.QueueFinished(sendMoney(draft.source, draft.destination, draft.amount)))
                    }
                }

                SendEffect.RefreshBalances -> {
                    viewModelScope.launch { sync.syncNow() }
                }

                is SendEffect.Observe -> {
                    following?.cancel()
                    following =
                        viewModelScope.launch {
                            repository.observeTransfer(effect.id).collect { onEvent(SendEvent.StatusChanged(it)) }
                        }
                }
            }
        }
    }
