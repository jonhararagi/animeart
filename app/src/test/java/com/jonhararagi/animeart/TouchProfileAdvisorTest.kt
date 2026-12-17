package com.jonhararagi.animeart

import com.jonhararagi.animeart.touch.TouchProfileAdvisor
import com.jonhararagi.animeart.touch.TouchProfileMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TouchProfileAdvisorTest {
    @Test
    fun recommendationWaitsForNineMeasuredTargets() {
        assertNull(TouchProfileAdvisor.recommend(18f, 8))
    }

    @Test
    fun highObservedOffsetRecommendsPrecision() {
        assertEquals(TouchProfileMode.PRECISION, TouchProfileAdvisor.recommend(14f, 9))
    }

    @Test
    fun lowObservedOffsetRecommendsFast() {
        assertEquals(TouchProfileMode.FAST, TouchProfileAdvisor.recommend(3f, 9))
    }

    @Test
    fun middleObservedOffsetRecommendsBalanced() {
        assertEquals(TouchProfileMode.BALANCED, TouchProfileAdvisor.recommend(8f, 9))
    }

    @Test
    fun invalidMeasurementDoesNotProduceRecommendation() {
        assertNull(TouchProfileAdvisor.recommend(Float.NaN, 9))
        assertNull(TouchProfileAdvisor.recommend(null, 9))
    }
}
