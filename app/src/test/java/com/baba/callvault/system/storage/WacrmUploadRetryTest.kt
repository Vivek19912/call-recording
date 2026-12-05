/*
 * CallVault: FOSS call recording, self-contained over embedded ADB
 *  Copyright (C) 2026-present The CallVault Authors
 *  This software is licensed under the GNU General Public License v3 or later, with additional terms as permitted under Section 7.
 *  This software is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 */

package com.baba.callvault.system.storage

import com.baba.callvault.data.recordings.CallType
import com.baba.callvault.data.recordings.RecordingDirection
import com.baba.callvault.data.recordings.db.RecordingEntry
import com.baba.callvault.data.recordings.db.WacrmUploadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Manual upload retry for terminally failed recordings.
 *
 * Pure re-derivation tests only: given a catalog row + filename, the retry must rebuild the
 * exact upload the finalize path would have queued — same MIME, direction, call type and
 * duration — attaching the phone number only when the filename token is digits-only, and
 * never inventing metadata. (Contact labels in these fixtures are invented, matching the
 * existing test fixtures' convention — never real subscriber data.)
 */
class WacrmUploadRetryTest {

    // -------- phone evidence: digits only, never a label --------

    @Test
    fun `digits-only filename tokens are kept as phone evidence`() {
        assertEquals("+919876543210", WacrmUploads.phoneEvidenceOrNull("+919876543210"))
        assertEquals("919876543210", WacrmUploads.phoneEvidenceOrNull("919876543210"))
        assertEquals("98765 43210", WacrmUploads.phoneEvidenceOrNull("98765 43210"))
    }

    @Test
    fun `contact labels and junk are never sent as phone numbers`() {
        assertNull(WacrmUploads.phoneEvidenceOrNull("Akash Bhai"))
        assertNull(WacrmUploads.phoneEvidenceOrNull("+91 ABC DEF"))
        assertNull(WacrmUploads.phoneEvidenceOrNull(""))
        assertNull(WacrmUploads.phoneEvidenceOrNull(null))
        assertNull(WacrmUploads.phoneEvidenceOrNull("123"))
        assertNull(WacrmUploads.phoneEvidenceOrNull("1".repeat(70)))
    }

    // -------- direction mapping --------

    @Test
    fun `carrier directions map to the server wire values`() {
        assertEquals("in", WacrmUploads.retryDirection(RecordingDirection.INCOMING))
        assertEquals("out", WacrmUploads.retryDirection(RecordingDirection.OUTGOING))
        assertNull(WacrmUploads.retryDirection(null))
    }

    // -------- row re-derivation --------

    private fun entry(
        displayName: String,
        callType: String? = CallType.PHONE.wireValue,
        size: Long? = 10770087L,
    ) = RecordingEntry(
        displayName = displayName,
        localUri = "content://media/external/audio/media/1",
        localSizeBytes = size,
        lastModified = 1700000000000L,
        durationSeconds = 2494L,
        wacrmUploadState = WacrmUploadState.FAILED,
        wacrmCallType = callType,
    )

    @Test
    fun `carrier row rebuilds the finalize-time upload`() {
        val rebuilt = WacrmUploads.rebuildRetry(
            "20261205_143832.123+0530_out_+919876543210.ogg",
            entry("20261205_143832.123+0530_out_+919876543210.ogg"),
        )!!
        assertEquals("audio/ogg", rebuilt.mime)
        assertEquals("out", rebuilt.direction)
        assertEquals(CallType.PHONE, rebuilt.callType)
        assertEquals("+919876543210", rebuilt.phoneNumber)
        assertEquals(10770087L, rebuilt.sizeBytes)
    }

    @Test
    fun `contact label uploads direction only, number omitted`() {
        val name = "20261205_143832.123+0530_out_Akash Bhai.ogg"
        val rebuilt = WacrmUploads.rebuildRetry(name, entry(name))!!
        assertEquals("out", rebuilt.direction)
        assertNull(rebuilt.phoneNumber)
        assertEquals(CallType.PHONE, rebuilt.callType)
    }

    @Test
    fun `voip row uploads without direction`() {
        val name = "20261205_155123.417+0530_voip-WhatsApp.ogg"
        val rebuilt = WacrmUploads.rebuildRetry(
            name,
            entry(name, callType = CallType.WHATSAPP.wireValue),
        )!!
        assertNull(rebuilt.direction)
        assertNull(rebuilt.phoneNumber)
        assertEquals(CallType.WHATSAPP, rebuilt.callType)
    }

    @Test
    fun `unknown container cannot be rebuilt`() {
        assertNull(
            WacrmUploads.rebuildRetry("call.bin", entry("call.bin"))
        )
    }

    @Test
    fun `unparseable name still rebuilds with stored duration`() {
        val rebuilt = WacrmUploads.rebuildRetry("random.ogg", entry("random.ogg"))!!
        assertEquals("audio/ogg", rebuilt.mime)
        assertNull(rebuilt.direction)
        assertNull(rebuilt.phoneNumber)
    }
}
