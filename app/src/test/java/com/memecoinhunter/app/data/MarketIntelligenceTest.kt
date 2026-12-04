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
