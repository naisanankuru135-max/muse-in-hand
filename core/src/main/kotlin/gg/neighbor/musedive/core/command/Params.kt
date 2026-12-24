// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core.command

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** Reading tool parameters as the iPhone does: numbers must be JSON numbers, flags JSON booleans. */
class Params(private val raw: JsonObject) {
    fun string(key: String): String? = (raw[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun number(key: String): Double? = (raw[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    fun int(key: String): Int? = number(key)?.toInt()

    fun flag(key: String): Boolean? = (raw[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    fun obj(key: String): Params? = (raw[key] as? JsonObject)?.let(::Params)

    fun has(key: String): Boolean = key in raw

    /** A non-blank label, trimmed. */
    fun label(): String? = string("label")?.trim()?.ifEmpty { null }
}
