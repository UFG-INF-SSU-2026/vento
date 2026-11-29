package com.vento.despensa.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendThrottleTest {

    @Test
    fun firstSampleGoesOutAndTheNextOnesWaitForTheInterval() {
        val throttle = SendThrottle(20_000)
        assertTrue(throttle.tryAcquire(1_000))
        assertFalse(throttle.tryAcquire(10_000))
        assertFalse(throttle.tryAcquire(20_999))
        assertTrue(throttle.tryAcquire(21_000))
    }

    @Test
    fun resetAfterAFailedSendLetsTheNextSampleThrough() {
        val throttle = SendThrottle(20_000)
        throttle.tryAcquire(1_000)
        throttle.reset()
        assertTrue(throttle.tryAcquire(2_000))
    }
}
