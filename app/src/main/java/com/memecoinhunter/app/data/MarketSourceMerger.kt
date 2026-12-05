package com.memecoinhunter.app.data

internal data class MarketSourceBatch(
    val name: String,
    val pools: List<DexPool>,
    val failure: String? = null
)

internal data class MarketSourceMergeResult(
    val pools: List<DexPool>,
    val successfulSources: List<String>,
    val failedSources: List<String>,
    val sourcePoolCounts: Map<String, Int>
)

/** Merges provider results in caller-supplied priority order. */
internal object MarketSourceMerger {
    fun merge(batches: List<MarketSourceBatch>): MarketSourceMergeResult {
        require(batches.map { it.name }.distinct().size == batches.size) {
            "Market source names must be unique"
        }

        val successful = batches.filter { it.failure == null }
        val failed = batches.filter { it.failure != null }
        val pools = successful.flatMap { it.pools }
            .distinctBy { it.network + ":" + it.address }

        return MarketSourceMergeResult(
            pools = pools,
            successfulSources = successful.map { it.name },
            failedSources = failed.map {
                it.name + ": " + it.failure.orEmpty()
                    .replace(Regex("[\\r\\n\\t]+"), " ")
                    .take(240)
            },
            sourcePoolCounts = batches.associate { batch ->
                batch.name to if (batch.failure == null) batch.pools.size else 0
            }
        )
    }
}
