package me.proton.jobforandroid.compositionofnumbers

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.proton.jobforandroid.compositionofnumbers.presentation.MainActivity
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DeferredArithmeticNavigationInstrumentedTest {
    @Before
    fun prepareRussianLanguage() = prepareRussianLanguageForUiTests()

    @After
    fun leaveDeterministicLanguageState() = prepareRussianLanguageForUiTests()

    @Test fun lessonTransitionWaitsForResumedViewAfterFeedback() =
        verifyDeferredTransition(R.id.ncsV2LessonSelectionFragment, R.id.welcomeFragment) { root ->
            assertTrue(root.findViewById<View>(R.id.ncs_v2_start_addition_button).performClick())
        }

    @Test fun pendingGameStartSurvivesSelectionFeedbackWhileViewIsStarted() =
        verifyDeferredTransition(R.id.chooseLevelFragment2, R.id.gameFragment) { root ->
            assertTrue(root.findViewById<View>(R.id.ncs_v2_easy_level_item).performClick())
            assertTrue(root.findViewById<View>(R.id.ncs_v2_start_game_button).performClick())
        }

    private fun verifyDeferredTransition(source: Int, target: Int, click: (View) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            lateinit var fragment: Fragment
            val feedbackFinished = CountDownLatch(1)
            scenario.onActivity { activity ->
                val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                host.navController.navigate(source)
                host.childFragmentManager.executePendingTransactions()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                fragment = requireNotNull(host.childFragmentManager.primaryNavigationFragment)
                assertEquals(source, host.navController.currentDestination?.id)
                click(fragment.requireView())
                // Pause in the same main-thread event, before the 120+150 ms callback can run.
                host.childFragmentManager.beginTransaction()
                    .setMaxLifecycle(fragment, Lifecycle.State.STARTED).commitNow()
                assertEquals(Lifecycle.State.STARTED, fragment.viewLifecycleOwner.lifecycle.currentState)
                Handler(Looper.getMainLooper()).postDelayed({ feedbackFinished.countDown() }, 400L)
            }
            assertTrue("Feedback callback did not get a main-thread turn", feedbackFinished.await(5, TimeUnit.SECONDS))
            scenario.onActivity { activity ->
                val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                assertEquals("Navigation must wait while the source view is paused", source,
                    host.navController.currentDestination?.id)
                host.childFragmentManager.beginTransaction()
                    .setMaxLifecycle(fragment, Lifecycle.State.RESUMED).commitNow()
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                assertEquals("Pending navigation must be delivered on resume", target,
                    host.navController.currentDestination?.id)
            }
        }
    }
}
