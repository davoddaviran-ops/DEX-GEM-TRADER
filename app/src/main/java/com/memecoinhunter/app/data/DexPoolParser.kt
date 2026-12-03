package com.memecoinhunter.app.data

import org.json.JSONObject

data class DexPool(
    val address: String,
    val tokenAddress: String,
    val name: String,
    val symbol: String,
    val network: String,
    val dex: String,
    val priceUsd: Double?,
    val liquidityUsd: Double?,
    val volume1hUsd: Double?,
    val buyers1h: Int?,
    val sellers1h: Int?,
    val uniqueTraders1h: Int?,
    val priceChange1h: Double?,
    val createdAt: String
)

class DexPoolParser {

    companion object {
        private const val WRAPPED_SOL =
            "So11111111111111111111111111111111111111112"

        private val SOLANA_ADDRESS =
            Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
    }

    private fun validAddress(value: String): Boolean {
        return SOLANA_ADDRESS.matches(value)
    }

    private fun readNumber(
        obj: JSONObject,
        key: String
    ): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null

        val value = obj.optString(key).toDoubleOrNull()
            ?: return null

        return value.takeIf { it.isFinite() }
    }

    private fun readNonNegativeNumber(
        obj: JSONObject,
        key: String
    ): Double? {
        return readNumber(obj, key)?.takeIf { it >= 0.0 }
    }

    private fun readInteger(
        obj: JSONObject,
        key: String
    ): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null

        return obj.optString(key)
            .toIntOrNull()
            ?.takeIf { it >= 0 }
    }

    fun parse(json: JSONObject): List<DexPool> {

        val tokens = mutableMapOf<String, JSONObject>()

        val included = json.optJSONArray("included")

        if (included != null) {
            for (i in 0 until included.length()) {
                val item = included.optJSONObject(i) ?: continue

                if (item.optString("type") != "token") continue

                val id = item.optString("id")
                val attributes =
                    item.optJSONObject("attributes") ?: continue

                if (id.isNotBlank()) {
                    tokens[id] = attributes
                }
            }
        }

        val data = json.optJSONArray("data") ?: return emptyList()
        val result = mutableListOf<DexPool>()

        for (i in 0 until data.length()) {

            val pool = data.optJSONObject(i) ?: continue
            val attributes =
                pool.optJSONObject("attributes") ?: continue

            val relationships =
                pool.optJSONObject("relationships") ?: continue

            val poolAddress = attributes.optString("address")

            if (!validAddress(poolAddress)) continue

            val poolId = pool.optString("id")
            val networkFromId = poolId.substringBefore("_")

            val network = relationships
                .optJSONObject("network")
                ?.optJSONObject("data")
                ?.optString("id")
                ?.takeIf { it.isNotBlank() }
                ?: networkFromId

            if (network != "solana") continue

            val baseId = relationships
                .optJSONObject("base_token")
                ?.optJSONObject("data")
                ?.optString("id")
                .orEmpty()

            if (baseId.isBlank()) continue

            val token = tokens[baseId] ?: continue

            val tokenAddress = token.optString("address")

            if (!validAddress(tokenAddress)) continue

            if (tokenAddress == WRAPPED_SOL) continue

            val name = token.optString("name").trim()
            val symbol = token.optString("symbol").trim()

            if (
                name.isBlank() ||
                symbol.isBlank() ||
                name == "." ||
                symbol == "."
            ) continue

            val dexId = relationships
                .optJSONObject("dex")
                ?.optJSONObject("data")
                ?.optString("id")
                .orEmpty()

            val transactions = attributes
                .optJSONObject("transactions")
                ?.optJSONObject("h1")
                ?: JSONObject()

            val volume = attributes
                .optJSONObject("volume_usd")
                ?: JSONObject()

            val change = attributes
                .optJSONObject("price_change_percentage")
                ?: JSONObject()

            val price = readNonNegativeNumber(
                attributes,
                "base_token_price_usd"
            )?.takeIf { it > 0.0 }

            val liquidity = readNonNegativeNumber(
                attributes,
                "reserve_in_usd"
            )

            val volume1h = readNonNegativeNumber(
                volume,
                "h1"
            )

            val priceChange = readNumber(
                change,
                "h1"
            )

            result.add(
                DexPool(
                    address = poolAddress,
                    tokenAddress = tokenAddress,
                    name = name,
                    symbol = symbol,
                    network = network,
                    dex = dexId,
                    priceUsd = price,
                    liquidityUsd = liquidity,
                    volume1hUsd = volume1h,
                    buyers1h = readInteger(
                        transactions,
                        "buyers"
                    ),
                    sellers1h = readInteger(
                        transactions,
                        "sellers"
                    ),
                    uniqueTraders1h = readInteger(
                        transactions,
                        "unique_traders"
                    ),
                    priceChange1h = priceChange,
                    createdAt = attributes.optString("pool_created_at")
                )
            )
        }

        return result.distinctBy {
            it.network + ":" + it.address
        }
    }
}
