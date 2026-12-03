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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitConverterTest {

    @Test
    fun `mass converts to imperial and metric targets`() {
        val quantities = UnitConverter.find("The package weighs 5 kg total")
        assertEquals(1, quantities.size)
        val q = quantities[0]
        assertEquals(5.0, q.amount, 1e-9)
        assertEquals("kg", q.unit)
        assertEquals(UnitFamily.MASS, q.family)
        val conversion = UnitConverter.convert(q)
        assertEquals("5 kg", conversion.source)
        assertTrue(conversion.targets.contains("11.02 lb"))
        assertTrue(conversion.targets.contains("5000 g"))
    }

    @Test
    fun `fahrenheit converts to celsius and kelvin`() {
        val q = UnitConverter.find("Body temp 98.6 F recorded").single()
        val conversion = UnitConverter.convert(q)
        assertEquals("98.6 F", conversion.source)
        assertTrue(conversion.targets.contains("37.0 C"))
        assertTrue(conversion.targets.contains("310.15 K"))
    }

    @Test
    fun `celsius degree form converts to fahrenheit`() {
        val q = UnitConverter.find("Today is 36.6 °C outside").single()
        assertEquals("c", q.unit)
        val conversion = UnitConverter.convert(q)
        assertTrue(conversion.targets.any { it.endsWith("F") && it.startsWith("97.88") })
    }

    @Test
    fun `length and speed convert`() {
        val km = UnitConverter.find("Walk 10 km today").single()
        assertTrue(UnitConverter.convert(km).targets.contains("6.21 mi"))

        val mph = UnitConverter.find("Wind at 72 mph now").single()
        val speed = UnitConverter.convert(mph)
        assertTrue(speed.targets.any { it.startsWith("115.8") && it.endsWith("km/h") })
    }

    @Test
    fun `compact and spaced volumes both parse`() {
        assertEquals(1, UnitConverter.find("Bottle: 350ml").size)
        assertEquals(1, UnitConverter.find("Bottle: 350 ml").size)
        val q = UnitConverter.find("Bottle: 350ml").single()
        val conversion = UnitConverter.convert(q)
        assertTrue(conversion.targets.contains("0.35 L"))
    }

    @Test
    fun `currency converts through manual rates`() {
        // Rates are "value of 1 unit in a common base" (here: USD).
        val rates = linkedMapOf(
            "USD" to 1.0,
            "BDT" to 1.0 / 120.33,
            "EUR" to 0.95
        )
        val q = UnitConverter.find("Costs 100 USD only").single()
        assertEquals(UnitFamily.CURRENCY, q.family)
        val conversion = UnitConverter.convert(q, rates)
        assertTrue(conversion.targets.contains("12033 BDT"))
        assertTrue(conversion.targets.contains("105.26 EUR"))
    }

    @Test
    fun `currency without rates is detected but not converted`() {
        val q = UnitConverter.find("Costs 100 USD only").single()
        assertEquals("100 USD", UnitConverter.convert(q).source)
        assertTrue(UnitConverter.convert(q).targets.isEmpty())
    }

    @Test
    fun `random words next to numbers are ignored`() {
        assertTrue(UnitConverter.find("Version 2.0 released today").isEmpty())
        assertTrue(UnitConverter.find("5 people in 3 rooms").isEmpty())
        assertTrue(UnitConverter.find("Room 2 was booked").isEmpty())
    }

    @Test
    fun `offsets cover the whole quantity span`() {
        val text = "Weighs 5 kg net"
        val q = UnitConverter.find(text).single()
        assertEquals("5 kg", text.substring(q.charStart, q.charEnd))
    }
}
