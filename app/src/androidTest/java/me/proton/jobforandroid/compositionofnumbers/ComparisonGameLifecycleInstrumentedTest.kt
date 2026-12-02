package me.proton.jobforandroid.compositionofnumbers

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.proton.jobforandroid.compositionofnumbers.presentation.MainActivity
import android.os.Bundle
import android.os.Parcel
import androidx.test.platform.app.InstrumentationRegistry
import me.proton.jobforandroid.compositionofnumbers.data.ComparisonSessionDataSource
import me.proton.jobforandroid.compositionofnumbers.domain.entity.*
import me.proton.jobforandroid.compositionofnumbers.presentation.ComparisonGameFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.navigation.fragment.NavHostFragment
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import kotlin.random.Random
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComparisonGameLifecycleInstrumentedTest {
    @Before
    fun prepareRussianLanguage() = prepareRussianLanguageForUiTests()

    @After
    fun leaveDeterministicLanguageState() = prepareRussianLanguageForUiTests()


    @Test
    fun leavingBeforeNextTimerTickDoesNotTouchDestroyedView() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openComparisonGame(R.id.ncs_v2_comparison_hard_level)
            onView(withId(R.id.ncs_v2_comparison_game_back_button)).perform(click())
            onView(withId(R.id.ncs_v2_comparison_level_start_button)).check(matches(isDisplayed()))
            Thread.sleep(1_500L)
            onView(withId(R.id.ncs_v2_comparison_level_start_button)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun recreatingGameViewDoesNotDeliverOldTimerTickToNewView() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openComparisonGame(R.id.ncs_v2_comparison_hard_level)
            scenario.recreate()
            onView(withId(R.id.ncs_v2_comparison_game_time_value)).check(matches(isDisplayed()))
            Thread.sleep(1_500L)
            onView(withId(R.id.ncs_v2_comparison_game_time_value)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun timerExpiryNavigatesToResultWithoutStaleTick() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openComparisonGame(R.id.ncs_v2_comparison_test_level)
            Thread.sleep(17_000L)
            onView(withId(R.id.ncs_v2_comparison_result_retry_button)).check(matches(isDisplayed()))
            Thread.sleep(1_500L)
            onView(withId(R.id.ncs_v2_comparison_result_retry_button)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun leavingDuringAnswerFeedbackDoesNotTouchDestroyedView() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openComparisonGame(R.id.ncs_v2_comparison_hard_level)
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(R.id.ncs_v2_comparison_less_button)
                    .performClick()
                activity.findViewById<android.view.View>(R.id.ncs_v2_comparison_game_back_button)
                    .performClick()
            }
            onView(withId(R.id.ncs_v2_comparison_level_start_button)).check(matches(isDisplayed()))
            Thread.sleep(1_000L)
            onView(withId(R.id.ncs_v2_comparison_level_start_button)).check(matches(isDisplayed()))
        }
    }

    private fun openComparisonGame(levelId: Int) {
        onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
        onView(withId(R.id.ncs_v2_hub_comparison_card)).perform(click())
        onView(withId(R.id.ncs_v2_comparison_rules_ready_button)).perform(click())
        onView(withId(levelId)).perform(click())
        onView(withId(R.id.ncs_v2_comparison_level_start_button)).perform(click())
        onView(withId(R.id.ncs_v2_comparison_game_time_value)).check(matches(isDisplayed()))
    }
    private fun main(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun owner(): ComparisonGameFragment = ComparisonGameFragment()

    private fun saved(owner: ComparisonGameFragment, level: ComparisonLevel, mode: ComparisonSessionMode, count: Int, feedback: Boolean): Bundle {
        val questions = ComparisonSessionDataSource().generateQuestions(level, Random(3404))
        val encode = ComparisonGameFragment::class.java.getDeclaredMethod("encodeSide", ComparisonSide::class.java).apply { isAccessible = true }
        return Bundle().apply {
            putInt("comparison_version", 1)
            putString("comparison_mode", mode.name)
            putSerializable("comparison_questions", ArrayList(questions.map {
                (encode.invoke(owner, it.left) as IntArray) + (encode.invoke(owner, it.right) as IntArray)
            }))
            putIntArray("comparison_answers", questions.take(count).map { it.correctSign.ordinal }.toIntArray())
            putString("comparison_phase", if (feedback) "FEEDBACK" else "QUESTION")
            if (mode == ComparisonSessionMode.TIMED) putLong("comparison_deadline", 5_000_000_000L)
            putLong("comparison_feedback_end", if (feedback) 1_500L else 0L)
        }
    }


    private fun parcelCopy(bundle: Bundle): Bundle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(bundle)
            parcel.setDataPosition(0)
            requireNotNull(parcel.readBundle(ComparisonGameFragment::class.java.classLoader))
        } finally { parcel.recycle() }
    }

    private fun restore(owner: ComparisonGameFragment, level: ComparisonLevel, bundle: Bundle): ComparisonGameSession {
        val method = ComparisonGameFragment::class.java.getDeclaredMethod("restoreSession", ComparisonLevel::class.java, Bundle::class.java)
            .apply { isAccessible = true }
        val field = ComparisonGameFragment::class.java.getDeclaredField("session").apply { isAccessible = true }
        assertEquals(true, method.invoke(owner, level, parcelCopy(bundle)))
        val first = field.get(owner) as ComparisonGameSession
        val savedAgain = Bundle()
        owner.onSaveInstanceState(savedAgain)
        assertEquals(first.sessionMode.name, savedAgain.getString("comparison_mode"))
        assertEquals(first.answeredCount, savedAgain.getIntArray("comparison_answers")?.size)
        if (first.sessionMode == ComparisonSessionMode.UNTIMED) assertFalse(savedAgain.containsKey("comparison_deadline"))
        else assertEquals(bundle.getLong("comparison_deadline"), savedAgain.getLong("comparison_deadline"))
        assertEquals(bundle.getLong("comparison_feedback_end"), savedAgain.getLong("comparison_feedback_end"))
        val nextOwner = ComparisonGameFragment()
        assertEquals(true, method.invoke(nextOwner, level, parcelCopy(savedAgain)))
        val restored = field.get(nextOwner) as ComparisonGameSession
        assertEquals(first.sessionMode, restored.sessionMode)
        assertEquals(first.state, restored.state)
        assertEquals(first.answeredCount, restored.answeredCount)
        assertEquals(first.correctCount, restored.correctCount)
        assertEquals(first.currentQuestion, restored.currentQuestion)
        assertEquals(first.result, restored.result)
        return restored
    }

    @Test fun bothModesReplayAcceptedAnswersAndFeedbackExactlyOnce() = main {
        for (level in ComparisonLevel.entries) for (mode in ComparisonSessionMode.entries) {
            val owner = owner()
            val bundle = saved(owner, level, mode, 1, true)
            val session = restore(owner, level, bundle)
            assertEquals(mode, session.sessionMode)
            assertEquals(1, session.answeredCount)
            assertEquals(1, session.correctCount)
            assertEquals(ComparisonGameSession.State.FEEDBACK, session.state)
            assertThrows(IllegalStateException::class.java) { session.answer(ComparisonSign.LESS) }
            session.finishFeedback()
            assertEquals(ComparisonGameSession.State.QUESTION, session.state)
            assertEquals(1, session.answeredCount)
            if (mode == ComparisonSessionMode.UNTIMED) {
                session.expireTime()
                assertEquals(ComparisonGameSession.State.QUESTION, session.state)
            }
        }
    }

    @Test fun finalUntimedFeedbackRestoresWithoutADeadlineAndNeverIssuesAnotherQuestion() = main {
        for (level in ComparisonLevel.entries) {
            val owner = owner()
            val count = ComparisonSessionSettings.forLevel(level).untimedQuestionCount
            val bundle = saved(owner, level, ComparisonSessionMode.UNTIMED, count, true)
            assertFalse(bundle.containsKey("comparison_deadline"))
            val restored = restore(owner, level, bundle)
            assertNull(restored.result)
            restored.expireTime()
            assertEquals(ComparisonGameSession.State.FEEDBACK, restored.state)
            restored.finishFeedback()
            assertEquals(count, restored.result?.answeredCount)
            assertTrue(requireNotNull(restored.result).isSuccess)
            assertNull(restored.currentQuestion)
            assertThrows(IllegalStateException::class.java) { restored.answer(ComparisonSign.LESS) }
        }
    }

    @Test fun oldBundleWithoutModeIsTimedAndKeepsFullQuestionOrder() = main {
        val owner = owner()
        val bundle = saved(owner, ComparisonLevel.TEST, ComparisonSessionMode.TIMED, 1, false).apply {
            remove("comparison_version"); remove("comparison_mode")
        }
        val restored = restore(owner, ComparisonLevel.TEST, bundle)
        assertEquals(ComparisonSessionMode.TIMED, restored.sessionMode)
        assertEquals(1, restored.answeredCount)
        restored.expireTime()
        assertNotNull(restored.result)
    }

    @Test fun unknownModeAndInconsistentUntimedPhaseAreRejected() = main {
        for (invalidMode in listOf(true, false)) {
            val owner = owner()
            val count = ComparisonSessionSettings.forLevel(ComparisonLevel.TEST).untimedQuestionCount
            val bundle = saved(owner, ComparisonLevel.TEST, ComparisonSessionMode.UNTIMED, count, true).apply {
                if (invalidMode) putString("comparison_mode", "UNKNOWN")
                else putString("comparison_phase", "QUESTION")
            }
            assertRestoreRejected(ComparisonLevel.TEST, bundle)
        }
    }

    private fun assertRestoreRejected(level: ComparisonLevel, bundle: Bundle) {
        val rejected = owner()
        val method = ComparisonGameFragment::class.java.getDeclaredMethod("restoreSession", ComparisonLevel::class.java, Bundle::class.java)
            .apply { isAccessible = true }
        assertEquals(false, method.invoke(rejected, level, parcelCopy(bundle)))
        ComparisonGameFragment::class.java.getDeclaredMethod("answer", ComparisonSign::class.java)
            .apply { isAccessible = true }.invoke(rejected, ComparisonSign.LESS)
        ComparisonGameFragment::class.java.getDeclaredMethod("advanceAfterFeedback")
            .apply { isAccessible = true }.invoke(rejected)
        for (name in listOf("session", "questions", "selectedSign", "stoppedRemainingMs")) {
            assertNull(name, ComparisonGameFragment::class.java.getDeclaredField(name).apply { isAccessible = true }.get(rejected))
        }
        val history = ComparisonGameFragment::class.java.getDeclaredField("answerHistory").apply { isAccessible = true }.get(rejected) as List<*>
        assertTrue(history.isEmpty())
        for (name in listOf("deadlineElapsedMs", "feedbackEndUptimeMs")) {
            assertEquals(name, 0L, ComparisonGameFragment::class.java.getDeclaredField(name).apply { isAccessible = true }.getLong(rejected))
        }
        val marker = Bundle()
        rejected.onSaveInstanceState(marker)
        assertTrue(marker.getBoolean("comparison_restore_failed"))
        assertFalse(marker.containsKey("comparison_questions"))
        assertFalse(marker.containsKey("comparison_answers"))
        assertFalse(marker.containsKey("comparison_phase"))
        val nextOwner = owner()
        assertEquals(false, method.invoke(nextOwner, level, parcelCopy(marker)))
        assertNull(ComparisonGameFragment::class.java.getDeclaredField("session").apply { isAccessible = true }.get(nextOwner))
    }

    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private fun replaceFirstEncoding(bundle: Bundle, change: (IntArray) -> IntArray) {
        val list = (bundle.getSerializable("comparison_questions") as ArrayList<IntArray>).map { it.copyOf() }.toMutableList()
        list[0] = change(list[0])
        bundle.putSerializable("comparison_questions", ArrayList(list))
    }

    @Test fun damagedTypesMissingFieldsOrdinalsAndValuesAreRejectedWithoutPartialSession() = main {
        val mutations: List<Pair<String, (Bundle) -> Unit>> = listOf(
            "missing questions" to { it.remove("comparison_questions") },
            "wrong questions type" to { it.putString("comparison_questions", "damaged") },
            "wrong list element" to { it.putSerializable("comparison_questions", arrayListOf("damaged")) },
            "short list" to { it.putSerializable("comparison_questions", arrayListOf(intArrayOf(0, 1, 0, 0, 0, 2, 0, 0))) },
            "short encoding" to { replaceFirstEncoding(it) { values -> values.copyOf(7) } },
            "unknown side tag" to { replaceFirstEncoding(it) { values -> values.apply { this[0] = 2 } } },
            "number reserved data" to { replaceFirstEncoding(it) { values -> values.apply { this[2] = 1 } } },
            "number out of level range" to { replaceFirstEncoding(it) { values -> values.apply { this[1] = -1 } } },
            "wrong version type" to { it.putString("comparison_version", "1") },
            "unsupported version" to { it.putInt("comparison_version", 99) },
            "mode without version" to { it.remove("comparison_version") },
            "missing mode" to { it.remove("comparison_mode") },
            "wrong mode type" to { it.putInt("comparison_mode", 0) },
            "unknown phase" to { it.putString("comparison_phase", "UNKNOWN") },
            "missing phase" to { it.remove("comparison_phase") },
            "wrong phase type" to { it.putInt("comparison_phase", 0) },
            "missing answers" to { it.remove("comparison_answers") },
            "wrong answers type" to { it.putString("comparison_answers", "damaged") },
            "negative answer ordinal" to { it.putIntArray("comparison_answers", intArrayOf(-1)) },
            "large answer ordinal" to { it.putIntArray("comparison_answers", intArrayOf(Int.MAX_VALUE)) },
            "too many answers" to { it.putIntArray("comparison_answers", IntArray(46)) },
            "empty feedback" to { it.putIntArray("comparison_answers", intArrayOf()) },
            "missing feedback time" to { it.remove("comparison_feedback_end") },
            "wrong feedback time type" to { it.putInt("comparison_feedback_end", 1500) },
            "negative feedback time" to { it.putLong("comparison_feedback_end", -1L) },
            "feedback without feedback phase" to { it.putString("comparison_phase", "QUESTION") },
            "wrong failure marker" to { it.putString("comparison_restore_failed", "true") }
        )
        for (mode in ComparisonSessionMode.entries) for ((_, mutate) in mutations) {
            val bundle = saved(owner(), ComparisonLevel.TEST, mode, 1, true)
            mutate(bundle)
            assertRestoreRejected(ComparisonLevel.TEST, bundle)
        }
        assertRestoreRejected(ComparisonLevel.TEST, Bundle())
        for (mode in ComparisonSessionMode.entries) {
            val count = ComparisonSessionSettings.forLevel(ComparisonLevel.TEST).answerLimit(mode)
            val bundle = saved(owner(), ComparisonLevel.TEST, mode, count, true).apply {
                putString("comparison_phase", "QUESTION")
                putLong("comparison_feedback_end", 0L)
            }
            assertRestoreRejected(ComparisonLevel.TEST, bundle)
        }
        for (key in listOf("comparison_deadline", "comparison_stopped_remaining")) {
            val bundle = saved(owner(), ComparisonLevel.TEST, ComparisonSessionMode.UNTIMED, 1, true)
            bundle.putLong(key, 1L)
            assertRestoreRejected(ComparisonLevel.TEST, bundle)
        }
        for (mutate in listOf<(Bundle) -> Unit>(
            { it.remove("comparison_deadline") },
            { it.putString("comparison_deadline", "damaged") },
            { it.putLong("comparison_deadline", 0L) },
            { it.putLong("comparison_deadline", -1L) },
            { it.putLong("comparison_deadline", Long.MAX_VALUE) },
            { it.putLong("comparison_stopped_remaining", -1L) }
        )) {
            val bundle = saved(owner(), ComparisonLevel.TEST, ComparisonSessionMode.TIMED, 1, true)
            mutate(bundle)
            assertRestoreRejected(ComparisonLevel.TEST, bundle)
        }
        val normal = saved(owner(), ComparisonLevel.NORMAL, ComparisonSessionMode.TIMED, 1, true)
        replaceFirstEncoding(normal) { values -> values.apply { this[if (this[0] == 1) 2 else 6] = 99 } }
        assertRestoreRejected(ComparisonLevel.NORMAL, normal)
        val division = saved(owner(), ComparisonLevel.HARD, ComparisonSessionMode.TIMED, 1, true)
        replaceFirstEncoding(division) { values -> values.apply { this[2] = ComparisonOperation.DIVISION.ordinal; this[3] = 0 } }
        assertRestoreRejected(ComparisonLevel.HARD, division)
    }

    @Test fun unansweredSnapshotsAndLegacyFeedbackRemainSupported() = main {
        for (level in ComparisonLevel.entries) {
            for (mode in ComparisonSessionMode.entries) {
                val restored = restore(owner(), level, saved(owner(), level, mode, 0, false))
                assertEquals(ComparisonGameSession.State.QUESTION, restored.state)
                assertEquals(0, restored.answeredCount)
                assertNotNull(restored.currentQuestion)
            }
            val legacy = saved(owner(), level, ComparisonSessionMode.TIMED, 1, true).apply {
                remove("comparison_version"); remove("comparison_mode")
            }
            val restored = restore(owner(), level, legacy)
            assertEquals(ComparisonSessionMode.TIMED, restored.sessionMode)
            assertEquals(ComparisonGameSession.State.FEEDBACK, restored.state)
            assertEquals(1, restored.answeredCount)
        }
    }

    @Test fun finishedTimedAndUntimedSnapshotsAndExpiredLegacyRemainSupported() = main {
        for (level in ComparisonLevel.entries) for (mode in ComparisonSessionMode.entries) {
            val count = ComparisonSessionSettings.forLevel(level).answerLimit(mode)
            val snapshot = saved(owner(), level, mode, count, true).apply {
                putString("comparison_phase", "FINISHED")
                putLong("comparison_feedback_end", 0L)
            }
            val restored = restore(owner(), level, snapshot)
            assertEquals(ComparisonGameSession.State.FINISHED, restored.state)
            assertEquals(count, restored.result?.answeredCount)
            assertTrue(requireNotNull(restored.result).isSuccess)
        }
        val legacy = saved(owner(), ComparisonLevel.TEST, ComparisonSessionMode.TIMED, 0, false).apply {
            remove("comparison_version"); remove("comparison_mode")
            putString("comparison_phase", "FINISHED"); putLong("comparison_deadline", 1L)
        }
        val restored = restore(owner(), ComparisonLevel.TEST, legacy)
        assertEquals(ComparisonSessionMode.TIMED, restored.sessionMode)
        assertEquals(0, restored.result?.answeredCount)
    }

    @Test fun damagedSavedStateReturnsToExistingSelectionAfterRealRecreation() {
        for (missingQuestions in listOf(true, false)) {
            val corrupted = AtomicBoolean(false)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                openComparisonGame(R.id.ncs_v2_comparison_test_level)
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    host.childFragmentManager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
                        override fun onFragmentSaveInstanceState(fm: FragmentManager, fragment: Fragment, outState: Bundle) {
                            if (fragment is ComparisonGameFragment) {
                                if (missingQuestions) outState.remove("comparison_questions")
                                else outState.putString("comparison_mode", "UNKNOWN")
                                corrupted.set(true)
                            }
                        }
                    }, false)
                }
                scenario.recreate()
                assertTrue("The framework snapshot must actually be corrupted", corrupted.get())
                onView(withId(R.id.ncs_v2_comparison_level_start_button)).check(matches(isDisplayed()))
                onView(withId(R.id.ncs_v2_comparison_result_retry_button)).check(doesNotExist())
                scenario.onActivity { activity ->
                    val nav = (activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment).navController
                    assertEquals(R.id.comparisonLevelFragment, nav.currentDestination?.id)
                    assertThrows(IllegalArgumentException::class.java) { nav.getBackStackEntry(R.id.comparisonGameFragment) }
                    assertThrows(IllegalArgumentException::class.java) { nav.getBackStackEntry(R.id.comparisonResultFragment) }
                }
            }
        }
    }
}
