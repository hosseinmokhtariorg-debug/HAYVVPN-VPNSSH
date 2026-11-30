package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun readAppNameFromContext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("HAYV VPN", appName)
    }

    @Test
    fun bottomNavigationSwitchesBetweenHomeServersAndSettings() {
        composeRule.onNodeWithTag("power_orb_button").assertIsDisplayed()
        composeRule.onNodeWithTag("top_status_pill").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_servers").performClick()
        composeRule.onNodeWithTag("servers_search_input").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("switch_kill_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("lang_en_button").performClick()

        composeRule.onNodeWithTag("nav_home").performClick()
        composeRule.onNodeWithTag("home_connection_status_text").assertIsDisplayed()
    }
}
