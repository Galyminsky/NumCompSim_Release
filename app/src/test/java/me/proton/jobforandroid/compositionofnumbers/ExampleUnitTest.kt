package me.proton.jobforandroid.compositionofnumbers

import org.junit.Test

import org.junit.Assert.*
import me.proton.jobforandroid.compositionofnumbers.presentation.calculatePercentOfRightAnswers

class ExampleUnitTest {
    @Test
    fun answerPercentagePreservesExactPercentagesWithoutOverflow() {
        assertEquals(58, calculatePercentOfRightAnswers(29, 50))
        assertEquals(100, calculatePercentOfRightAnswers(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun answerPercentageUsesZeroForNoAnswersAndTruncatesFractions() {
        assertEquals(0, calculatePercentOfRightAnswers(0, 0))
        assertEquals(0, calculatePercentOfRightAnswers(0, 3))
        assertEquals(66, calculatePercentOfRightAnswers(2, 3))
        assertEquals(70, calculatePercentOfRightAnswers(7, 10))
        assertEquals(100, calculatePercentOfRightAnswers(3, 3))
    }
}
