package org.emergencyham.androidgateway

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProximityRulesScreenTest {
    @get:Rule val compose = createComposeRule()
    private val dao = GatewayDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext).gatewayDao()
    private val name = "UI test ${System.nanoTime()}"

    @After
    fun cleanup() = runBlocking {
        dao.getProximityRules(null).filter { it.name == name }.forEach { dao.deleteProximityRule(it.id) }
    }

    @Test
    fun automaticEntryIsOptInAndPreservedWhenEditing() {
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) { ProximityRulesScreen(null) }
        }
        compose.onNodeWithText("Location messages").assertExists()
        compose.onNodeWithText("Add location rule").performClick()
        compose.onNodeWithContentDescription("Enable location messages").assertIsOff()
        compose.onNodeWithContentDescription("Send entering message").performScrollTo().assertIsOff()
        compose.onNodeWithContentDescription("Send leaving message").performScrollTo().assertIsOff()
        compose.onNodeWithText("Rule or location name").performScrollTo().performTextInput(name)
        compose.onNodeWithText("Latitude, or latitude, longitude").performScrollTo().performTextInput("40, -74")
        compose.onNodeWithText("Entering message (optional)").performScrollTo().performTextInput("@test Arrived")
        compose.onNodeWithText("Maximum position age in seconds (10–86400)").performScrollTo().performTextReplacement("86400")
        compose.onNodeWithContentDescription("Enable location messages").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Send entering message").performScrollTo().performClick()
        compose.onNodeWithText("Save rule").performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { dao.getProximityRules(null).any { it.name == name } } }
        assertEquals(86_400, runBlocking { dao.getProximityRules(null).single { it.name == name }.maxAgeSeconds })
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Enable location messages").performScrollTo().assertIsOn()
        compose.onNodeWithContentDescription("Send entering message").performScrollTo().assertIsOn()
        compose.onNodeWithContentDescription("Send leaving message").performScrollTo().assertIsOff()
    }
}
