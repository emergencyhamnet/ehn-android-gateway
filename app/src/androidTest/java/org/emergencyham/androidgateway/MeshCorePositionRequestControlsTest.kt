package org.emergencyham.androidgateway

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeshCorePositionRequestControlsTest {
    @get:Rule val compose = createComposeRule()
    private val dao = GatewayDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext).gatewayDao()
    private val contactId = "poll-ui-${System.nanoTime()}"

    @After
    fun cleanup() {
        runBlocking { dao.getContact(contactId)?.let { dao.deleteContact(it) } }
    }

    @Test
    fun pollingIsOffInitiallyAndIntervalCanBeSelected() {
        compose.setContent {
            var enabled by androidx.compose.runtime.remember { mutableStateOf(false) }
            var interval by androidx.compose.runtime.remember { mutableIntStateOf(10) }
            MeshCorePositionRequestControls(enabled, true, interval, null, { enabled = it }, { interval = it })
        }
        compose.onNodeWithContentDescription("Enable position requests").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("10 minutes").performClick()
        compose.onNodeWithText("30 minutes").performClick()
        compose.onNodeWithText("30 minutes").assertExists()
    }

    @Test
    fun contactEditorSavesEnabledPollingAndSelectedInterval() = runBlocking {
        val contact = Contact(
            id = contactId, displayName = "Poll UI", ehnHandle = contactId,
            meshCorePublicKey = "ab".repeat(32), verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val saved = requireNotNull(dao.getContact(contactId))
        compose.setContent {
            ContactEditor(
                saved, {}, { dao.insertContact(it) }, { dao.updateContactWithPositionPolicy(it) },
                { dao.deleteContact(it) }, {}, "MESHCORE",
            )
        }
        compose.onNodeWithContentDescription("Enable position requests").performScrollTo().assertIsOff().performClick()
        compose.onNodeWithText("10 minutes").performScrollTo().performClick()
        compose.onNodeWithText("30 minutes").performClick()
        compose.onNodeWithText("Save changes").performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { dao.getContact(contactId)?.meshCorePollingEnabled == true } }
        val updated = requireNotNull(dao.getContact(contactId))
        assertTrue(updated.meshCoreRequestsEnabled)
        assertEquals(30, updated.meshCorePollingIntervalMinutes)
    }
}
