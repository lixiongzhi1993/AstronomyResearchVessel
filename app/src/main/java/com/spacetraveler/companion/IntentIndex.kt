package com.spacetraveler.companion

import kotlin.math.ln
import kotlin.math.sqrt

/** Immutable character TF-IDF index. Only visit examples sharing a query term. */
internal class IntentIndex<T : Any>(examples: List<Pair<T, String>>) {
    private fun features(text: String) =
        (text.windowed(2) + text.windowed(3)).groupingBy { it }.eachCount()

    private val idf: Map<String, Double>
    private val labels = examples.map { it.first }
    private val postings = mutableMapOf<String, MutableList<Pair<Int, Double>>>()

    init {
        val rows = examples.map { features(it.second) }
        idf = rows.flatMap { it.keys }.groupingBy { it }.eachCount()
            .mapValues { (_, count) -> 1.0 + ln((rows.size + 1.0) / (count + 1.0)) }
        rows.forEachIndexed { i, row ->
            unit(row).forEach { (term, weight) ->
                postings.getOrPut(term) { mutableListOf() }.add(i to weight)
            }
        }
    }

    private fun unit(tf: Map<String, Int>): Map<String, Double> {
        val weights = tf.mapValues { (term, count) -> count * (idf[term] ?: 2.0) }
        val norm = sqrt(weights.values.sumOf { it * it })
        return weights.mapValues { it.value / norm }
    }

    fun match(text: String, minimum: Double, margin: Double): T? {
        val scores = DoubleArray(labels.size)
        for ((term, q) in unit(features(text))) {
            for ((i, w) in postings[term].orEmpty()) scores[i] += w * q
        }
        val best = scores.indices.maxByOrNull { scores[it] } ?: return null
        if (scores[best] < minimum || scores.indices.any {
                labels[it] != labels[best] && scores[it] > scores[best] - margin
            }) return null
        return labels[best]
    }
}
