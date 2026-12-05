package com.memecoinhunter.app.data

/**
 * Pure calculations for the local, non-executing position tracker.
 * These helpers never create, sign, or submit blockchain transactions.
 */
data class TakeProfitLevel(
    val index: Int,
    val price: Double,
    val closePercent: Int
)

/**
 * Four-stage, long-only take-profit ladder. Each target closes 25% of the
 * original position and is calculated from the initial entry-to-stop risk.
 */
object PositionMath {
    fun buildTakeProfitLadder(
        entryPrice: Double,
        stopLoss: Double
    ): List<TakeProfitLevel>? {
        if (!entryPrice.isFinite() || !stopLoss.isFinite() ||
            entryPrice <= 0.0 || stopLoss <= 0.0 || stopLoss >= entryPrice
        ) return null

        val risk = entryPrice - stopLoss
        if (!risk.isFinite() || risk <= 0.0) return null
        val ladder = (1..4).map { level ->
            TakeProfitLevel(
                index = level,
                price = entryPrice + risk * level,
                closePercent = 25
            )
        }
        return ladder.takeIf { levels ->
            levels.all { it.price.isFinite() && it.price > entryPrice }
        }
    }
    fun partialCloseQuantity(
        originalQuantity: Double,
        remainingQuantity: Double,
        closePercent: Int
    ): Double? {
        if (!originalQuantity.isFinite() || !remainingQuantity.isFinite() ||
            originalQuantity <= 0.0 || remainingQuantity <= 0.0 ||
            remainingQuantity > originalQuantity || closePercent !in 1..100
        ) return null
        val requestedClose = originalQuantity * (closePercent / 100.0)
        if (!requestedClose.isFinite() || requestedClose <= 0.0) return null
        return requestedClose.coerceAtMost(remainingQuantity).takeIf { it.isFinite() && it > 0.0 }
    }

    fun isValidLongPlan(
        quantity: Double,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit: Double
    ): Boolean =
        quantity.isFinite() && entryPrice.isFinite() &&
            stopLoss.isFinite() && takeProfit.isFinite() &&
            quantity > 0.0 && entryPrice > 0.0 &&
            stopLoss > 0.0 && stopLoss < entryPrice &&
            takeProfit > entryPrice

    fun calculatePnl(
        entryPrice: Double,
        currentPrice: Double,
        quantity: Double
    ): Double? {
        if (!entryPrice.isFinite() || !currentPrice.isFinite() ||
            !quantity.isFinite() || entryPrice <= 0.0 ||
            currentPrice <= 0.0 || quantity <= 0.0
        ) return null
        return ((currentPrice - entryPrice) * quantity).takeIf { it.isFinite() }
    }

    fun calculatePnlPercent(entryPrice: Double, currentPrice: Double): Double? {
        if (!entryPrice.isFinite() || !currentPrice.isFinite() ||
            entryPrice <= 0.0 || currentPrice <= 0.0
        ) return null
        return (((currentPrice - entryPrice) / entryPrice) * 100.0).takeIf { it.isFinite() }
    }

    fun riskRewardRatio(
        entryPrice: Double,
        stopLoss: Double,
        takeProfit: Double
    ): Double? {
        if (!entryPrice.isFinite() || !stopLoss.isFinite() ||
            !takeProfit.isFinite() || stopLoss <= 0.0 ||
            stopLoss >= entryPrice || takeProfit <= entryPrice
        ) return null
        return ((takeProfit - entryPrice) / (entryPrice - stopLoss)).takeIf { it.isFinite() && it > 0.0 }
    }
}
