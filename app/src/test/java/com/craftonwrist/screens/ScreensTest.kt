package com.craftonwrist.screens

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.craftonwrist.MainActivity
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the demo screens to PNGs under build/screens. Record with -Droborazzi.test.record=true. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w227dp-h227dp-small-round-watch-xhdpi")
open class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1500)
        compose.onRoot().captureRoboImage("build/screens/${javaClass.simpleName}/$name.png")
    }

    private fun tap(text: String) {
        runCatching { compose.onNode(hasScrollAction()).performScrollToNode(hasText(text)) }
        compose.onNodeWithText(text).performClick()
    }

    @Test fun empty() = shot("0-welcome")

    @Test fun home() {
        tap("PREVIEW DEMO")
        shot("1-home")
    }

    @Test fun section() {
        tap("PREVIEW DEMO")
        tap("DEADLINE")
        shot("2-section")
    }

    @Test fun homeSections() {
        tap("PREVIEW DEMO")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("OTHERS"))
        shot("1b-home-sections")
    }

    @Test fun checked() {
        tap("PREVIEW DEMO")
        tap("PRIORITY RN")
        compose.onNodeWithContentDescription("Complete Review today’s priorities").performClick()
        shot("2b-checked")
    }

    @Test fun all() {
        tap("PREVIEW DEMO")
        tap("All tasks")
        shot("3-all")
    }

    @Test fun task() {
        tap("PREVIEW DEMO")
        tap("LATER")
        tap("Try an editing tutorial")
        shot("4-task")
    }

    @Test fun upcoming() {
        tap("PREVIEW DEMO")
        tap("Upcoming")
        shot("6-upcoming")
    }

    @Test fun settings() {
        tap("PREVIEW DEMO")
        tap("Settings")
        shot("5-settings")
    }
}

/** The same screens on a 192 dp watch, the smallest size Wear OS supports. */
@Config(sdk = [35], qualifiers = "w192dp-h192dp-small-round-watch-xhdpi")
class SmallScreensTest : ScreensTest()
