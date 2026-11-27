package me.proton.jobforandroid.compositionofnumbers

import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.Lifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.presentation.LanguageSelectionDialogFragment
import me.proton.jobforandroid.compositionofnumbers.presentation.MainActivity
import org.hamcrest.Matcher
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CriticalFlowsInstrumentedTest {

    @Before
    fun prepareRussianLanguage() = prepareRussianLanguageForUiTests()

    @After
    fun leaveDeterministicLanguageState() = prepareRussianLanguageForUiTests()

    @Test
    fun launchMainActivityAutonomously() {
        val tag = "AutonomousLaunch"
        val startedAt = SystemClock.elapsedRealtime()
        var phase = "TEST_BEGIN"
        var scenario: ActivityScenario<MainActivity>? = null
        var primaryFailure: Throwable? = null
        var uiConfirmed = false
        var closeConfirmed = false
        fun record(event: String) {
            Log.i(tag, "launchMainActivityAutonomously +${SystemClock.elapsedRealtime() - startedAt}ms $event")
        }

        record(phase)
        try {
            phase = "ACTIVITY_LAUNCH"
            record("LAUNCH_CALL MainActivity")
            val launched = ActivityScenario.launch(MainActivity::class.java)
            scenario = launched
            record("LAUNCH_RETURN state=${launched.state}")

            phase = "LIFECYCLE_CHECK"
            assertEquals("MainActivity must be RESUMED after launch", Lifecycle.State.RESUMED, launched.state)
            record("LIFECYCLE_CONFIRMED state=${launched.state}")

            phase = "WELCOME_UI_CHECK"
            assertDisplayed(R.id.ncs_v2_choose_lesson_button)
            assertDisplayed(R.id.ncs_v2_documents_button)
            launched.onActivity { activity ->
                val host = activity.supportFragmentManager
                    .findFragmentById(R.id.main_container) as NavHostFragment
                assertEquals(R.id.ncsV2WelcomeFragment, host.navController.currentDestination?.id)
                assertEquals(Lifecycle.State.RESUMED, activity.lifecycle.currentState)
                assertTrue("First language choice must be completed", AppSettingsStore(activity).hasExplicitLanguageChoice())
                assertTrue("No language dialog may own focus in a prepared scenario", languageDialogs(activity).isEmpty())
                assertTrue("MainActivity must own the focused window", activity.hasWindowFocus())
                assertTrue("MainActivity must remain alive", !activity.isFinishing && !activity.isDestroyed)
            }
            uiConfirmed = true
            record("SCREEN_CONFIRMED destination=ncsV2WelcomeFragment CTA=ncs_v2_choose_lesson_button windowFocused=true")
        } catch (failure: Throwable) {
            primaryFailure = failure
            Log.e(tag, "launchMainActivityAutonomously FAILED phase=$phase elapsedMs=${SystemClock.elapsedRealtime() - startedAt}", failure)
            throw failure
        } finally {
            try {
                val launched = scenario
                if (launched != null) {
                    record("ACTIVITY_CLOSE_CALL state=${launched.state}")
                    launched.close()
                    assertEquals("Activity must be destroyed after close", Lifecycle.State.DESTROYED, launched.state)
                    closeConfirmed = true
                    record("ACTIVITY_CLOSE_RETURN state=${launched.state}")
                } else {
                    record("ACTIVITY_CLOSE_UNAVAILABLE launch did not return a scenario")
                }
            } catch (closeFailure: Throwable) {
                Log.e(tag, "launchMainActivityAutonomously FAILED during Activity close", closeFailure)
                val originalFailure = primaryFailure
                if (originalFailure != null) originalFailure.addSuppressed(closeFailure)
                else throw closeFailure
            } finally {
                record("TEST_END uiConfirmed=$uiConfirmed closeConfirmed=$closeConfirmed")
            }
        }
    }

    @Test
    fun launchMainActivityAndShowWelcomeScreen() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertDisplayed(R.id.ncs_v2_choose_lesson_button)
            assertDisplayed(R.id.ncs_v2_documents_button)
        }
    }

    @Test
    fun navigateFromWelcomeToLessonSelection() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openArithmeticLessonSelection()
        }
    }

    @Test
    fun fullNavigationFlowFromWelcomeToGameAndResult() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openArithmeticGame(R.id.ncs_v2_test_level_item)
            // No answers: the real TEST timer leads deterministically to failure.
            assertDisplayed(R.id.ncs_v2_result_failure_retry_button, timeoutMs = 20_000L)
            assertDisplayed(R.id.ncs_v2_result_failure_choose_level_button)
        }
    }

    @Test
    fun recreateActivityOnWelcomeScreenAndGameScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertDisplayed(R.id.ncs_v2_choose_lesson_button)
            scenario.recreate()
            assertDisplayed(R.id.ncs_v2_choose_lesson_button)
            assertDisplayed(R.id.ncs_v2_documents_button)

            // HARD gives the recreation check time to finish without changing any timer.
            openArithmeticGame(R.id.ncs_v2_hard_level_item)
            assertGameDestination(scenario)
            scenario.recreate()
            scrollToAndAssertDisplayed(R.id.ncs_v2_game_equation)
            onView(withId(R.id.ncs_v2_game_answer_1)).perform(scrollTo())
            assertDisplayed(R.id.ncs_v2_game_answer_1)
            assertGameDestination(scenario)
        }
    }

    @Test
    fun returnFromGameToLevelSelectionWithToolbarAndSystemBack() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openArithmeticGame(R.id.ncs_v2_hard_level_item)
            onView(withId(R.id.ncs_v2_game_back_button)).perform(scrollTo(), click())
            assertDisplayed(R.id.ncs_v2_start_game_button)

            onView(withId(R.id.ncs_v2_start_game_button)).perform(click())
            scrollToAndAssertDisplayed(R.id.ncs_v2_game_equation)
            pressBack()
            assertDisplayed(R.id.ncs_v2_start_game_button)
        }
    }

    @Test
    fun multipleActivityLaunchAndCloseCycle() {
        repeat(3) {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertDisplayed(R.id.ncs_v2_choose_lesson_button)
            }
        }
    }

    @Test
    fun navigateFromWelcomeThroughArithmeticRulesToLevelSelection() {
        // This checks navigation only; it makes no claim about network availability.
        ActivityScenario.launch(MainActivity::class.java).use {
            openArithmeticLevelSelection()
        }
    }

    @Test
    fun firstLaunchRequiresExplicitChoiceAndBackDoesNotDismissIt() {
        resetFirstLanguageChoice()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertMandatoryLanguageDialog(scenario)
            pressBack()
            assertMandatoryLanguageDialog(scenario)
            scenario.recreate()
            assertMandatoryLanguageDialog(scenario)

            var beforeChoice: MainActivity? = null
            scenario.onActivity { beforeChoice = it }
            onView(withId(R.id.ncs_v2_language_ru)).perform(click())
            assertLanguageOnWelcome(scenario, "ru")
            scenario.onActivity {
                assertSame("Choosing the current Russian locale must not recreate Activity", beforeChoice, it)
            }
        }
    }

    @Test
    fun russianChoiceSurvivesActivityRestart() =
        verifyLanguageChoiceSurvivesActivityRestart("ru", R.id.ncs_v2_language_ru)

    @Test
    fun kazakhChoiceSurvivesActivityRestart() =
        verifyLanguageChoiceSurvivesActivityRestart("kk", R.id.ncs_v2_language_kk)

    @Test
    fun englishChoiceSurvivesActivityRestart() =
        verifyLanguageChoiceSurvivesActivityRestart("en", R.id.ncs_v2_language_en)

    private fun verifyLanguageChoiceSurvivesActivityRestart(language: String, buttonId: Int) {
        resetFirstLanguageChoice()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertMandatoryLanguageDialog(scenario)
            onView(withId(buttonId)).perform(click())
            assertLanguageOnWelcome(scenario, language)
            scenario.recreate()
            assertLanguageOnWelcome(scenario, language)
        }
        // Close and relaunch, rather than treating recreation alone as a restart.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertLanguageOnWelcome(scenario, language)
        }
    }

    private fun resetFirstLanguageChoice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // AppSettingsStore has no reset API. Remove only its existing UI flag in this fixture.
        assertTrue(context.getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)
            .edit().remove("explicit_language_choice").commit())
        assertFalse(AppSettingsStore(context).hasExplicitLanguageChoice())
    }

    private fun assertMandatoryLanguageDialog(scenario: ActivityScenario<MainActivity>) {
        // The dialog has its own window; do not poll a previously selected Activity root.
        awaitUiLanguage("ru", expectLanguageDialog = true)
        assertDisplayed(R.id.ncs_v2_language_ru)
        assertDisplayed(R.id.ncs_v2_language_kk)
        assertDisplayed(R.id.ncs_v2_language_en)
        scenario.onActivity { activity ->
            val host = activity.supportFragmentManager
                .findFragmentById(R.id.main_container) as NavHostFragment
            assertEquals(R.id.ncsV2WelcomeFragment, host.navController.currentDestination?.id)
            assertEquals(Lifecycle.State.RESUMED, activity.lifecycle.currentState)
            assertFalse(AppSettingsStore(activity).hasExplicitLanguageChoice())
            val dialogs = languageDialogs(activity)
            assertEquals("Exactly one mandatory language dialog must be showing", 1, dialogs.size)
            val dialog = dialogs.single()
            assertFalse("First choice must not be cancelable", dialog.isCancelable)
            assertTrue("The modal dialog must own focus", dialog.requireDialog().window?.decorView?.hasWindowFocus() == true)
            assertFalse("Activity must not own focus while the modal dialog is open", activity.hasWindowFocus())
            assertTrue("MainActivity must remain alive", !activity.isFinishing && !activity.isDestroyed)
        }
    }

    private fun assertLanguageOnWelcome(scenario: ActivityScenario<MainActivity>, language: String) {
        awaitUiLanguage(language)
        assertDisplayed(R.id.ncs_v2_choose_lesson_button)
        assertDisplayed(R.id.ncs_v2_documents_button)
        var expectedLabel = ""
        scenario.onActivity { activity ->
            val host = activity.supportFragmentManager
                .findFragmentById(R.id.main_container) as NavHostFragment
            assertEquals(R.id.ncsV2WelcomeFragment, host.navController.currentDestination?.id)
            assertEquals(Lifecycle.State.RESUMED, activity.lifecycle.currentState)
            assertEquals(language, AppCompatDelegate.getApplicationLocales()[0]?.language)
            assertEquals(language, activity.resources.configuration.locales[0].language)
            assertTrue(AppSettingsStore(activity).hasExplicitLanguageChoice())
            assertTrue("Language dialog must not reopen after the choice", languageDialogs(activity).isEmpty())
            assertTrue("MainActivity must regain focus after the choice", activity.hasWindowFocus())
            expectedLabel = activity.getString(R.string.ncs_v2_choose_lesson)
        }
        onView(withId(R.id.ncs_v2_choose_lesson_button))
            .check(matches(hasDescendant(withText(expectedLabel))))
    }

    private fun openArithmeticLessonSelection() {
        assertDisplayed(R.id.ncs_v2_choose_lesson_button)
        onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
        assertDisplayed(R.id.ncs_v2_main_hub_heading)
        onView(withId(R.id.ncs_v2_hub_arithmetic_card)).perform(scrollTo(), click())
        assertDisplayed(R.id.ncs_v2_start_addition_button)
        onView(withId(R.id.ncs_v2_addition_item)).perform(scrollTo())
        assertDisplayed(R.id.ncs_v2_addition_item)
    }

    private fun openArithmeticLevelSelection() {
        openArithmeticLessonSelection()
        onView(withId(R.id.ncs_v2_start_addition_button)).perform(click())
        scrollToAndAssertDisplayed(R.id.ncs_v2_ready_button)
        onView(withId(R.id.ncs_v2_ready_button)).perform(click())
        assertDisplayed(R.id.ncs_v2_start_game_button)
    }

    private fun openArithmeticGame(levelViewId: Int) {
        openArithmeticLevelSelection()
        onView(withId(levelViewId)).perform(scrollTo(), click())
        onView(withId(R.id.ncs_v2_start_game_button)).perform(click())
        scrollToAndAssertDisplayed(R.id.ncs_v2_game_equation)
    }

    private fun assertGameDestination(scenario: ActivityScenario<MainActivity>) {
        scenario.onActivity { activity ->
            val host = activity.supportFragmentManager
                .findFragmentById(R.id.main_container) as NavHostFragment
            assertEquals(R.id.gameFragment, host.navController.currentDestination?.id)
        }
    }

    private fun scrollToAndAssertDisplayed(viewId: Int) {
        waitForView(viewId, timeoutMs = 10_000L, requireDisplayed = false)
        onView(withId(viewId)).perform(scrollTo()).check(matches(isDisplayed()))
    }

    private fun assertDisplayed(viewId: Int, timeoutMs: Long = 10_000L) {
        waitForView(viewId, timeoutMs, requireDisplayed = true)
        onView(withId(viewId)).check(matches(isDisplayed()))
    }

    private fun waitForView(viewId: Int, timeoutMs: Long, requireDisplayed: Boolean) {
        // Espresso does not automatically wait for the app's delayed navigation callbacks.
        onView(isRoot()).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isRoot()
            override fun getDescription(): String =
                "wait up to $timeoutMs ms for view ID $viewId (displayed=$requireDisplayed)"

            override fun perform(uiController: UiController, view: View) {
                val deadline = SystemClock.uptimeMillis() + timeoutMs
                do {
                    val target = view.rootView.findViewById<View>(viewId)
                    if (target != null && (!requireDisplayed || isDisplayed().matches(target))) return
                    uiController.loopMainThreadForAtLeast(50L)
                } while (SystemClock.uptimeMillis() < deadline)
                throw AssertionError("View ID $viewId was not ready within $timeoutMs ms")
            }
        })
    }
}

/** Shared language fixture for gameplay UI suites; never clears game progress or other preferences. */
internal fun prepareRussianLanguageForUiTests() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    assertTrue("Could not persist the completed language choice", AppSettingsStore(context).confirmLanguageChoice())
    // A live delegate is required for the existing AppCompat path on every supported API.
    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        scenario.onActivity { it.setApplicationLanguage("ru") }
        awaitUiLanguage("ru")
    }
}

private fun languageDialogs(activity: MainActivity): List<LanguageSelectionDialogFragment> {
    val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
    return host.childFragmentManager.fragments.filterIsInstance<LanguageSelectionDialogFragment>()
        .filter { it.dialog?.isShowing == true }
}

private fun awaitUiLanguage(language: String, expectLanguageDialog: Boolean = false) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val deadline = SystemClock.uptimeMillis() + 10_000L
    var lastState = "No resumed MainActivity"
    do {
        var ready = false
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).filterIsInstance<MainActivity>().singleOrNull()
            if (activity != null) {
                val selected = AppCompatDelegate.getApplicationLocales()[0]?.language
                val configured = activity.resources.configuration.locales[0].language
                val activityFocused = activity.hasWindowFocus()
                val dialogs = languageDialogs(activity)
                val dialogFocused = dialogs.singleOrNull()?.dialog?.window?.decorView?.hasWindowFocus() == true
                val choiceCompleted = AppSettingsStore(activity).hasExplicitLanguageChoice()
                lastState = "selected=$selected configured=$configured activityFocused=$activityFocused " +
                    "languageDialogs=${dialogs.size} dialogFocused=$dialogFocused choiceCompleted=$choiceCompleted"
                val windowReady = if (expectLanguageDialog) {
                    dialogs.size == 1 && dialogFocused && !activityFocused && !choiceCompleted
                } else {
                    dialogs.isEmpty() && activityFocused && choiceCompleted
                }
                ready = selected == language && configured == language && windowReady
            }
        }
        if (ready) return
        SystemClock.sleep(25L)
    } while (SystemClock.uptimeMillis() < deadline)
    throw AssertionError("Language $language (dialogExpected=$expectLanguageDialog) did not become ready within 10000 ms: $lastState")
}
