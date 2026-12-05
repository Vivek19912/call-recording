/*
 * CallVault: FOSS call recording, self-contained over embedded ADB
 *  Copyright (C) 2026-present The CallVault Authors
 *  This software is licensed under the GNU General Public License v3 or later, with additional terms as permitted under Section 7.
 *  The full license text is available in the LICENSE file at the root of this project.
 *  This software is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */

package com.baba.callvault.system.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2B upload metadata: carrier recordings carry the CallLog number + direction for
 * server-side contact matching; anything else uploads exactly like Phase 1.
 *
 * Pure function tests only — the worker's network/retry behavior is covered by design review
 * and device testing, not by JVM fakes of ContentResolver.
 */
class WacrmUploadWorkerTest {

    @Test
    fun `carrier metadata includes phone number and direction`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "20260101_120000.000+0000_out_Mum.ogg",
            recordedAtMillis = 1700000000000L,
            durationSeconds = 35L,
            phoneNumber = "+91916394642516",
            direction = WacrmUploadWorker.DIRECTION_OUT,
        )
        assertEquals("+91916394642516", fields["phone_number"])
        assertEquals("out", fields["direction"])
        assertEquals("20260101_120000.000+0000_out_Mum.ogg", fields["file_name"])
        assertEquals("35", fields["duration_seconds"])
        assertTrue(fields["recorded_at"]?.startsWith("2023-") ?: false)
    }

    @Test
    fun `incoming direction maps to in`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "call.ogg",
            recordedAtMillis = -1L,
            durationSeconds = null,
            phoneNumber = "+91111",
            direction = WacrmUploadWorker.DIRECTION_IN,
        )
        assertEquals("in", fields["direction"])
    }

    @Test
    fun `missing number and direction upload like phase 1`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "call.ogg",
            recordedAtMillis = -1L,
            durationSeconds = null,
            phoneNumber = null,
            direction = null,
        )
        assertFalse(fields.containsKey("phone_number"))
        assertFalse(fields.containsKey("direction"))
        assertFalse(fields.containsKey("recorded_at"))
        assertFalse(fields.containsKey("duration_seconds"))
        // The pre-existing fields are untouched.
        assertEquals("call.ogg", fields["file_name"])
    }

    @Test
    fun `blank number and unknown direction are dropped never sent`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "call.ogg",
            recordedAtMillis = 1700000000000L,
            durationSeconds = 10L,
            phoneNumber = "   ",
            direction = "missed",
        )
        assertFalse(fields.containsKey("phone_number"))
        assertFalse(fields.containsKey("direction"))
    }

    @Test
    fun `phone sends call_type phone`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "20260101_120000.000+0000_out_Mum.ogg",
            recordedAtMillis = 1700000000000L,
            durationSeconds = 35L,
            phoneNumber = "+91916394642516",
            direction = WacrmUploadWorker.DIRECTION_OUT,
            callType = "phone",
        )
        assertEquals("phone", fields["call_type"])
    }

    @Test
    fun `whatsapp sends call_type whatsapp`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "20260101_120000.000+0000_voip-WhatsApp.ogg",
            recordedAtMillis = 1700000000000L,
            durationSeconds = 35L,
            phoneNumber = null,
            direction = null,
            callType = "whatsapp",
        )
        assertEquals("whatsapp", fields["call_type"])
        // No number/direction invented for app calls.
        assertFalse(fields.containsKey("phone_number"))
        assertFalse(fields.containsKey("direction"))
    }

    @Test
    fun `whatsapp business sends call_type whatsapp_business`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "call.ogg",
            recordedAtMillis = 1700000000000L,
            durationSeconds = 10L,
            phoneNumber = null,
            direction = null,
            callType = "whatsapp_business",
        )
        assertEquals("whatsapp_business", fields["call_type"])
    }

    @Test
    fun `null call type sends no fake value`() {
        val fields = WacrmUploadWorker.uploadFields(
            displayName = "call.ogg",
            recordedAtMillis = 1700000000000L,
            durationSeconds = 10L,
            phoneNumber = "+91111",
            direction = WacrmUploadWorker.DIRECTION_OUT,
            callType = null,
        )
        assertFalse(fields.containsKey("call_type"))
        // Phone + direction behavior from Phase 2B is unchanged.
        assertEquals("+91111", fields["phone_number"])
        assertEquals("out", fields["direction"])
    }

    @Test
    fun `unknown call type strings are dropped never sent`() {
        for (fake in listOf("voip", "unknown", "other", "telegram", "signal", "")) {
            val fields = WacrmUploadWorker.uploadFields(
                displayName = "call.ogg",
                recordedAtMillis = 1700000000000L,
                durationSeconds = 10L,
                phoneNumber = null,
                direction = null,
                callType = fake,
            )
            assertFalse("call_type for '$fake'", fields.containsKey("call_type"))
        }
    }

    @Test
    fun `malformed multipart 400 is transport shaped and retries`() {
        // The exact production body that lost the 41:34 recording: unparseable framing.
        assertTrue(
            WacrmUploadWorker.isMalformedMultipart400(
                400,
                """{"error":{"code":"bad_request","message":"Request body must be multipart/form-data"}}"""
            )
        )
    }

    @Test
    fun `validation 400s stay terminal and never match the transport shape`() {
        val validationBodies = listOf(
            """{"error":{"code":"bad_request","message":"Empty audio file."}}""",
            """{"error":{"code":"bad_request","message":"'duration_seconds' must be a non-negative integer."}}""",
            """{"error":{"code":"bad_request","message":"Audio file is too large (10 MB). Maximum is 100 MB."}}""",
            """{"error":{"code":"bad_request","message":"'contact_id' does not belong to this account"}}""",
        )
        for (body in validationBodies) {
            assertFalse("should stay terminal: $body", WacrmUploadWorker.isMalformedMultipart400(400, body))
        }
        // Wrong status, or no body at all, is never the transport shape either.
        assertFalse(WacrmUploadWorker.isMalformedMultipart400(201, """{"data":{}}"""))
        assertFalse(WacrmUploadWorker.isMalformedMultipart400(500, "Request body must be multipart/form-data"))
        assertFalse(WacrmUploadWorker.isMalformedMultipart400(400, null))
        assertFalse(WacrmUploadWorker.isMalformedMultipart400(400, ""))
    }

    @Test
    fun `short log handle keeps the timestamp prefix only`() {
        assertEquals("20261205", WacrmUploadWorker.shortName("20261205_143832.123+0530_out_Mum.ogg"))
        assertEquals("abc", WacrmUploadWorker.shortName("abc"))
    }

    @Test
    fun `recording post statuses bucket with 503 as transient retry`() {
        assertEquals(
            WacrmUploadWorker.PostDisposition.SUCCESS,
            WacrmUploadWorker.classifyPostStatus(201),
        )
        assertEquals(
            WacrmUploadWorker.PostDisposition.AUTH,
            WacrmUploadWorker.classifyPostStatus(401),
        )
        // 4xx (auth aside) is terminal — retrying cannot help. Unchanged.
        for (code in listOf(400, 403, 404, 409, 413, 418, 422)) {
            assertEquals("HTTP $code", WacrmUploadWorker.PostDisposition.TERMINAL, WacrmUploadWorker.classifyPostStatus(code))
        }
        // 5xx — including 503 registry outage — and anything
        // unexpected is transient: retry while the budget lasts, never
        // terminal FAILED due to auth and never a wipe. Recordings
        // stay untouched regardless.
        for (code in listOf(500, 502, 503, 504, 302)) {
            assertEquals("HTTP $code", WacrmUploadWorker.PostDisposition.RETRY, WacrmUploadWorker.classifyPostStatus(code))
        }
    }
}
