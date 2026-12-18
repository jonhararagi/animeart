package com.jonhararagi.animeart

import com.jonhararagi.animeart.touch.TouchProfileAdvisor
import com.jonhararagi.animeart.touch.TouchProfileMode
import com.jonhararagi.animeart.touch.TouchTraceAnalyzer
import com.jonhararagi.animeart.touch.TouchTraceSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchTraceAnalyzerTest {
    @Test
    fun straightTraceHasNearZeroDeviationAndReportsInputTiming() {
        val samples = listOf(
            TouchTraceSample(0f, 20f, 100L, 0.8f, "Stylus"),
            TouchTraceSample(10f, 20f, 116L, 0.9f, "Stylus"),
            TouchTraceSample(20f, 20f, 132L, 1f, "Stylus")
        )

        val metrics = TouchTraceAnalyzer.analyze(samples, density = 2f)

        assertTrue(metrics != null)
        assertEquals(0f, metrics!!.meanDeviationDp, 0.001f)
        assertEquals(16f, metrics.averageEventIntervalMillis, 0.001f)
        assertEquals(32L, metrics.elapsedMillis)
        assertEquals(0.9f, metrics.averagePressure, 0.001f)
        assertEquals(setOf("Stylus"), metrics.pointerTypes)
    }

    @Test
    fun curvedTraceReportsDeviationFromItsStartToEndAxis() {
        val samples = listOf(
            TouchTraceSample(0f, 0f, 0L, 1f, "Touch"),
            TouchTraceSample(5f, 6f, 20L, 1f, "Touch"),
            TouchTraceSample(10f, 0f, 40L, 1f, "Touch")
        )

        val metrics = TouchTraceAnalyzer.analyze(samples, density = 1f)

        assertTrue(metrics != null)
        assertTrue(metrics!!.meanDeviationDp > 1f)
        assertEquals(20f, metrics.averageEventIntervalMillis, 0.001f)
    }

    @Test
    fun analyzerRequiresAtLeastTwoSamplesAndPositiveDensity() {
        val sample = TouchTraceSample(1f, 1f, 0L, 1f, "Touch")
        assertNull(TouchTraceAnalyzer.analyze(listOf(sample), density = 1f))
        assertNull(TouchTraceAnalyzer.analyze(listOf(sample, sample), density = 0f))
    }

    @Test
    fun traceAdvisorSelectsSmoothingProfileFromObservedPath() {
        // Use both endpoints on the guide so the alternating path has an unambiguous
        // horizontal reference axis and a deviation above the Precision threshold.
        val precisionSamples = (0..10).map { index ->
            TouchTraceSample(index.toFloat(), if (index % 2 == 0) 30f else -30f, index * 20L, 1f, "Touch")
        }
        val fastSamples = (0 until 10).map { index ->
            TouchTraceSample(index.toFloat() * 8f, 0f, index * 16L, 1f, "Stylus")
        }

        val precision = TouchTraceAnalyzer.analyze(precisionSamples, density = 1f)
        val fast = TouchTraceAnalyzer.analyze(fastSamples, density = 1f)

        assertEquals(TouchProfileMode.PRECISION, TouchProfileAdvisor.recommendFromTrace(precision))
        assertEquals(TouchProfileMode.FAST, TouchProfileAdvisor.recommendFromTrace(fast))
        assertNull(TouchProfileAdvisor.recommendFromTrace(null))
    }
}
