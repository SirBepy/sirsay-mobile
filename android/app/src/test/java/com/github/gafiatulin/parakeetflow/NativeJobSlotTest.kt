package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.llm.NativeJobSlot
import com.github.gafiatulin.parakeetflow.llm.StopSwitch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class NativeJobSlotTest {

    /** Stands in for sendMessage: blocks its thread until stopped or released. */
    private class FakeCall {
        val started = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val release = CountDownLatch(1)
        @Volatile var ended = false

        fun run(switch: StopSwitch): String {
            if (!switch.arm { stopped.countDown(); release.countDown() }) return "skipped"
            started.countDown()
            release.await(5, TimeUnit.SECONDS)
            ended = true
            switch.disarm()
            return "rewritten"
        }
    }

    @Test
    fun `returns the result of a job that finishes in time`() = runBlocking {
        assertEquals("rewritten", NativeJobSlot().run(5_000) { "rewritten" })
    }

    @Test
    fun `a timeout stops the native call so the next job is not queued behind it`() = runBlocking {
        val slot = NativeJobSlot()
        val slow = FakeCall()

        assertNull(slot.run(200) { slow.run(it) })

        assertTrue(slow.stopped.await(1, TimeUnit.SECONDS))
        assertEquals("next", slot.run(1_000) { "next" })
    }

    @Test
    fun `a stop the native call missed is sent again`() = runBlocking {
        val stops = CountDownLatch(2)

        NativeJobSlot().run(100) { switch ->
            switch.arm { stops.countDown() }
            stops.await(5, TimeUnit.SECONDS)
            switch.disarm()
        }

        assertTrue(stops.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun `cancelling the caller stops the native call`() = runBlocking {
        val slot = NativeJobSlot()
        val slow = FakeCall()
        val caller = launch(Dispatchers.IO) { slot.run(30_000) { slow.run(it) } }
        assertTrue(slow.started.await(1, TimeUnit.SECONDS))

        caller.cancelAndJoin()

        assertTrue(slow.stopped.await(1, TimeUnit.SECONDS))
    }

    @Test
    fun `giving up on a queued job leaves the running one alone`() = runBlocking {
        val slot = NativeJobSlot()
        val running = FakeCall()
        val first = launch(Dispatchers.IO) { slot.run(30_000) { running.run(it) } }
        assertTrue(running.started.await(1, TimeUnit.SECONDS))
        var queuedRan = false

        assertNull(slot.run(100) { queuedRan = true })

        assertEquals(1, running.stopped.count)
        running.release.countDown()
        first.join()
        slot.exclusive {}
        assertFalse(queuedRan)
    }

    @Test
    fun `the engine is not closed under a running job, and a reload waits for the close`() = runBlocking {
        val slot = NativeJobSlot()
        val running = FakeCall()
        val events = mutableListOf<String>()
        val job = launch(Dispatchers.IO) { slot.run(30_000) { running.run(it) } }
        assertTrue(running.started.await(1, TimeUnit.SECONDS))

        slot.closeWhenIdle { events += "closed after job=${running.ended}" }
        val reload = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            slot.exclusive { events += "reloaded" }
        }
        assertEquals(emptyList<String>(), events)
        running.release.countDown()
        job.join()
        reload.join()

        assertEquals(listOf("closed after job=true", "reloaded"), events)
    }

    @Test
    fun `an idle slot closes at once`() {
        var closed = false
        NativeJobSlot().closeWhenIdle { closed = true }
        assertTrue(closed)
    }

    @Test
    fun `a switch stopped before the call starts refuses it`() {
        val switch = StopSwitch()
        switch.stop()
        assertFalse(switch.arm {})
    }
}
