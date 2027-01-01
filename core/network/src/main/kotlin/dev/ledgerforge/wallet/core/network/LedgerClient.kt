package dev.ledgerforge.wallet.core.network

import kotlinx.serialization.SerializationException
import retrofit2.Response
import java.io.IOException
import java.net.HttpURLConnection.HTTP_BAD_REQUEST
import java.net.HttpURLConnection.HTTP_CONFLICT
import java.net.HttpURLConnection.HTTP_CREATED
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import javax.inject.Inject

/** What a transfer attempt told us. Anything but these two answers means "ask again". */
sealed interface TransferOutcome {
    /** Ledger Forge applied the transfer, now or on an earlier attempt with this key. */
    data class Settled(
        val transferId: String,
    ) : TransferOutcome

    /** Ledger Forge refused the transfer and no money moved. Retrying with this key can't help. */
    data class Rejected(
        val httpStatus: Int,
        val detail: String?,
    ) : TransferOutcome

    /** The money may or may not have moved. The same key will find out safely. */
    data class RetryLater(
        val reason: String,
        val retryAfterSeconds: Long? = null,
    ) : TransferOutcome
}

/** What an account-creation attempt told us. Anything but these two answers means "ask again". */
sealed interface CreateAccountOutcome {
    /** Ledger Forge created the account, now or on an earlier attempt with this key. */
    data class Created(
        val account: AccountDto,
    ) : CreateAccountOutcome

    /** Ledger Forge refused the request. Retrying with this key can't help. */
    data class Rejected(
        val httpStatus: Int,
        val detail: String?,
    ) : CreateAccountOutcome

    /** The account may or may not exist. The same key will find out safely. */
    data object RetryLater : CreateAccountOutcome
}

sealed interface SnapshotOutcome {
    data class Fetched(
        val account: AccountDto,
        val statement: List<StatementLineDto>,
    ) : SnapshotOutcome

    /** Ledger Forge says this account doesn't exist. Retrying won't change that. */
    data object AccountGone : SnapshotOutcome

    data object RetryLater : SnapshotOutcome
}

/**
 * Turns Ledger Forge's HTTP responses into the answers the outbox can act on.
 * The rules, and why they're this strict, are in ADR 0001.
 */
class LedgerClient
    @Inject
    constructor(
        private val api: LedgerApi,
    ) {
        suspend fun submitTransfer(
            idempotencyKey: String,
            request: TransferRequestDto,
        ): TransferOutcome =
            try {
                val response = api.postTransfer(idempotencyKey, request)
                val receipt = response.body()
                when {
                    response.code() == HTTP_CREATED && receipt != null && receipt.transferId.isNotBlank() -> {
                        TransferOutcome.Settled(receipt.transferId)
                    }

                    response.code() in REFUSALS && response.isLedgerProblem() -> {
                        TransferOutcome.Rejected(
                            response.code(),
                            response.problemDetail(),
                        )
                    }

                    else -> {
                        response.toRetryLater()
                    }
                }
            } catch (_: IOException) {
                TransferOutcome.RetryLater(REASON_NETWORK)
            } catch (_: SerializationException) {
                TransferOutcome.RetryLater(REASON_BAD_RESPONSE)
            }

        /**
         * Fetches the statement first and the balance second. A transfer landing between the two
         * ends up in the balance but not in the lines, and the next pull adds the line. The other
         * order could store a line whose debit isn't in the balance yet.
         */
        suspend fun fetchSnapshot(accountId: String): SnapshotOutcome =
            try {
                val statement = api.getStatement(accountId)
                val lines = statement.body()
                if (lines == null) {
                    statement.toFailedSnapshot()
                } else if (!statement.belongsTo(accountId, "statement")) {
                    SnapshotOutcome.RetryLater
                } else {
                    val account = api.getAccount(accountId)
                    val balance = account.body()
                    when {
                        balance == null -> account.toFailedSnapshot()
                        !account.belongsTo(accountId) -> SnapshotOutcome.RetryLater
                        balance.id != accountId -> SnapshotOutcome.RetryLater
                        else -> SnapshotOutcome.Fetched(balance, lines)
                    }
                }
            } catch (_: IOException) {
                SnapshotOutcome.RetryLater
            } catch (_: SerializationException) {
                SnapshotOutcome.RetryLater
            }

        suspend fun createAccount(
            name: String,
            currencyCode: String,
            openingBalanceMinor: Long,
            idempotencyKey: String,
        ): CreateAccountOutcome =
            try {
                val response =
                    api.createAccount(
                        idempotencyKey,
                        CreateAccountRequestDto(name, currencyCode, openingBalanceMinor),
                    )
                val account = response.body()
                when {
                    response.code() == HTTP_CREATED && account != null && account.id.isNotBlank() -> {
                        CreateAccountOutcome.Created(account)
                    }

                    response.code() in REFUSALS && response.isLedgerProblem() -> {
                        CreateAccountOutcome.Rejected(
                            response.code(),
                            response.problemDetail(),
                        )
                    }

                    else -> {
                        CreateAccountOutcome.RetryLater
                    }
                }
            } catch (_: IOException) {
                CreateAccountOutcome.RetryLater
            } catch (_: SerializationException) {
                CreateAccountOutcome.RetryLater
            }

        private fun Response<*>.toRetryLater(): TransferOutcome.RetryLater {
            val retryAfter =
                if (code() == HTTP_TOO_MANY_REQUESTS || code() == HTTP_UNAVAILABLE) {
                    headers()["Retry-After"]?.toLongOrNull()?.takeIf { it >= 0 }
                } else {
                    null
                }
            val reason =
                when {
                    code() in 400..599 -> "HTTP_${code()}"
                    else -> REASON_BAD_RESPONSE
                }
            return TransferOutcome.RetryLater(reason, retryAfter)
        }

        private fun Response<*>.toFailedSnapshot(): SnapshotOutcome =
            if (code() == HTTP_NOT_FOUND && isLedgerProblem()) SnapshotOutcome.AccountGone else SnapshotOutcome.RetryLater

        /** A redirect can land on another wallet. The body alone cannot prove whose statement this is. */
        private fun Response<*>.belongsTo(
            accountId: String,
            suffix: String? = null,
        ): Boolean {
            val segments =
                raw()
                    .request.url.pathSegments
                    .filter { it.isNotEmpty() }
            val idIndex = segments.indexOfLast { it == "accounts" } + 1
            if (idIndex <= 0 || idIndex >= segments.size || segments[idIndex] != accountId) return false
            return if (suffix == null) {
                idIndex == segments.lastIndex
            } else {
                idIndex + 1 == segments.lastIndex && segments[idIndex + 1] == suffix
            }
        }

        /** A proxy or captive portal can send any status, but it won't speak Ledger Forge's format. */
        private fun Response<*>.isLedgerProblem(): Boolean {
            val contentType = errorBody()?.contentType() ?: return false
            return contentType.type == "application" && contentType.subtype == "problem+json"
        }

        private fun Response<*>.problemDetail(): String? =
            try {
                errorBody()?.string()?.let { ledgerJson.decodeFromString<ProblemDto>(it).detail }
            } catch (_: SerializationException) {
                null
            }

        private companion object {
            const val REASON_NETWORK = "NETWORK"
            const val REASON_BAD_RESPONSE = "BAD_RESPONSE"
            const val HTTP_TOO_MANY_REQUESTS = 429
            const val HTTP_UNAVAILABLE = 503

            /** The statuses Ledger Forge uses when it refuses a transfer and rolls everything back. */
            val REFUSALS = setOf(HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_CONFLICT, HTTP_UNPROCESSABLE_ENTITY)
            const val HTTP_UNPROCESSABLE_ENTITY = 422
        }
    }
