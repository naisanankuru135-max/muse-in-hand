// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import java.text.Normalizer
import java.util.Locale

/** Comparing screen texts with labels Muse names, as the iPhone does. */
object ScreenText {
    private val spaces = Regex("\\s+")

    /**
     * Case, width and spacing folded (the iPhone's `.caseInsensitive, .widthInsensitive` and collapsed spaces).
     * Only the half/full-width forms are normalised, so circled digits and the like stay as they are.
     */
    fun fold(text: String): String {
        val widened = buildString {
            for (c in text) {
                if (c.code in 0xFF00..0xFFEF || c == '　') append(Normalizer.normalize(c.toString(), Normalizer.Form.NFKC)) else append(c)
            }
        }
        return widened.lowercase(Locale.ROOT).split(spaces).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Exact (folded) matches first; only when there is none, texts containing the label. */
    fun matches(items: List<ScreenItem>, label: String, preferEditable: Boolean = false): List<ScreenItem> {
        val wanted = fold(label)
        if (wanted.isEmpty()) return emptyList()
        val exact = items.filter { item ->
            searchableLabels(item).any { fold(it) == wanted }
        }
        val partial = items.filter { item ->
            searchableLabels(item).any { fold(it).contains(wanted) }
        }
        if (preferEditable) {
            val editableExact = exact.filter { it.editable }
            if (editableExact.isNotEmpty()) return editableExact
            val editablePartial = partial.filter { it.editable }
            if (editablePartial.isNotEmpty()) return editablePartial
        }
        return exact.ifEmpty { partial }
    }

    /** Returns up to [limit] distinct non-password candidate display texts closest to [label]. */
    fun nearestCandidates(items: List<ScreenItem>, label: String, limit: Int = 4): List<String> {
        val wanted = fold(label)
        if (wanted.isEmpty() || limit <= 0) return emptyList()
        val wantedBigrams = bigrams(wanted)
        val seen = mutableSetOf<String>()
        return items.asSequence()
            .filter { !it.password && it.text.isNotBlank() }
            .map { item ->
                val labels = searchableLabels(item).map(::fold).filter { it.isNotEmpty() }
                val best = labels.maxOfOrNull { scoreSimilarity(wanted, wantedBigrams, it) } ?: 0.0
                val boost = if (item.editable || item.hint) 0.05 else 0.0
                item.text.trim() to (best + boost)
            }
            .filter { (_, score) -> score >= 0.15 }
            .sortedByDescending { (_, score) -> score }
            .map { (text, _) -> if (text.length > 28) text.take(27) + "…" else text }
            .filter { seen.add(it) }
            .take(limit)
            .toList()
    }

    /** Exact (folded) matches of any of [labels]; plans never act on a partial match. */
    fun exactMatches(items: List<ScreenItem>, labels: List<String>): List<ScreenItem> {
        val wanted = labels.map(::fold).filter { it.isNotEmpty() }.toSet()
        return items.filter { item -> searchableLabels(item).any { fold(it) in wanted } }
    }

    private fun searchableLabels(item: ScreenItem): List<String> =
        if (item.password) emptyList() else listOf(item.text) + item.aliases

    private fun scoreSimilarity(wanted: String, wantedBigrams: Set<String>, candidate: String): Double {
        if (candidate == wanted) return 1.0
        if (candidate.contains(wanted) || wanted.contains(candidate)) return 0.75
        if (wantedBigrams.isEmpty()) return 0.0
        val candBigrams = bigrams(candidate)
        if (candBigrams.isEmpty()) return 0.0
        val overlap = wantedBigrams.intersect(candBigrams).size
        return (2.0 * overlap) / (wantedBigrams.size + candBigrams.size)
    }

    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return setOf(s)
        return (0 until s.length - 1).mapTo(mutableSetOf()) { s.substring(it, it + 2) }
    }
}
