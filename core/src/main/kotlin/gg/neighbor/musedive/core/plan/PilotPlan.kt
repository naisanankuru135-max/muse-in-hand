// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.plan

import java.text.BreakIterator

/** A short script for the phone: each step is carried out and checked on the screen before the next one starts. */
data class PilotPlan(val steps: List<Step>, val version: Int = 1) {
    enum class Direction { DOWN, UP }

    sealed class Step {
        data object Home : Step()
        /** Every name is an acceptable label of the result. */
        data class Open(val names: List<String>) : Step()
        data class Tap(val labels: List<String>) : Step()
        /** v2: tap explicit screen coordinates in dp. */
        data class TapXY(val x: Double, val y: Double) : Step()
        /** v2: long-press explicit screen coordinates in dp for [ms] ms. */
        data class LongTap(val x: Double, val y: Double, val ms: Int = 600) : Step()
        data class See(val labels: List<String>) : Step()
        /** v2: wait up to [timeoutSec] for any label in [labels] to appear. */
        data class WaitFor(val labels: List<String>, val timeoutSec: Double = 8.0) : Step()
        data object Back : Step()
        data class Scroll(val direction: Direction) : Step()
        data class Wait(val seconds: Double) : Step()
        data class Type(val text: String) : Step()
        data object Enter : Step()
    }

    companion object {
        const val MAX_STEPS = 16
        const val MAX_STEPS_V2 = 64
    }
}

/**
 * Text as the Swift original measures it: user-perceived characters (extended grapheme clusters, so a kana with
 * its voicing mark is one), and the Unicode White_Space property for spaces. Kotlin's `isWhitespace` differs
 * (it takes U+001C..U+001F and misses U+0085), so the set is spelled out.
 */
internal object PlanChars {
    fun isWhitespace(c: Char): Boolean = when (c.code) {
        in 0x09..0x0D, 0x20, 0x85, 0xA0, 0x1680, in 0x2000..0x200A, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        else -> false
    }

    fun graphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val out = mutableListOf<String>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            out += text.substring(start, end)
            start = end
            end = it.next()
        }
        return out
    }

    fun length(text: String): Int = graphemes(text).size

    fun trimmed(text: String): String {
        val first = text.indexOfFirst { !isWhitespace(it) }
        if (first < 0) return ""
        val last = text.indexOfLast { !isWhitespace(it) }
        return text.substring(first, last + 1)
    }

    fun isAsciiDigit(c: Char) = c in '0'..'9'

    fun isAsciiLetter(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
}
