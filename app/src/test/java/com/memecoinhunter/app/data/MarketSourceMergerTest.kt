package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketSourceMergerTest {
    private fun pool(
        address: String,
        network: String = "solana",
        name: String = address
    ) = DexPool(
        address = address,
        tokenAddress = "token-$address",
        name = name,
        symbol = "TKN",
        network = network,
        dex = "test-dex",
        priceUsd = 1.0,
        liquidityUsd = 10_000.0,
        volume1hUsd = 2_000.0,
        buyers1h = 10,
        sellers1h = 5,
        uniqueTraders1h = null,
        priceChange1h = 2.0,
        createdAt = "2026-12-05T00:00:00Z"
    )

    @Test
    fun keepsFirstProviderRecordWhenAddressesOverlap() {
        val preferred = pool("same-pool", name = "Gecko record")
        val duplicate = pool("same-pool", name = "DEX record")
        val result = MarketSourceMerger.merge(
            listOf(
                MarketSourceBatch("GeckoTerminal", listOf(preferred)),
                MarketSourceBatch("DEX Screener", listOf(duplicate))
            )
        )
        assertEquals(listOf(preferred), result.pools)
        assertEquals(listOf("GeckoTerminal", "DEX Screener"), result.successfulSources)
        assertEquals(emptyList<String>(), result.failedSources)
        assertEquals(1, result.sourcePoolCounts["GeckoTerminal"])
        assertEquals(1, result.sourcePoolCounts["DEX Screener"])
    }

    @Test
    fun retainsHealthyProviderPoolsWhenAnotherProviderFails() {
        val healthyPool = pool("healthy-pool")
        val result = MarketSourceMerger.merge(
            listOf(
                MarketSourceBatch("GeckoTerminal", emptyList(), "HTTP 503"),
                MarketSourceBatch("DEX Screener", listOf(healthyPool))
            )
        )
        assertEquals(listOf(healthyPool), result.pools)
        assertEquals(listOf("DEX Screener"), result.successfulSources)
        assertEquals(listOf("GeckoTerminal: HTTP 503"), result.failedSources)
        assertEquals(0, result.sourcePoolCounts["GeckoTerminal"])
        assertEquals(1, result.sourcePoolCounts["DEX Screener"])
    }

    @Test
    fun preservesSameAddressOnDifferentNetworks() {
        val solana = pool("same-address", network = "solana")
        val ethereum = pool("same-address", network = "ethereum")
        val result = MarketSourceMerger.merge(
            listOf(MarketSourceBatch("provider", listOf(solana, ethereum)))
        )
        assertEquals(listOf(solana, ethereum), result.pools)
    }

    @Test
    fun reportsAllProvidersFailedWithoutFabricatingPools() {
        val result = MarketSourceMerger.merge(
            listOf(
                MarketSourceBatch("GeckoTerminal", emptyList(), "timeout"),
                MarketSourceBatch("DEX Screener", emptyList(), "HTTP 429")
            )
        )
        assertTrue(result.pools.isEmpty())
        assertTrue(result.successfulSources.isEmpty())
        assertEquals(
            listOf("GeckoTerminal: timeout", "DEX Screener: HTTP 429"),
            result.failedSources
        )
    }

    @Test
    fun treatsSuccessfulEmptyResponseAsSuccessfulSource() {
        val result = MarketSourceMerger.merge(
            listOf(MarketSourceBatch("GeckoTerminal", emptyList()))
        )
        assertTrue(result.pools.isEmpty())
        assertEquals(listOf("GeckoTerminal"), result.successfulSources)
        assertEquals(0, result.sourcePoolCounts["GeckoTerminal"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateProviderNames() {
        MarketSourceMerger.merge(
            listOf(
                MarketSourceBatch("same", emptyList()),
                MarketSourceBatch("same", emptyList())
            )
        )
    }
    @Test
    fun failureDetailsRemoveControlCharactersAndAreLengthLimited() {
        val noisyFailure = "line1\r\nline2\t" + "x".repeat(300)
        val result = MarketSourceMerger.merge(
            listOf(MarketSourceBatch("Source", emptyList(), noisyFailure))
        )

        val detail = result.failedSources.single().substringAfter("Source: ")
        assertEquals(240, detail.length)
        assertTrue(detail.startsWith("line1 line2 "))
        assertTrue(detail.none { it == '\r' || it == '\n' || it == '\t' })
    }

}
