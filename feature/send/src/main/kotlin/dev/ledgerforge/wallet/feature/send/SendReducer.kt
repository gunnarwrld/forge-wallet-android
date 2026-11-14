package dev.ledgerforge.wallet.feature.send

/** The send flow as a pure function: same model and event in, same model and effect out. See ADR 0002. */
object SendReducer {
    fun reduce(
        model: SendModel,
        event: SendEvent,
    ): Next = TODO()
}
