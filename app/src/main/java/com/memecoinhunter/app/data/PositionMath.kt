package com.memecoinhunter.app.data

/**
 * Pure calculations for the local, non-executing position tracker.
 * These helpers never create, sign, or submit blockchain transactions.
 */
object PositionMath {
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
        return (currentPrice - entryPrice) * quantity
    }

    fun calculatePnlPercent(entryPrice: Double, currentPrice: Double): Double? {
        if (!entryPrice.isFinite() || !currentPrice.isFinite() ||
            entryPrice <= 0.0 || currentPrice <= 0.0
        ) return null
        return ((currentPrice - entryPrice) / entryPrice) * 100.0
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
        return (takeProfit - entryPrice) / (entryPrice - stopLoss)
    }
}
