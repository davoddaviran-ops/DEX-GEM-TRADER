package com.memecoinhunter.app.data

import org.junit.Assert.*
import org.junit.Test

class GoPlusSecurityServiceTest {

    private val address = "TestMint"

    private fun response(
        state: String = "1",
        hook: Boolean = false,
        includeHolders: Boolean = true,
        holderRowsCount: Int = 10,
        holderPercent: String = "0.01",
        holderPercentages: List<String>? = null
    ): String {
        val holderRows = if (includeHolders) {
            (holderPercentages ?: List(holderRowsCount) { holderPercent })
                .joinToString(",") { percent ->
                    """{"percent":"$percent"}"""
                }
        } else {
            ""
        }

        val hookRows = if (hook) {
            """[{"address":"ExampleHook","malicious_address":0}]"""
        } else {
            "[]"
        }

        return """
        {
          "code":1,
          "result":{
            "$address":{
              "creator":{"address":"Creator","malicious_address":0},
              "mintable":{"status":"0","authority":{"address":"Authority","malicious_address":0}},
              "freezable":{"status":"0"},
              "closable":{"status":"0"},
              "non_transferable":"0",
              "metadata_mutable":{"status":"0","metadata_upgrade_authority":{"address":"MetadataAuthority","malicious_address":0}},
              "default_account_state":"$state",
              "balance_mutable_authority":{"status":"0"},
              "default_account_state_upgradable":{"status":"0"},
              "transfer_fee":{},
              "transfer_fee_upgradable":{"status":"0"},
              "transfer_hook":$hookRows,
              "transfer_hook_upgradable":{"status":"0"},
              "holder_count":"1000",
              "holders":[$holderRows],
              "trusted_token":1
            }
          }
        }
        """.trimIndent()
    }

    @Test
    fun maliciousCreatorAddressForcesNotVerifiedStatus() {
        val flagged = response().replace(
            "\"creator\":{\"address\":\"Creator\",\"malicious_address\":0}",
            "\"creator\":{\"address\":\"Creator\",\"malicious_address\":1}"
        )
        val result = parseGoPlusAssessment(address, flagged)

        assertTrue(result.buyBlocked)
        assertTrue(result.maliciousAddressDetected)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.any { it.contains("flagged") })
    }

    @Test
    fun maliciousMintAuthorityAddressForcesNotVerifiedStatus() {
        val flagged = response().replace(
            "\"authority\":{\"address\":\"Authority\",\"malicious_address\":0}",
            "\"authority\":{\"address\":\"Authority\",\"malicious_address\":\"1\"}"
        )
        val result = parseGoPlusAssessment(address, flagged)

        assertTrue(result.buyBlocked)
        assertTrue(result.maliciousAddressDetected)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
    }

    @Test
    fun maliciousMetadataAuthorityAddressForcesNotVerifiedStatus() {
        val flagged = response().replace(
            "\"metadata_upgrade_authority\":{\"address\":\"MetadataAuthority\",\"malicious_address\":0}",
            "\"metadata_upgrade_authority\":{\"address\":\"MetadataAuthority\",\"malicious_address\":1}"
        )
        val result = parseGoPlusAssessment(address, flagged)

        assertTrue(result.buyBlocked)
        assertTrue(result.maliciousAddressDetected)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
    }

    @Test
    fun maliciousTransferHookAddressForcesNotVerifiedStatus() {
        val flagged = response(hook = true).replace(
            "\"address\":\"ExampleHook\",\"malicious_address\":0",
            "\"address\":\"ExampleHook\",\"malicious_address\":1"
        )
        val result = parseGoPlusAssessment(address, flagged)

        assertTrue(result.buyBlocked)
        assertTrue(result.maliciousAddressDetected)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
    }

    @Test
    fun maliciousFlagInPreviouslyUnlistedNestedAuthorityIsDetected() {
        val flagged = response().replace(
            "\"freezable\":{\"status\":\"0\"}",
            "\"freezable\":{\"status\":\"0\",\"authority\":{\"address\":\"FreezeAuthority\",\"malicious_address\":1}}"
        )
        val result = parseGoPlusAssessment(address, flagged)

        assertTrue(result.buyBlocked)
        assertTrue(result.maliciousAddressDetected)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
    }

    @Test
    fun convertsFractionToPercent() {
        assertEquals(24.78, parseHolderPercent("0.2478")!!, 0.0001)
    }

    @Test
    fun acceptsZeroAndOne() {
        assertEquals(0.0, parseHolderPercent("0")!!, 0.0001)
        assertEquals(100.0, parseHolderPercent("1")!!, 0.0001)
    }

    @Test
    fun rejectsInvalidOrOutOfRangeValues() {
        assertNull(parseHolderPercent(null))
        assertNull(parseHolderPercent("invalid"))
        assertNull(parseHolderPercent("-0.1"))
        assertNull(parseHolderPercent("1.1"))
    }

    @Test
    fun normalTokenRemainsBlockedAndReportsTopTen() {
        val result = parseGoPlusAssessment(address, response())

        assertTrue(result.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer fee details unavailable"))
        assertEquals(1.0, result.topHolderPercent!!, 0.0001)
        assertEquals(10.0, result.topTenHolderPercent!!, 0.0001)
    }

    @Test
    fun largestHolderIsCalculatedEvenWhenProviderRowsAreUnordered() {
        val result = parseGoPlusAssessment(
            address,
            response(holderPercentages = listOf(
                "0.01", "0.25", "0.02", "0.01", "0.01",
                "0.01", "0.01", "0.01", "0.01", "0.01"
            ))
        )

        assertEquals(25.0, result.topHolderPercent!!, 0.0001)
        assertEquals(35.0, result.topTenHolderPercent!!, 0.0001)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.any { it.contains("Top holder concentration is high") })
        assertTrue(result.buyBlocked)
    }

    @Test
    fun highTopTenConcentrationForcesNotVerifiedStatus() {
        val result = parseGoPlusAssessment(
            address,
            response(holderPercent = "0.06")
        )

        assertTrue(result.buyBlocked)
        assertEquals(60.0, result.topTenHolderPercent!!, 0.0001)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.any { it.contains("Top-ten holder concentration is high") })
    }

    @Test
    fun inconsistentHolderPercentagesAreRejected() {
        val result = parseGoPlusAssessment(
            address,
            response(holderPercent = "0.20")
        )

        assertTrue(result.buyBlocked)
        assertNull(result.topTenHolderPercent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
    }

    @Test
    fun fewerThanTenHoldersDoesNotPassPartialCheck() {
        val result = parseGoPlusAssessment(address, response(holderRowsCount = 9))

        assertTrue(result.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertNull(result.topTenHolderPercent)
    }

    @Test
    fun missingTransferHookFieldDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"transfer_hook\":[],",
            ""
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.transferHookPresent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer hook details unavailable"))
    }

    @Test
    fun diagnosticFieldsReportEmptyTransferFeeObject() {
        val result = parseGoPlusAssessment(address, response())

        assertTrue(result.diagnosticFields.contains("transfer_fee:object(empty)"))
        assertTrue(result.diagnosticFields.contains("holders:array(10)"))
    }

    @Test
    fun frozenAccountIsReportedAsCriticalRisk() {
        val result = parseGoPlusAssessment(address, response(state = "2"))

        assertTrue(result.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Default token account state is frozen"))
    }

    @Test
    fun missingUpgradeableAuthorityDataDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"transfer_hook_upgradable\":{\"status\":\"0\"},",
            ""
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer hook upgradeability unavailable"))
    }

    @Test
    fun upgradeableTransferFeeAuthorityBlocksPartialStatus() {
        val risky = response().replace(
            "\"transfer_fee_upgradable\":{\"status\":\"0\"}",
            "\"transfer_fee_upgradable\":{\"status\":\"1\"}"
        )
        val result = parseGoPlusAssessment(address, risky)

        assertTrue(result.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer fee configuration can be upgraded"))
    }

    @Test
    fun transferHookIsReportedForInspection() {
        val result = parseGoPlusAssessment(address, response(hook = true))

        assertTrue(result.buyBlocked)
        assertEquals(true, result.transferHookPresent)
        assertTrue(result.reasons.any { it.contains("Transfer hook present") })
    }

    @Test
    fun missingHolderDataDoesNotPassInitialCheck() {
        val result = parseGoPlusAssessment(
            address,
            response(includeHolders = false)
        )

        assertTrue(result.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertNull(result.topTenHolderPercent)
        assertTrue(result.reasons.contains("Holder distribution unavailable"))
    }

    @Test
    fun repeatedRequestUsesCache() {
        var requestCount = 0
        val service = GoPlusSecurityService(responseProvider = { token ->
            requestCount++
            responseForCacheTest(token)
        })

        val first = service.fetchAssessment("123456789ABCDEFGHJKLMNPQRSTUVWXYZ")
        val second = service.fetchAssessment("123456789ABCDEFGHJKLMNPQRSTUVWXYZ")

        assertEquals(1, requestCount)
        assertEquals(first.status, second.status)
        assertTrue(first.buyBlocked)
    }


    @Test
    fun malformedJsonIsRejected() {
        try {
            parseGoPlusAssessment(address, """{"code":1,"result":""")
            fail("Malformed JSON must not produce an assessment")
        } catch (_: org.json.JSONException) {
            // Expected: malformed provider data is not a valid assessment.
        }
    }

    @Test
    fun unsuccessfulApiCodeIsRejected() {
        try {
            parseGoPlusAssessment(address, """{"code":0,"result":{}}""")
            fail("Unsuccessful API response must be rejected")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("not successful"))
        }
    }

    @Test
    fun missingTokenDataIsRejected() {
        try {
            parseGoPlusAssessment(address, """{"code":1,"result":{}}""")
            fail("Missing token data must be rejected")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("missing"))
        }
    }

    @Test
    fun failedProviderResponseIsNotCached() {
        var requestCount = 0
        val validAddress = "123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        val service = GoPlusSecurityService(responseProvider = {
            requestCount++
            if (requestCount == 1) {
                throw IllegalStateException("simulated network timeout")
            }
            responseForCacheTest("123456789ABCDEFGHJKLMNPQRSTUVWXYZ")
        })

        try {
            service.fetchAssessment(validAddress)
            fail("First request should fail")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("timeout"))
        }

        val second = service.fetchAssessment(validAddress)
        assertEquals(2, requestCount)
        assertTrue(second.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", second.status)
    }

    @Test
    fun emptyProviderResponseIsNotCached() {
        var requestCount = 0
        val validAddress = "123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        val service = GoPlusSecurityService(responseProvider = {
            requestCount++
            ""
        })

        repeat(2) {
            try {
                service.fetchAssessment(validAddress)
                fail("Empty provider response must be rejected")
            } catch (_: org.json.JSONException) {
                // Empty provider data must fail closed and remain uncached.
            }
        }

        assertEquals(2, requestCount)
    }

    @Test
    fun malformedProviderResponseIsNotCached() {
        var requestCount = 0
        val validAddress = "123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        val service = GoPlusSecurityService(responseProvider = {
            requestCount++
            """{"code":1,"result":"""
        })

        repeat(2) {
            try {
                service.fetchAssessment(validAddress)
                fail("Malformed provider response must be rejected")
            } catch (_: org.json.JSONException) {
                // Malformed provider data must fail closed and remain uncached.
            }
        }

        assertEquals(2, requestCount)
    }

    @Test
    fun missingTransferFeeFieldDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"transfer_fee\":{},",
            ""
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.transferFeePresent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer fee details unavailable"))
    }

    @Test
    fun malformedTransferHookShapeDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"transfer_hook\":[],",
            "\"transfer_hook\":\"unknown\","
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.transferHookPresent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer hook details unavailable"))
    }

    @Test
    fun malformedTransferFeeArrayDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"transfer_fee\":{},",
            "\"transfer_fee\":[],"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.transferFeePresent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer fee details unavailable"))
    }

    @Test
    fun malformedTransferFeeStringDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"transfer_fee\":{},",
            "\"transfer_fee\":\"unknown\","
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.transferFeePresent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer fee details unavailable"))
    }

    @Test
    fun malformedMintAuthorityShapeDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"mintable\":{\"status\":\"0\",\"authority\":{\"address\":\"Authority\",\"malicious_address\":0}}",
            "\"mintable\":\"0\""
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.mintable)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Mint status unavailable"))
    }

    @Test
    fun malformedHolderPercentageDoesNotPassPartialCheck() {
        val incomplete = response().replaceFirst(
            "\"percent\":\"0.01\"",
            "\"percent\":\"invalid\""
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.topHolderPercent)
        assertNull(result.topTenHolderPercent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Top-ten holder concentration unavailable"))
    }

    @Test
    fun zeroHolderCountDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"holder_count\":\"1000\"",
            "\"holder_count\":\"0\""
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertEquals(0L, result.holderCount)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Valid holder count unavailable"))
    }

    @Test
    fun nonEmptyTransferFeeObjectRemainsBlockedForInspection() {
        val responseWithFee = response().replace(
            "\"transfer_fee\":{}",
            "\"transfer_fee\":{\"unknown\":\"1\"}"
        )
        val result = parseGoPlusAssessment(address, responseWithFee)

        assertTrue(result.buyBlocked)
        assertEquals(true, result.transferFeePresent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer fee configuration reported — inspect details"))
    }


    @Test
    fun numericNonTransferableFlagIsRejectedAsMalformed() {
        val incomplete = response().replace(
            "\"non_transferable\":\"0\"",
            "\"non_transferable\":0"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.nonTransferable)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer status unavailable"))
    }

    @Test
    fun numericDefaultAccountStateIsRejectedAsMalformed() {
        val incomplete = response().replace(
            "\"default_account_state\":\"1\"",
            "\"default_account_state\":1"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.defaultAccountState)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Default account state unavailable"))
    }

    @Test
    fun numericAuthorityStatusIsRejectedAsMalformed() {
        val incomplete = response().replace(
            "\"mintable\":{\"status\":\"0\",\"authority\":{\"address\":\"Authority\",\"malicious_address\":0}}",
            "\"mintable\":{\"status\":0}"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.mintable)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Mint status unavailable"))
    }


    @Test
    fun numericHolderCountIsRejectedAsMalformed() {
        val incomplete = response().replace(
            "\"holder_count\":\"1000\"",
            "\"holder_count\":1000"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.holderCount)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Valid holder count unavailable"))
    }

    @Test
    fun numericHolderPercentageIsRejectedAsMalformed() {
        val incomplete = response().replaceFirst(
            "\"percent\":\"0.01\"",
            "\"percent\":0.01"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.topHolderPercent)
        assertNull(result.topTenHolderPercent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Top-ten holder concentration unavailable"))
    }

    private fun responseForCacheTest(token: String): String {
        val holders = (1..10).joinToString(",") { """{"percent":"0.01"}""" }
        return """
        {
          "code":1,
          "result":{
            "$token":{
              "mintable":{"status":"0"},
              "freezable":{"status":"0"},
              "closable":{"status":"0"},
              "non_transferable":"0",
              "metadata_mutable":{"status":"0"},
              "default_account_state":"1",
              "balance_mutable_authority":{"status":"0"},
              "default_account_state_upgradable":{"status":"0"},
              "transfer_fee":{},
              "transfer_fee_upgradable":{"status":"0"},
              "transfer_hook_upgradable":{"status":"0"},
              "holder_count":"1000",
              "holders":[$holders]
            }
          }
        }
        """.trimIndent()
    }

    @Test
    fun missingMintAuthorityStatusDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"mintable\":{\"status\":\"0\",\"authority\":{\"address\":\"Authority\",\"malicious_address\":0}}",
            "\"mintable\":{}"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.mintable)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Mint status unavailable"))
    }

    @Test
    fun malformedNonTransferableShapeDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"non_transferable\":\"0\"",
            "\"non_transferable\":{}"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.nonTransferable)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Transfer status unavailable"))
    }

    @Test
    fun malformedDefaultAccountStateDoesNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"default_account_state\":\"1\"",
            "\"default_account_state\":{}"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.defaultAccountState)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Default account state unavailable"))
    }

    @Test
    fun malformedHolderRowsDoNotPassPartialCheck() {
        val incomplete = response().replace(
            "\"holders\":[",
            "\"holders\":{\"unexpected\":["
        ).replace(
            "\"trusted_token\":1",
            "\"trusted_token\":1}"
        )
        val result = parseGoPlusAssessment(address, incomplete)

        assertTrue(result.buyBlocked)
        assertNull(result.topHolderPercent)
        assertNull(result.topTenHolderPercent)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
        assertTrue(result.reasons.contains("Top-ten holder concentration unavailable"))
    }


    @Test
    fun malformedApiCodeTypesAreRejected() {
        for (code in listOf("true", "{}", "[]", "\"1\"")) {
            try {
                parseGoPlusAssessment(address, """{"code":$code,"result":{}}""")
                fail("Malformed API code must be rejected: $code")
            } catch (e: IllegalStateException) {
                assertTrue(e.message!!.contains("not successful"))
            }
        }
    }

    @Test
    fun trustedTokenAcceptsOnlyZeroOrOneIntegerValues() {
        val valid = parseGoPlusAssessment(address, response())
        assertEquals(1, valid.trustedToken)

        for (raw in listOf("true", "{}", "[]", "\"1\"", "2", "-1", "1.5")) {
            val malformed = response().replace("\"trusted_token\":1", "\"trusted_token\":$raw")
            val result = parseGoPlusAssessment(address, malformed)
            assertNull(result.trustedToken)
            assertTrue(result.buyBlocked)
        }
    }

    @Test
    fun maliciousFlagNestedInsideArrayIsDetected() {
        val flagged = response().replace(
            "\\"transfer_hook\\":[],",
            "\\"transfer_hook\\":[{\\"metadata\\":[{\\"malicious_address\\":\\"1\\"}]}],"
        )
        val result = parseGoPlusAssessment(address, flagged)

        assertTrue(result.buyBlocked)
        assertTrue(result.maliciousAddressDetected)
        assertEquals("NOT VERIFIED — BLOCK BUY", result.status)
    }

    @Test
    fun onlyExplicitOneFlagsAreTreatedAsMalicious() {
        for (raw in listOf("\\"0\\"", "\\"2\\"", "0", "2", "true", "false", "null", "\\"true\\"")) {
            val candidate = response().replace(
                "\\"creator\\":{\\"address\\":\\"Creator\\",\\"malicious_address\\":0}",
                "\\"creator\\":{\\"address\\":\\"Creator\\",\\"malicious_address\\":$raw}"
            )
            val result = parseGoPlusAssessment(address, candidate)
            assertFalse("Unexpected malicious flag interpretation for $raw", result.maliciousAddressDetected)
            assertTrue(result.buyBlocked)
        }
    }

}
