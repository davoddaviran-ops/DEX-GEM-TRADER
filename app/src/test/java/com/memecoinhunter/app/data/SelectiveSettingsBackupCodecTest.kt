package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class SelectiveSettingsBackupCodecTest {

    private val valid = SelectiveSettingsBackup(
        watchlistTokens = setOf(
            "So11111111111111111111111111111111111111112",
            "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        ),
        sortOrder = "SCORE",
        minScore = 60,
        minLiquidity = 10_000.0,
        minVolume = null,
        maxAgeHours = 72.0,
        watchlistOnly = true,
        watchlistAlertsOnly = false,
        enabledAlertTypes = setOf("VOLUME_SURGE", "SCORE_CHANGE")
    )

    @Test
    fun roundTripsOnlyAllowlistedSettings() {
        assertEquals(valid, SelectiveSettingsBackupCodec.decode(
            SelectiveSettingsBackupCodec.encode(valid)
        ))
    }

    @Test
    fun rejectsUnsupportedVersionAndUnexpectedFields() {
        val json = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
            .put("schema_version", 99).toString()
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(json)
        }
        val extra = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
            .put("phantom_public_address", "must-not-be-here").toString()
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(extra)
        }
    }

    @Test
    fun rejectsInvalidOrDuplicateAddressesAndUnknownAlerts() {
        val invalidAddress = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
            .put("watchlist_tokens", org.json.JSONArray().put("not-a-solana-address"))
            .toString()
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(invalidAddress)
        }

        val duplicate = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
            .put("watchlist_tokens", org.json.JSONArray()
                .put("So11111111111111111111111111111111111111112")
                .put("So11111111111111111111111111111111111111112"))
            .toString()
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(duplicate)
        }

        val unknownAlert = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
        val alertSettings = unknownAlert.getJSONObject("alert_settings")
        alertSettings.put("enabled_alert_types", org.json.JSONArray().put("WALLET_SECRET"))
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(unknownAlert.toString())
        }
    }

    @Test
    fun rejectsNonStringWatchlistEntriesEvenWhenTheirDigitsLookLikeBase58() {
        val json = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
            .put("watchlist_tokens", org.json.JSONArray().put(1111111111111111111L))
            .toString()
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(json)
        }
    }

    @Test
    fun rejectsOutOfRangeFiltersAndOversizedInput() {
        val json = JSONObject(SelectiveSettingsBackupCodec.encode(valid))
        json.getJSONObject("market_filters").put("min_score", 999)
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(json.toString())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SelectiveSettingsBackupCodec.decode(" ".repeat(
                SelectiveSettingsBackupCodec.MAX_FILE_BYTES + 1
            ))
        }
    }

    @Test
    fun nullableFiltersAndEmptyCollectionsAreSupported() {
        val empty = valid.copy(
            watchlistTokens = emptySet(),
            minScore = null,
            minLiquidity = null,
            minVolume = null,
            maxAgeHours = null,
            enabledAlertTypes = emptySet()
        )
        assertEquals(empty, SelectiveSettingsBackupCodec.decode(
            SelectiveSettingsBackupCodec.encode(empty)
        ))
        assertTrue(SelectiveSettingsBackupCodec.decode(
            SelectiveSettingsBackupCodec.encode(empty)
        ).watchlistOnly)
    }
}
