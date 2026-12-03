/*
 * CallVault: FOSS call recording, self-contained over embedded ADB
 *  Copyright (C) 2026-present The CallVault Authors
 *  This software is licensed under the GNU General Public License v3 or later, with additional terms as permitted under Section 7.
 *  This software is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */

package com.baba.callvault.data

import com.baba.callvault.system.storage.DialSocketProtocol
import com.baba.callvault.system.storage.WacrmApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Domain migration: WhatsApp Max (`https://whatsappmax.in`) → Leadfix
 * (`https://leadfix.in`). Pins the single production default, the legacy
 * hostname classifier, and the end-to-end derivation of HTTPS API bases and
 * the public `wss://…/ws/dial` URL from the migrated value.
 */
class CrmDomainMigrationTest {

    @Test
    fun `production base url is leadfix`() {
        assertEquals("https://leadfix.in", AppPreferences.CRM_PRODUCTION_BASE_URL)
        assertEquals(
            AppPreferences.CRM_PRODUCTION_BASE_URL,
            AppPreferences.DefaultsValue.WACRM_URL,
        )
    }

    @Test
    fun `legacy host is detected regardless of casing slash or path`() {
        assertTrue(AppPreferences.isLegacyCrmUrl("https://whatsappmax.in"))
        assertTrue(AppPreferences.isLegacyCrmUrl("  https://whatsappmax.in/  "))
        assertTrue(AppPreferences.isLegacyCrmUrl("HTTPS://WHATSAPPMAX.IN"))
        assertTrue(AppPreferences.isLegacyCrmUrl("https://whatsappmax.in/api/v1/recordings"))
        assertFalse(AppPreferences.isLegacyCrmUrl("https://leadfix.in"))
        assertFalse(AppPreferences.isLegacyCrmUrl("https://custom.example.com"))
        assertFalse(AppPreferences.isLegacyCrmUrl(null))
        assertFalse(AppPreferences.isLegacyCrmUrl(""))
        assertFalse(AppPreferences.isLegacyCrmUrl("not a url"))
    }

    @Test
    fun `only legacy urls migrate and custom hosts are left alone`() {
        assertEquals(
            "https://leadfix.in",
            AppPreferences.migratedCrmUrl("https://whatsappmax.in"),
        )
        assertEquals(
            "https://leadfix.in",
            AppPreferences.migratedCrmUrl("https://whatsappmax.in/"),
        )
        assertNull(AppPreferences.migratedCrmUrl("https://leadfix.in"))
        assertNull(AppPreferences.migratedCrmUrl("https://custom.example.com"))
        assertNull(AppPreferences.migratedCrmUrl(null))
    }

    @Test
    fun `migrated base normalizes and builds production endpoints`() {
        val base = WacrmApi.normalizeBaseUrl(
            AppPreferences.migratedCrmUrl("https://whatsappmax.in"),
        )
        assertEquals("https://leadfix.in", base)
        assertEquals(
            "https://leadfix.in/api/v1/recordings",
            "$base/api/v1/recordings",
        )
        assertEquals(
            "https://leadfix.in/api/v1/call-events",
            "$base/api/v1/call-events",
        )
        assertEquals(
            "wss://leadfix.in/ws/dial?device_id=abc-123",
            DialSocketProtocol.webSocketUrl(base, "abc-123"),
        )
    }
}
