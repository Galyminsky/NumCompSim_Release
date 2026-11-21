package me.proton.jobforandroid.compositionofnumbers

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.LayoutInflater
import android.view.ContextThemeWrapper
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.Bundle
import android.widget.ImageView
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.TextView
import android.widget.ScrollView
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.swipeUp
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.proton.jobforandroid.compositionofnumbers.presentation.MainActivity
import me.proton.jobforandroid.compositionofnumbers.presentation.EquationsGameViewModel
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import org.hamcrest.Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EquationsCriticalFlowInstrumentedTest {
    @Test fun watchRulesReusesTheExistingScreenAndBothBackActionsReturnToLevels() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
            onView(withId(R.id.ncs_v2_hub_equations_card)).perform(scrollTo(), click())
            repeat(2) { index ->
                onView(withId(R.id.equations_rules_action)).perform(click())
                scenario.onActivity {
                    val host = it.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    assertEquals(R.id.equationsRulesFragment, host.navController.currentDestination?.id)
                }
                onView(withId(R.id.equations_rules_body)).check(matches(isCompletelyDisplayed()))
                if (index == 0) onView(withId(R.id.equations_rules_back)).perform(click()) else pressBack()
                scenario.onActivity {
                    val host = it.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    assertEquals(R.id.equationsLevelFragment, host.navController.currentDestination?.id)
                }
            }
        }
    }

    @Test fun acceptedAnswersAdvanceAutomaticallyAndTimeoutShowsSuccessThenFreshReplay() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            startGame()
            val keys = intArrayOf(R.id.equations_key_0, R.id.equations_key_1, R.id.equations_key_2,
                R.id.equations_key_3, R.id.equations_key_4, R.id.equations_key_5, R.id.equations_key_6,
                R.id.equations_key_7, R.id.equations_key_8, R.id.equations_key_9)
            repeat(5) { index ->
                var answer = 0
                lateinit var game: EquationsGameViewModel
                scenario.onActivity {
                    game = model(it)
                    answer = EquationValidator.solutions(requireNotNull(game.question)).single() + if (index == 4) 1 else 0
                }
                answer.toString().forEach { digit -> onView(withId(keys[digit - '0'])).perform(scrollTo(), click()) }
                onView(withId(R.id.equations_submit)).perform(scrollTo(), click())
                scenario.onActivity { assertEquals(index + 1, model(it).answeredCount) }
                waitUntil(3_000) { assertEquals(index + 1, game.answeredCount); game.canEdit }
            }
            waitForResult()
            onView(withId(R.id.equations_result_heading)).check(matches(withText(R.string.equations_result_success)))
            onView(withId(R.id.equations_result_count)).check(matches(withText("4 / 5")))
            scenario.onActivity { assertTrue(EquationProgressStore(it).isUnlocked(EquationLevel.EASY)) }
            onView(withId(R.id.equations_result_repeat)).perform(click())
            destination(scenario, R.id.equationsRulesFragment)
            onView(withId(R.id.equations_start)).perform(click())
            scenario.onActivity { assertEquals(0, model(it).answeredCount); assertTrue(model(it).canEdit) }
            pressBack()
            destination(scenario, R.id.equationsRulesFragment)
            pressBack()
            destination(scenario, R.id.equationsLevelFragment)
        }
    }

    @Test fun unansweredTimeoutShowsFailurePreservesProgressAndReturnsToLevels() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var highest = EquationLevel.TEST
            scenario.onActivity { highest = EquationProgressStore(it).highestUnlocked() }
            startGame()
            waitForResult()
            onView(withId(R.id.equations_result_heading)).check(matches(withText(R.string.equations_result_failure)))
            onView(withId(R.id.equations_result_count)).check(matches(withText("0 / 0")))
            scenario.onActivity { assertEquals(highest, EquationProgressStore(it).highestUnlocked()) }
            onView(withId(R.id.equations_result_choose_level)).perform(click())
            destination(scenario, R.id.equationsLevelFragment)
        }
    }

    private fun startGame() {
        onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
        onView(withId(R.id.ncs_v2_hub_equations_card)).perform(scrollTo(), click())
        onView(withId(R.id.equations_level_test)).perform(click())
        onView(withId(R.id.equations_rules_level)).check(matches(withText(R.string.ncs_v2_test_level)))
        onView(withId(R.id.equations_start)).perform(click())
    }

    @Test fun availableLevelsAlwaysShowTheirRulesAndOnlyTheUnknownIsColored() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
            onView(withId(R.id.ncs_v2_hub_equations_card)).perform(scrollTo(), click())
            val rows = intArrayOf(R.id.equations_level_test, R.id.equations_level_easy,
                R.id.equations_level_normal, R.id.equations_level_hard)
            EquationLevel.values().forEachIndexed { index, level ->
                var unlocked = false
                scenario.onActivity { unlocked = EquationProgressStore(it).isUnlocked(level) }
                if (unlocked) repeat(2) {
                    onView(withId(rows[index])).perform(click())
                    destination(scenario, R.id.equationsRulesFragment)
                    scenario.onActivity { activity ->
                        val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                        assertEquals(level.name, host.childFragmentManager.primaryNavigationFragment?.arguments?.getString("level"))
                        assertTrue(host.childFragmentManager.primaryNavigationFragment?.view !is ScrollView)
                    }
                    onView(withId(R.id.equations_start)).perform(click())
                    scenario.onActivity { activity ->
                        assertEquals(level, model(activity).level)
                        val expression = activity.findViewById<TextView>(R.id.equations_expression).text as Spanned
                        val spans = expression.getSpans(0, expression.length, ForegroundColorSpan::class.java)
                        assertEquals(1, spans.size)
                        assertEquals("x", expression.subSequence(expression.getSpanStart(spans[0]), expression.getSpanEnd(spans[0])).toString())
                        assertEquals(activity.getColor(R.color.ncs_v2_primary), spans[0].foregroundColor)
                        assertTrue(activity.findViewById<View>(R.id.equations_key_0).background is RippleDrawable)
                    }
                    pressBack()
                    destination(scenario, R.id.equationsRulesFragment)
                    pressBack()
                    destination(scenario, R.id.equationsLevelFragment)
                }
            }
        }
    }

    @Test fun hubColorsAndNonScrollingScreensKeepAllActionsVisible() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
            var headingTop = 0
            scenario.onActivity { activity ->
                val cards = intArrayOf(R.id.ncs_v2_hub_arithmetic_card, R.id.ncs_v2_hub_comparison_card,
                    R.id.ncs_v2_hub_fractions_card, R.id.ncs_v2_hub_equations_card)
                val colors = cards.map { id ->
                    val card = activity.findViewById<View>(id)
                    assertTrue(card.foreground != null)
                    (card.background as GradientDrawable).color?.defaultColor
                }
                assertEquals(4, colors.toSet().size)
                headingTop = top(activity.findViewById(R.id.ncs_v2_main_hub_heading))
            }
            capture("hub")
            onView(withId(R.id.ncs_v2_hub_categories)).perform(swipeUp())
            scenario.onActivity { assertEquals(headingTop, top(it.findViewById(R.id.ncs_v2_main_hub_heading))) }
            onView(withId(R.id.ncs_v2_hub_equations_card)).perform(scrollTo(), click())
            capture("levels")
            var backTop = 0
            scenario.onActivity { backTop = top(it.findViewById(R.id.equations_back)) }
            scenario.onActivity { assertNoScroll(it.findViewById(R.id.main_container)) }
            scenario.onActivity { assertEquals(backTop, top(it.findViewById(R.id.equations_back))) }
            onView(withId(R.id.equations_rules_action)).check(matches(isCompletelyDisplayed())).perform(click())
            capture("rules")
            scenario.onActivity { backTop = top(it.findViewById(R.id.equations_back)) }
            scenario.onActivity { assertNoScroll(it.findViewById(R.id.main_container)) }
            scenario.onActivity { assertEquals(backTop, top(it.findViewById(R.id.equations_back))) }
            onView(withId(R.id.equations_start)).check(matches(isCompletelyDisplayed()))
            onView(withId(R.id.equations_rules_back)).check(matches(isCompletelyDisplayed()))
        }
    }

    private fun assertNoScroll(root: View) {
        assertTrue(root !is ScrollView && root !is androidx.core.widget.NestedScrollView)
        if (root is android.view.ViewGroup) for (index in 0 until root.childCount) assertNoScroll(root.getChildAt(index))
    }

    @Test fun nonScrollingLayoutsAreMeasuredAtReferenceCompactAndLargeFonts() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            onView(withId(R.id.ncs_v2_choose_lesson_button)).perform(click())
            onView(withId(R.id.ncs_v2_hub_equations_card)).perform(scrollTo(), click())
            scenario.onActivity { activity ->
                File(activity.externalCacheDir, "equations-layout-geometry.txt").writeText("")
                val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                measureLayouts(activity, requireNotNull(host.childFragmentManager.primaryNavigationFragment?.view),
                    R.layout.ncs_v2_equations_level, "levels")
            }
            for (level in EquationLevel.values()) {
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    host.navController.navigate(R.id.equationsRulesFragment, Bundle().apply { putString("level", level.name) })
                }
                onView(withId(R.id.equations_start)).check(matches(isCompletelyDisplayed()))
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    measureLayouts(activity, requireNotNull(host.childFragmentManager.primaryNavigationFragment?.view),
                        R.layout.ncs_v2_equations_rules, "rules-${level.name}")
                }
                pressBack()
            }
            for (success in listOf(true, false)) {
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    host.navController.navigate(R.id.equationsResultFragment, Bundle().apply {
                        putString("level", "TEST"); putInt("answeredCount", 5); putInt("correctCount", if (success) 4 else 3)
                        putString("newlyUnlocked", if (success) "EASY" else "")
                    })
                }
                onView(withId(R.id.equations_result_choose_level)).check(matches(isCompletelyDisplayed()))
                capture(if (success) "success" else "failure")
                scenario.onActivity { activity ->
                    val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
                    measureLayouts(activity, requireNotNull(host.childFragmentManager.primaryNavigationFragment?.view),
                        R.layout.ncs_v2_equations_result, if (success) "success" else "failure")
                }
                pressBack()
            }
        }
    }

    /** The heights below are available content heights, after system bars, not physical display heights. */
    private fun measureLayouts(activity: MainActivity, source: View, layout: Int, name: String) {
        assertNoScroll(source)
        for ((width, height, scale) in listOf(Triple(402, 874, 1f), Triple(360, 720, 1f), Triple(360, 720, 1.3f), Triple(360, 720, 2f))) {
            val configuration = Configuration(activity.resources.configuration).apply { fontScale = scale }
            val context = ContextThemeWrapper(activity.createConfigurationContext(configuration), activity.theme)
            val root = LayoutInflater.from(context).inflate(layout, null)
            fun copy(from: View, to: View) {
                to.visibility = from.visibility
                if (from is TextView && to is TextView) to.text = from.text
                if (from is ImageView && to is ImageView) to.setImageDrawable(from.drawable?.constantState?.newDrawable())
                if (from is ViewGroup && to is ViewGroup) for (index in 0 until from.childCount) copy(from.getChildAt(index), to.getChildAt(index))
            }
            copy(source, root)
            val density = context.resources.displayMetrics.density
            val w = (width * density).toInt(); val h = (height * density).toInt()
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            val issues = mutableListOf<String>()
            val content = if (root is android.widget.FrameLayout) root.getChildAt(0) else root
            if (content is ViewGroup) {
                var bottom = 0
                for (index in 0 until content.childCount) {
                    val child = content.getChildAt(index)
                    if (child.visibility != View.VISIBLE || child.height == 0) continue
                    if (child.top < bottom) issues += "overlapping vertical blocks"
                    bottom = child.bottom
                }
            }
            fun inspect(view: View, x: Int, y: Int) {
                if (view.visibility != View.VISIBLE) return
                val left = x + view.left; val top = y + view.top
                if (view is TextView && view.text.isNotEmpty()) {
                    if (left < 0 || top < 0 || left + view.width > w || top + view.height > h ||
                        (view.layout?.height ?: 0) > view.height - view.compoundPaddingTop - view.compoundPaddingBottom) {
                        issues += view.text.toString().take(42)
                    }
                    var descendant: View = view
                    while (descendant !== root) {
                        val parent = descendant.parent as? View ?: break
                        if (descendant.top < 0 || descendant.bottom > parent.height) {
                            issues += "text outside parent: ${view.text.toString().take(24)}"
                            break
                        }
                        descendant = parent
                    }
                }
                if (view is ImageView && view.id in intArrayOf(R.id.equations_level_friend, R.id.equations_result_raccoon, R.id.equations_result_friend) && view.height < 32 * density) {
                    issues += "illustration <32dp"
                }
                if (view is ViewGroup) for (index in 0 until view.childCount) inspect(view.getChildAt(index), left, top)
            }
            inspect(root, 0, 0)
            val line = "$name ${width}x$height font=$scale: ${if (issues.isEmpty()) "FIT" else issues.joinToString()}\n"
            File(activity.externalCacheDir, "equations-layout-geometry.txt").appendText(line)
            if (scale == 1f && width == 402) assertTrue(line, issues.isEmpty())
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(activity.externalCacheDir, "equations-layout-$name-$width-$scale.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    private fun top(view: View): Int = IntArray(2).also { view.getLocationOnScreen(it) }[1]

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.externalCacheDir, "equations-ux-$name.png").outputStream().use {
            check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        screenshot.recycle()
    }

    private fun model(activity: MainActivity): EquationsGameViewModel {
        val host = activity.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
        return ViewModelProvider(requireNotNull(host.childFragmentManager.primaryNavigationFragment))[EquationsGameViewModel::class.java]
    }

    private fun destination(scenario: ActivityScenario<MainActivity>, expected: Int) {
        scenario.onActivity {
            val host = it.supportFragmentManager.findFragmentById(R.id.main_container) as NavHostFragment
            assertEquals(expected, host.navController.currentDestination?.id)
        }
    }

    private fun waitForResult() = waitUntil(100_000) {
        it.rootView.findViewById<View>(R.id.equations_result_heading) != null
    }

    private fun waitUntil(timeout: Long, ready: (View) -> Boolean) {
        onView(isRoot()).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isRoot()
            override fun getDescription() = "wait for equations state within $timeout ms"
            override fun perform(controller: UiController, view: View) {
                val end = SystemClock.uptimeMillis() + timeout
                do {
                    if (ready(view)) return
                    controller.loopMainThreadForAtLeast(50)
                } while (SystemClock.uptimeMillis() < end)
                throw AssertionError("Equations state did not appear within $timeout ms")
            }
        })
    }
}
