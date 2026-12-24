package dev.ledgerforge.wallet.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull

/**
 * The first info of one run that [isEnd] accepts, or null when there is none to wait for.
 * A null before the run was seen only means it is not stored yet, so the wait goes on.
 * A null after it was seen means the run was pruned or replaced: the result is null, never an end.
 */
internal suspend fun <T : Any> Flow<T?>.awaitEndOfRun(isEnd: (T) -> Boolean): T? {
    var seen = false
    return firstOrNull { info ->
        if (info == null) {
            seen
        } else {
            seen = true
            isEnd(info)
        }
    }
}
