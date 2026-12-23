package com.vpnautoinstall.app

import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vpnautoinstall.app.config.AppConfig
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AdaptiveShellTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @After fun relock() {
        compose.activityRule.scenario.onActivity {
            (it.application as VpnAutoInstallApp).container.lock.lockNow()
        }
    }

    @Test fun lockScreenIsSecureAndFitsViewport() {
        compose.activityRule.scenario.onActivity {
            assertTrue(it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        compose.onNodeWithTag("lock_unlock_button")
            .assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(hasContentDescription("Разблокировать", substring = true))
            .assert(hasContentDescription("VPN AutoInstall", substring = true))
        compose.onNodeWithText("Хранилище закрыто").assertDoesNotExist()
        compose.onNodeWithText("VPN AutoInstall").assertDoesNotExist()
        compose.onNodeWithText("Разблокировать").assertDoesNotExist()
        assertInsideRoot("lock_unlock_button", strict = true)
    }

    @Test fun adaptiveShellMatchesViewportAndNavigatesTabsOnEmulator() {
        Assume.assumeTrue("Emulator-only UI navigation test", isEmulator())
        val hardware = secureHardwareAvailable()
        var widthDp = 0
        compose.activityRule.scenario.onActivity {
            widthDp = it.resources.configuration.screenWidthDp
            (it.application as VpnAutoInstallApp).container.lock.onAuthenticationSucceeded()
        }
        compose.waitForIdle()
        val wide = widthDp >= AppConfig.Ui.NAV_RAIL_BREAKPOINT_DP
        val navigation = if (wide) "nav_rail" else "nav_bar"
        compose.onNodeWithTag(navigation).assertIsDisplayed()
        compose.onNodeWithTag(if (wide) "nav_bar" else "nav_rail").assertDoesNotExist()
        for ((id, title) in listOf("servers" to "Серверы", "vultr" to "Vultr", "settings" to "Настройки")) {
            val tab = "tab_$id"
            compose.onNodeWithTag(tab).performClick()
            compose.waitForIdle()
            compose.onNodeWithTag(tab).assertIsSelected()
            assertInsideRoot(tab)
            compose.onNode(hasText(title) and !hasAnyAncestor(hasTestTag(navigation)),
                useUnmergedTree = true).assertIsDisplayed()
            assertInsideRoot("screen_$id")
        }
        if (!hardware) {
            val failure = compose.activity.getString(R.string.vault_error)
            val retry = compose.activity.getString(R.string.retry)
            compose.waitUntil(timeoutMillis = 15_000) {
                compose.onAllNodesWithText(failure).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(failure).assertIsDisplayed()
            compose.onNodeWithText(retry).assertIsDisplayed().assertIsEnabled().assertHasClickAction()
            compose.onNodeWithText(compose.activity.getString(R.string.vault_open)).assertDoesNotExist()
            compose.onNodeWithText(compose.activity.getString(R.string.vault_counts, 0, 0)).assertDoesNotExist()
        }
    }

    private fun assertInsideRoot(tag: String, strict: Boolean = false) {
        val root = compose.onRoot().getUnclippedBoundsInRoot()
        val bounds = compose.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("$tag has no area: $bounds", bounds.right > bounds.left && bounds.bottom > bounds.top)
        val margins = listOf(bounds.left - root.left, bounds.top - root.top,
            root.right - bounds.right, root.bottom - bounds.bottom)
        assertTrue("$tag $bounds outside root $root", margins.all { if (strict) it > 0.dp else it >= 0.dp })
    }

    private fun isEmulator() = Build.HARDWARE in setOf("ranchu", "goldfish") ||
        Build.FINGERPRINT.contains("generic", ignoreCase = true) ||
        Build.MODEL.contains("Emulator", ignoreCase = true)
}
