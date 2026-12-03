/*
 *
 *  * Copyright (C) 2025 AKS-Labs (original author)
 *  *
 *  * This program is free software: you can redistribute it and/or modify
 *  * it under the terms of the GNU General Public License as published by
 *  * the Free Software Foundation, either version 3 of the License, or
 *  * (at your option) any later version.
 *  *
 *  * This program is distributed in the hope that it will be useful,
 *  * but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  * GNU General Public License for more details.
 *  *
 *  * You should have received a copy of the GNU General Public License
 *  * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 */

package com.akslabs.circletosearch.chip.text

import java.util.Locale
import kotlin.math.roundToLong

/** The measurable families the converter understands. */
enum class UnitFamily { LENGTH, MASS, VOLUME, TEMPERATURE, SPEED, CURRENCY }

/**
 * One quantity found in a text (wave 2, `text.convert` chip), with the
 * character span it was found at.
 */
data class UnitQuantity(
    val amount: Double,
    val unit: String,
    val family: UnitFamily,
    val charStart: Int,
    val charEnd: Int
)

/**
 * Offline unit / currency conversion for the `text.convert` chip (M9).
 *
 * - [find] scans OCR text for "5 kg", "98.6 F", "72 mph", "100 USD"-style
 *   quantities; anything not in the unit table is ignored (so "5 people"
 *   never converts).
 * - [convert] turns one quantity into its family's friendly targets with
 *   pure arithmetic (no network): length/mass/volume/speed via SI factors,
 *   temperature via offsets.
 * - Currencies convert only through the caller-supplied [rates] map
 *   ("value of 1 unit" per ISO code) — manual offline rates. Without rates
 *   the quantity is still detected, just not converted. The tier-3 BYOK
 *   rate-fetching variant is a future chip, never this one.
 *
 * Pure JVM (no Android imports) so the unit tests cover it.
 */
object UnitConverter {

    /** Result of converting one quantity. [targets] lines like "11.02 lb". */
    data class Conversion(val source: String, val targets: List<String>)

    // A number (int/decimal, optional sign) with an optional short gap and a
    // unit token: plain letters, a degree form, or a compound like km/h.
    // The trailing lookahead stops "km" from eating the "/h" of "km/h" and
    // the leading lookbehind keeps "v2.0" and "98.6"'s fraction out.
    private val QUANTITY =
        Regex("""(?<![\w.])(-?\d+(?:[.,]\d+)?)[ \t]{0,3}(°\s?[cfkCFK]?|[a-zA-Z]{1,6}(?:/[a-zA-Z]{1,4})?)(?![\w])""")

    /** unit token (lowercased, degree sign removed) -> (family, factor to SI base) */
    private val FACTORS: Map<String, Pair<UnitFamily, Double>> = buildMap {
        // LENGTH (base: metre)
        put("mm", UnitFamily.LENGTH to 0.001)
        put("cm", UnitFamily.LENGTH to 0.01)
        put("m", UnitFamily.LENGTH to 1.0)
        put("km", UnitFamily.LENGTH to 1000.0)
        put("in", UnitFamily.LENGTH to 0.0254)
        put("inch", UnitFamily.LENGTH to 0.0254)
        put("ft", UnitFamily.LENGTH to 0.3048)
        put("feet", UnitFamily.LENGTH to 0.3048)
        put("foot", UnitFamily.LENGTH to 0.3048)
        put("yd", UnitFamily.LENGTH to 0.9144)
        put("mi", UnitFamily.LENGTH to 1609.344)
        put("mile", UnitFamily.LENGTH to 1609.344)
        put("miles", UnitFamily.LENGTH to 1609.344)
        // MASS (base: kilogram)
        put("mg", UnitFamily.MASS to 1e-6)
        put("g", UnitFamily.MASS to 0.001)
        put("kg", UnitFamily.MASS to 1.0)
        put("t", UnitFamily.MASS to 1000.0)
        put("tonne", UnitFamily.MASS to 1000.0)
        put("oz", UnitFamily.MASS to 0.0283495)
        put("lb", UnitFamily.MASS to 0.45359237)
        put("lbs", UnitFamily.MASS to 0.45359237)
        put("pound", UnitFamily.MASS to 0.45359237)
        put("pounds", UnitFamily.MASS to 0.45359237)
        put("st", UnitFamily.MASS to 6.35029318)
        // VOLUME (base: litre)
        put("ml", UnitFamily.VOLUME to 0.001)
        put("cl", UnitFamily.VOLUME to 0.01)
        put("l", UnitFamily.VOLUME to 1.0)
        put("liter", UnitFamily.VOLUME to 1.0)
        put("litre", UnitFamily.VOLUME to 1.0)
        put("liters", UnitFamily.VOLUME to 1.0)
        put("gallon", UnitFamily.VOLUME to 3.785411784)
        put("gal", UnitFamily.VOLUME to 3.785411784)
        put("qt", UnitFamily.VOLUME to 0.946352946)
        put("pt", UnitFamily.VOLUME to 0.473176473)
        put("cup", UnitFamily.VOLUME to 0.2365882365)
        put("floz", UnitFamily.VOLUME to 0.0295735296)
        // TEMPERATURE (offset arithmetic, factors unused)
        put("c", UnitFamily.TEMPERATURE to 1.0)
        put("f", UnitFamily.TEMPERATURE to 1.0)
        put("k", UnitFamily.TEMPERATURE to 1.0)
        // SPEED (base: metre/second)
        put("kph", UnitFamily.SPEED to 0.2777778)
        put("kmh", UnitFamily.SPEED to 0.2777778)
        put("km/h", UnitFamily.SPEED to 0.2777778)
        put("mph", UnitFamily.SPEED to 0.44704)
        put("m/s", UnitFamily.SPEED to 1.0)
        put("kn", UnitFamily.SPEED to 0.5144444)
        put("knots", UnitFamily.SPEED to 0.5144444)
    }

    /** ISO currency codes the detector knows; conversion is rate-driven. */
    private val CURRENCIES = setOf(
        "USD", "EUR", "GBP", "JPY", "INR", "BDT", "PKR", "LKR", "NPR",
        "CNY", "KRW", "AUD", "CAD", "CHF", "SEK", "NOK", "DKK", "AED",
        "SAR", "TRY", "RUB", "MYR", "SGD", "THB", "IDR", "VND", "PHP", "BRL", "ZAR", "EGP"
    )

    /** Friendly display targets per family (the source unit is excluded). */
    private val TARGETS: Map<UnitFamily, List<String>> = mapOf(
        UnitFamily.LENGTH to listOf("m", "km", "ft", "mi"),
        UnitFamily.MASS to listOf("g", "kg", "lb", "oz"),
        UnitFamily.VOLUME to listOf("ml", "l", "gal"),
        UnitFamily.TEMPERATURE to listOf("c", "f", "k"),
        UnitFamily.SPEED to listOf("km/h", "mph", "m/s")
    )

    /** Pretty labels for output ("l" -> "L" etc.). */
    private val DISPLAY: Map<String, String> = mapOf(
        "m" to "m", "km" to "km", "ft" to "ft", "mi" to "mi",
        "g" to "g", "kg" to "kg", "lb" to "lb", "oz" to "oz",
        "ml" to "ml", "l" to "L", "gal" to "gal",
        "c" to "C", "f" to "F", "k" to "K",
        "km/h" to "km/h", "mph" to "mph", "m/s" to "m/s"
    )

    /** Finds every measurable quantity in [text], in source order. */
    fun find(text: String): List<UnitQuantity> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<UnitQuantity>()
        for (m in QUANTITY.findAll(text)) {
            val amount = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            val unit = m.groupValues[2]
                .replace("°", "")
                .replace(" ", "")
                .lowercase(Locale.US)
            if (unit.isEmpty()) continue
            val upper = unit.uppercase(Locale.US)

            val familyAndFactor = FACTORS[unit]
            if (familyAndFactor != null) {
                out.add(
                    UnitQuantity(
                        amount = amount,
                        unit = unit,
                        family = familyAndFactor.first,
                        charStart = m.range.first,
                        charEnd = m.range.last + 1
                    )
                )
                continue
            }
            if (upper in CURRENCIES) {
                out.add(
                    UnitQuantity(
                        amount = amount,
                        unit = upper,
                        family = UnitFamily.CURRENCY,
                        charStart = m.range.first,
                        charEnd = m.range.last + 1
                    )
                )
            }
        }
        return out
    }

    /**
     * Converts [q] into up to three friendly targets. Currency conversions
     * need [rates] (value of 1 unit of each ISO code, in any common base
     * you like — only ratios matter); without a rate the currency is
     * detected but left unconverted.
     */
    fun convert(q: UnitQuantity, rates: Map<String, Double> = emptyMap()): Conversion {
        val sourceDisplay = displaySource(q)
        return when (q.family) {
            UnitFamily.TEMPERATURE -> {
                val celsius = toCelsius(q)
                val targets = TARGETS.getValue(UnitFamily.TEMPERATURE)
                    .filter { !sameUnit(it, q.unit) }
                    .mapNotNull { target ->
                        fromCelsius(celsius, target)?.let { formatTemp(it) + " " + DISPLAY[target] }
                    }
                Conversion(sourceDisplay, targets)
            }
            UnitFamily.CURRENCY -> {
                val rate = rates[q.unit]
                if (rate == null || rate <= 0.0) {
                    Conversion(sourceDisplay, emptyList())
                } else {
                    val targets = rates.entries
                        .filter { it.key != q.unit && it.value > 0.0 }
                        .take(3)
                        .map { (code, value) -> formatNumber(q.amount * rate / value) + " " + code }
                    Conversion(sourceDisplay, targets)
                }
            }
            else -> {
                val factor = FACTORS[q.unit]?.second ?: 1.0
                val baseValue = q.amount * factor
                val targets = TARGETS.getValue(q.family)
                    .filter { !sameUnit(it, q.unit) }
                    .take(3)
                    .mapNotNull { target ->
                        val targetFactor = FACTORS[target]?.second
                        targetFactor?.let {
                            formatNumber(baseValue / it) + " " + (DISPLAY[target] ?: target)
                        }
                    }
                Conversion(sourceDisplay, targets)
            }
        }
    }

    /** "5 kg" — amount formatted naturally plus its display unit. */
    private fun displaySource(q: UnitQuantity): String =
        formatNumber(q.amount) + " " + (DISPLAY[q.unit] ?: q.unit)

    /** kmh / km/h / kph and ms / m/s are the same unit spelled differently. */
    private fun sameUnit(a: String, b: String): Boolean {
        val norm = { s: String -> s.replace("/", "").replace("kph", "kmh") }
        return norm(a) == norm(b)
    }

    private fun toCelsius(q: UnitQuantity): Double = when (q.unit) {
        "f" -> (q.amount - 32.0) * 5.0 / 9.0
        "k" -> q.amount - 273.15
        else -> q.amount
    }

    private fun fromCelsius(c: Double, unit: String): Double? = when (unit) {
        "c" -> c
        "f" -> c * 9.0 / 5.0 + 32.0
        "k" -> c + 273.15
        else -> null
    }

    /** Two decimals, trailing zeros trimmed ("98.60" -> "98.6", "5000.00" -> "5000"). */
    private fun formatNumber(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "—"
        val rounded = (v * 100.0).roundToLong() / 100.0
        var s = String.format(Locale.US, "%.2f", rounded)
        if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
        return s
    }

    /** "37.00" -> "37.0" but "310.15" keeps both decimals. */
    private fun formatTemp(v: Double): String {
        val s = String.format(Locale.US, "%.2f", v)
        return if (s.endsWith("00")) s.substring(0, s.length - 1) else s
    }
}
