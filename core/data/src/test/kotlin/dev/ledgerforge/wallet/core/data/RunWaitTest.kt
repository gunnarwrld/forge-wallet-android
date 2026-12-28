package dev.ledgerforge.wallet.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class RunWaitTest {
    private enum class State { Enqueued, Running, Succeeded, Failed }

    private fun infosOf(vararg infos: State?) = flowOf(*infos)

    private val isEnd: (State) -> Boolean = { it == State.Succeeded || it == State.Failed }

    @Test
    fun `a null before the run is stored does not end the wait, and the run's success is returned`() =
        runTest {
            val infos = Channel<State?>(Channel.UNLIMITED)
            val end = async { infos.receiveAsFlow().awaitEndOfRun(isEnd) }

            infos.send(null)
            runCurrent()
            assertFalse(end.isCompleted, "not stored yet is not finished")

            infos.send(State.Enqueued)
            infos.send(State.Running)
            runCurrent()
            assertFalse(end.isCompleted, "the run has not ended")

            infos.send(State.Succeeded)
            assertEquals(State.Succeeded, end.await())
        }

    @Test
    fun `a failed run is returned as it is`() =
        runTest {
            assertEquals(State.Failed, infosOf(null, State.Running, State.Failed).awaitEndOfRun(isEnd))
        }

    @Test
    fun `a run that disappears after it was seen gives null, not an end`() =
        runTest {
            assertNull(infosOf(State.Enqueued, State.Running, null, State.Succeeded).awaitEndOfRun(isEnd))
        }

    @Test
    fun `only nulls give nothing`() =
        runTest {
            assertNull(infosOf(null, null).awaitEndOfRun(isEnd))
        }
}
