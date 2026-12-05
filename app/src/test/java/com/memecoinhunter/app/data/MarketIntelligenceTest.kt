package com.memecoinhunter.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class MarketIntelligenceTest {
    private val now = System.currentTimeMillis()

    private fun scored(
        symbol: String,
        score: Int? = 70,
        liquidity: Double? = 20_000.0,
        volume: Double? = 10_000.0,
        change: Double? = 5.0,
        ageHours: Long = 1
    ): ScoredPool {
        val address = "pool_$symbol"
        val pool = DexPool(
            address = address,
            tokenAddress = "mint_$symbol",
            name = symbol,
            symbol = symbol,
            network = "solana",
            dex = "test",
            priceUsd = 1.0,
            liquidityUsd = liquidity,
            volume1hUsd = volume,
            buyers1h = 20,
            sellers1h = 10,
            uniqueTraders1h = 25,
            priceChange1h = change,
            createdAt = Instant.ofEpochMilli(now - ageHours * 3_600_000L).toString()
        )
        return ScoredPool(pool, score, 100, emptyMap())
    }

    @Test
    fun persistedSnapshotsRejectMalformedAndOutOfRangeValues() {
        val mint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        val raw = """
            [
              {"token":"$mint","name":" Valid Token ","score":85,"liquidity":"25000","volume":12000,"change":-12.5},
              {"token":"not-a-solana-address","name":"Fake","score":99,"liquidity":50000},
              {"token":"So11111111111111111111111111111111111111112","name":"Bad values","score":999,"liquidity":-5,"volume":"NaN","change":true}
            ]
        """.trimIndent()
        val parsed = parseMarketSnapshots(raw)
        assertEquals(2, parsed.size)
        val valid = parsed.getValue(mint)
        assertEquals("Valid Token", valid.name)
        assertEquals(85, valid.score)
        assertEquals(25_000.0, valid.liquidityUsd!!, 0.0001)
        assertEquals(-12.5, valid.priceChange1h!!, 0.0001)
        val partial = parsed.getValue("So11111111111111111111111111111111111111112")
        assertNull(partial.score)
        assertNull(partial.liquidityUsd)
        assertNull(partial.volume1hUsd)
        assertNull(partial.priceChange1h)
    }

    @Test
    fun malformedSnapshotJsonProducesNoAlertsBaseline() {
        assertTrue(parseMarketSnapshots("{broken").isEmpty())
        assertTrue(parseMarketSnapshots(null).isEmpty())
    }

    @Test
    fun filtersByScoreLiquidityVolumeAndAge() {
        val good = scored("GOOD", score = 80, liquidity = 30_000.0, volume = 20_000.0)
        val weak = scored("WEAK", score = 30, liquidity = 2_000.0, volume = 500.0)
        val result = MarketPoolFilter.apply(
            listOf(good, weak),
            MarketFilterConfig(
                minScore = 60,
                minLiquidityUsd = 5_000.0,
                minVolume1hUsd = 1_000.0,
                maxAgeHours = 24.0
            ),
            nowMillis = now
        )
        assertEquals(listOf("GOOD"), result.map { it.pool.symbol })
    }

    @Test
    fun missingValuesDoNotPassMinimumFilters() {
        val missing = scored("MISSING", score = null, liquidity = null, volume = null)
        assertTrue(MarketPoolFilter.apply(
            listOf(missing),
            MarketFilterConfig(minScore = 1, minLiquidityUsd = 1.0, minVolume1hUsd = 1.0)
        ).isEmpty())
    }

    @Test
    fun sortOrdersUseRequestedMetric() {
        val low = scored("LOW", score = 40, liquidity = 5_000.0, volume = 2_000.0)
        val high = scored("HIGH", score = 80, liquidity = 50_000.0, volume = 40_000.0)
        assertEquals("HIGH", MarketPoolFilter.apply(
            listOf(low, high), MarketFilterConfig(sortOrder = MarketSortOrder.SCORE)
        ).first().pool.symbol)
        assertEquals("HIGH", MarketPoolFilter.apply(
            listOf(low, high), MarketFilterConfig(sortOrder = MarketSortOrder.LIQUIDITY)
        ).first().pool.symbol)
        assertEquals("HIGH", MarketPoolFilter.apply(
            listOf(low, high), MarketFilterConfig(sortOrder = MarketSortOrder.VOLUME)
        ).first().pool.symbol)
    }

    @Test
    fun emitsVolumePriceLiquidityAndScoreAlertsOnThresholdCrossing() {
        val old = scored("TOKEN", score = 50, liquidity = 20_000.0, volume = 2_000.0, change = 0.0)
        val current = scored("TOKEN", score = 70, liquidity = 14_000.0, volume = 4_000.0, change = -12.0)
        val previous = MarketAlertEngine.snapshot(listOf(old))
        val alerts = MarketAlertEngine.evaluate(previous, listOf(current))
        assertEquals(
            setOf(
                MarketAlertType.VOLUME_SURGE,
                MarketAlertType.PRICE_DRAWDOWN,
                MarketAlertType.LIQUIDITY_DROP,
                MarketAlertType.SCORE_CHANGE
            ),
            alerts.map { it.type }.toSet()
        )
    }

    @Test
    fun alertTypeFilterKeepsOnlyEnabledCategories() {
        val old = scored("TOKEN", score = 50, liquidity = 20_000.0, volume = 2_000.0, change = 0.0)
        val current = scored("TOKEN", score = 70, liquidity = 14_000.0, volume = 4_000.0, change = -12.0)
        val allAlerts = MarketAlertEngine.evaluate(MarketAlertEngine.snapshot(listOf(old)), listOf(current))
        val filtered = MarketAlertTypeFilter.filter(
            allAlerts,
            setOf(MarketAlertType.VOLUME_SURGE, MarketAlertType.PRICE_DRAWDOWN)
        )
        assertEquals(
            setOf(MarketAlertType.VOLUME_SURGE, MarketAlertType.PRICE_DRAWDOWN),
            filtered.map { it.type }.toSet()
        )
    }

    @Test
    fun emptyAlertTypeSelectionDisablesAllCategories() {
        val old = scored("TOKEN", volume = 2_000.0)
        val current = scored("TOKEN", volume = 4_000.0)
        val allAlerts = MarketAlertEngine.evaluate(MarketAlertEngine.snapshot(listOf(old)), listOf(current))
        assertTrue(MarketAlertTypeFilter.filter(allAlerts, emptySet()).isEmpty())
    }

    @Test
    fun alertCooldownSuppressesSameTokenAndTypeUntilSixHoursPass() {
        val alert = MarketAlert(
            tokenAddress = "mint_TOKEN",
            tokenName = "TOKEN",
            type = MarketAlertType.VOLUME_SURGE,
            title = "رشد حجم",
            detail = "test"
        )
        val key = MarketAlertCooldownFilter.key(alert)
        val sentAt = 1_000_000L
        assertTrue(MarketAlertCooldownFilter.filter(
            listOf(alert), mapOf(key to sentAt), sentAt + 5 * 60 * 60_000L
        ).isEmpty())
        assertEquals(listOf(alert), MarketAlertCooldownFilter.filter(
            listOf(alert), mapOf(key to sentAt), sentAt + 6 * 60 * 60_000L
        ))
    }

    @Test
    fun alertCooldownDoesNotSuppressDifferentCategoryOrToken() {
        val volume = MarketAlert("mint_A", "A", MarketAlertType.VOLUME_SURGE, "volume", "test")
        val drop = MarketAlert("mint_A", "A", MarketAlertType.PRICE_DRAWDOWN, "drop", "test")
        val otherToken = MarketAlert("mint_B", "B", MarketAlertType.VOLUME_SURGE, "volume", "test")
        val sentAt = 2_000_000L
        val filtered = MarketAlertCooldownFilter.filter(
            listOf(volume, drop, otherToken),
            mapOf(MarketAlertCooldownFilter.key(volume) to sentAt),
            sentAt + 60_000L
        )
        assertEquals(listOf(drop, otherToken), filtered)
    }

    @Test
    fun futureCooldownTimestampFailsClosed() {
        val alert = MarketAlert("mint_A", "A", MarketAlertType.SCORE_CHANGE, "score", "test")
        val now = 1_000_000L
        assertTrue(MarketAlertCooldownFilter.filter(
            listOf(alert),
            mapOf(MarketAlertCooldownFilter.key(alert) to now + 60_000L),
            now
        ).isEmpty())
    }

    @Test
    fun firstSnapshotDoesNotGenerateAlerts() {
        val current = scored("NEW")
        assertTrue(MarketAlertEngine.evaluate(emptyMap(), listOf(current)).isEmpty())
    }

    @Test
    fun unchangedOrBelowThresholdDataDoesNotGenerateAlerts() {
        val old = scored("TOKEN", score = 60, liquidity = 20_000.0, volume = 2_000.0, change = 0.0)
        val current = scored("TOKEN", score = 65, liquidity = 19_000.0, volume = 2_500.0, change = -5.0)
        assertTrue(MarketAlertEngine.evaluate(
            MarketAlertEngine.snapshot(listOf(old)), listOf(current)
        ).isEmpty())
    }

    @Test
    fun nonFiniteValuesAreIgnored() {
        val old = scored("TOKEN", liquidity = 20_000.0, volume = 2_000.0)
        val current = scored("TOKEN", liquidity = Double.NaN, volume = Double.POSITIVE_INFINITY)
        val alerts = MarketAlertEngine.evaluate(
            MarketAlertEngine.snapshot(listOf(old)), listOf(current)
        )
        assertTrue(alerts.isEmpty())
    }
}
