package dev.ledgerforge.wallet.feature.send

/**
 * The prompt callback of the one confirmation that is waiting, and that confirmation's single
 * answer. A recreated activity reads [callback] to reconnect the prompt. Only the first answer
 * of the waiting callback ends the wait; a second answer, an answer from an older callback, or
 * one after the wait was cleared is dropped, so one confirmation can never confirm twice.
 * No Android types, so it is tested without a device.
 */
internal class ActiveConfirmation<C : Any, R : Any> {
    private class Waiting<C, R>(
        val callback: C,
        val end: (R) -> Unit,
    )

    private var waiting: Waiting<C, R>? = null

    /** The callback to reconnect while a confirmation waits, else null. */
    @Synchronized
    fun callback(): C? = waiting?.callback

    /** A new confirmation waits on [callback]; [end] receives its one answer. */
    @Synchronized
    fun start(
        callback: C,
        end: (R) -> Unit,
    ) {
        waiting = Waiting(callback, end)
    }

    /** Ends the wait of [callback] with [result]. True only for the first answer while it waits. */
    fun answer(
        callback: C,
        result: R,
    ): Boolean {
        val ended =
            synchronized(this) {
                val current = waiting?.takeIf { it.callback === callback } ?: return false
                waiting = null
                current
            }
        ended.end(result)
        return true
    }

    /** The wait of [callback] ended without an answer, for example it was cancelled. */
    @Synchronized
    fun clear(callback: C) {
        if (waiting?.callback === callback) waiting = null
    }
}
