package app.qrikkiyomi

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.qrikkiyomi.core.DotWindow
import app.qrikkiyomi.core.Onboarding
import app.qrikkiyomi.core.OnboardingFocus
import app.qrikkiyomi.core.OnboardingPage
import app.qrikkiyomi.core.Store
import app.qrikkiyomi.ui.OnboardingState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** v0.8.0: the first-run pages in the real Activity (docs/ONBOARDING.md). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-night", application = QrTestApplication::class)
class OnboardingTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    @Before
    fun freshInstall() {
        prefs.edit().clear().commit()
    }

    private fun title(page: OnboardingPage, focus: OnboardingFocus? = null) =
        Onboarding.text(page, focus).title

    private fun waitFor(text: String) = rule.waitUntil(10_000) {
        rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) {
        waitFor(text)
        rule.onNodeWithText(text).performClick()
    }

    private fun arrive(page: OnboardingPage, focus: OnboardingFocus? = null) {
        waitFor(title(page, focus))
        rule.waitForIdle()
        rule.onNodeWithText(title(page, focus)).assertIsDisplayed()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(File("src/test/screenshots", "onboarding_$name.png"))
    }

    private fun model(scenario: ActivityScenario<MainActivity>): AppModel {
        lateinit var m: AppModel
        scenario.onActivity { m = ViewModelProvider(it)[AppModel::class.java] }
        return m
    }

    private fun raisePhone() = rule.onNodeWithContentDescription("棚に並んだ6つのコードと、その横のスマホ")
        .performTouchInput {
            down(centerRight.copy(x = right - 10f))
            repeat(20) { moveBy(Offset(-width * 0.05f, 0f)) }
            up()
        }

    /** Every page, left the way a user leaves it. */
    private fun walk(focus: OnboardingFocus, answer: String, shots: String? = null) {
        OnboardingPage.entries.forEach { page ->
            arrive(page, focus)
            if (shots != null) shot("$shots%02d_${page.name.lowercase()}".format(page.ordinal + 1))
            when (page) {
                OnboardingPage.CHOICE -> tap(answer)
                OnboardingPage.TRY -> raisePhone()
                OnboardingPage.START -> tap("カメラで読む")
                else -> tap("次へ")
            }
        }
    }

    @Test
    fun walksThroughToTheCameraRequest() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            walk(OnboardingFocus.READ, "1つずつ読むのが面倒", shots = "")
            rule.waitUntil(5_000) { prefs.getBoolean("cameraPermissionRequested", false) }
            scenario.onActivity {
                val asked = shadowOf(it).lastRequestedPermission
                assertEquals(listOf(Manifest.permission.CAMERA), asked.requestedPermissions.toList())
                it.onRequestPermissionsResult(
                    asked.requestCode, asked.requestedPermissions, intArrayOf(-1),
                )
            }
            waitFor("連続スキャンを開始")
            assertNull(model(scenario).onboarding)
            assertFalse(Store(context).needsOnboarding())
            // Finished pages are not a first success.
            assertFalse(Store(context).multiHintDone)
            assertFalse(Store(context).countFirst)
        }
        ActivityScenario.launch(MainActivity::class.java).use { waitFor("連続スキャンを開始") }
    }

    @Test
    fun losingCountPutsTheCountFirst() {
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("次へ")
            tap("件数が分からなくなる")
            arrive(OnboardingPage.MATCH, OnboardingFocus.COUNT)
            tap("次へ")
            arrive(OnboardingPage.IDENTITY)
            tap("次へ")
            arrive(OnboardingPage.VALUE_FIRST, OnboardingFocus.COUNT)
            rule.onNodeWithText("読んだ件数が、\nひと目でわかる").assertIsDisplayed()
            tap("スキップ")
            waitFor("連続スキャンを開始")
            assertTrue(Store(context).countFirst)
        }
    }

    @Test
    fun theQuestionCannotBeSwipedPast() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tap("次へ")
            arrive(OnboardingPage.CHOICE)
            assertTrue(rule.onAllNodesWithText("次へ").fetchSemanticsNodes().isEmpty())
            rule.onRoot().performTouchInput { swipeLeft() }
            rule.waitForIdle()
            assertEquals(OnboardingPage.CHOICE.ordinal, model(scenario).onboarding?.page)
        }
    }

    @Test
    fun puttingOffTheTryOutEndsThePagesWithoutASuccess() {
        ActivityScenario.launch(MainActivity::class.java).use {
            OnboardingPage.entries.takeWhile { it != OnboardingPage.TRY }.forEach { page ->
                arrive(page, OnboardingFocus.UNDECIDED)
                tap(if (page == OnboardingPage.CHOICE) "まだわからない" else "次へ")
            }
            arrive(OnboardingPage.TRY)
            tap("あとで試す")
            waitFor("カメラを許可する")
            assertFalse(Store(context).needsOnboarding())
            assertFalse(Store(context).multiHintDone)
        }
    }

    @Test
    fun aScreenReaderCanDoTheTryOut() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { model(scenario).onboarding = OnboardingState(6) }
            arrive(OnboardingPage.TRY)
            rule.onNodeWithContentDescription("棚に並んだ6つのコードと、その横のスマホ")
                .performSemanticsAction(SemanticsActions.OnClick)
            arrive(OnboardingPage.TRY_RESULT)
        }
    }

    @Test
    fun rebuildingTheScreenKeepsPageAndAnswer() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tap("次へ")
            tap("1つずつ読むのが面倒")
            arrive(OnboardingPage.MATCH, OnboardingFocus.READ)
            scenario.recreate()
            arrive(OnboardingPage.MATCH, OnboardingFocus.READ)

            val restored = AppModel(context as Application)
            restored.restoreUi(model(scenario).saveUi())
            assertEquals(OnboardingPage.MATCH.ordinal, restored.onboarding?.page)
            assertEquals(OnboardingFocus.READ, restored.onboarding?.focus)
        }
    }

    @Test
    fun backGoesOnePageBack() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tap("次へ")
            arrive(OnboardingPage.CHOICE)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            arrive(OnboardingPage.HOOK)
        }
    }

    @Test
    fun anUpdateIsNotAFirstRun() {
        assertTrue(Store(context).needsOnboarding())
        Store(context).vibrateOnDetect = false
        assertFalse(Store(context).needsOnboarding())

        prefs.edit().clear().commit()
        Store(context).saveAll(emptyList())
        assertFalse(Store(context).needsOnboarding())
    }

    @Test
    fun aSharedTextGoesStraightToWork() {
        val share = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "shared-text")
        ActivityScenario.launch<MainActivity>(share).use { waitFor("shared-text") }
    }

    @Test
    fun settingsShowThePagesAgain() {
        Store(context).finishOnboarding()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tap("設定")
            waitFor("使い方を見る")
            rule.onNodeWithText("使い方を見る").performScrollTo().performClick()
            arrive(OnboardingPage.HOOK)
            assertNotNull(model(scenario).onboarding)
            tap("スキップ")
            waitFor("連続スキャンを開始")
        }
    }

    /** Bright colours, and the hardest size: a small phone with 200% text. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-notnight")
    fun lightShots() = shots("light_", OnboardingPage.CHOICE, OnboardingPage.TRY, OnboardingPage.STEP_OPEN)

    @Test
    @Config(qualifiers = "w320dp-h568dp-night")
    fun largeTextShots() {
        RuntimeEnvironment.setFontScale(2f)
        shots("large_text_", OnboardingPage.CHOICE, OnboardingPage.VALUE_SECOND, OnboardingPage.TRY, OnboardingPage.STEP_OPEN)
    }

    private fun shots(prefix: String, vararg pages: OnboardingPage) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            pages.forEach { page ->
                scenario.onActivity {
                    model(scenario).onboarding =
                        OnboardingState(page.ordinal, OnboardingFocus.READ)
                }
                waitFor(title(page, OnboardingFocus.READ))
                shot(prefix + page.name.lowercase())
            }
        }
    }

    @Test
    fun wordsAndDotsFollowTheRules() {
        val total = OnboardingPage.entries.size
        assertEquals(0, DotWindow.start(0, total))
        assertEquals(0, DotWindow.start(2, total))
        assertEquals(1, DotWindow.start(3, total))
        assertEquals(total - 5, DotWindow.start(total - 1, total))
        assertEquals(0, DotWindow.start(3, 4))

        // Both values are shown, whichever comes first.
        OnboardingFocus.entries.forEach { f ->
            assertNotEquals(
                Onboarding.text(OnboardingPage.VALUE_FIRST, f),
                Onboarding.text(OnboardingPage.VALUE_SECOND, f),
            )
        }
        listOf(Onboarding.choicePraise, Onboarding.tryPraise, Onboarding.startPraise).forEach { list ->
            assertTrue(list.size >= 3)
            list.forEach { assertNotEquals(it, Onboarding.praise(list, it)) }
        }
    }
}
