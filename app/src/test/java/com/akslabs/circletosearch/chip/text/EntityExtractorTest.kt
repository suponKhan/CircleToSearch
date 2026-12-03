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

class EntityExtractorTest {

    @Test
    fun `email phone and local phone are all found`() {
        val text = "Contact: hasan@example.com or +880 1712 345 678 or 01712-345678 today."
        val found = EntityExtractor.extract(text)
        val kinds = found.map { it.kind }
        assertTrue(kinds.contains(EntityKind.EMAIL))
        assertEquals(2, kinds.count { it == EntityKind.PHONE })
        val email = found.first { it.kind == EntityKind.EMAIL }
        assertEquals("hasan@example.com", email.value)
        val phones = found.filter { it.kind == EntityKind.PHONE }.map { it.value }
        assertTrue(phones.contains("+880 1712 345 678"))
        assertTrue(phones.contains("01712-345678"))
    }

    @Test
    fun `ups tracking number is detected`() {
        val found = EntityExtractor.extract("Track your parcel 1Z999AA10123456784 now")
        assertEquals(1, found.size)
        assertEquals(EntityKind.TRACKING, found[0].kind)
        assertEquals("1Z999AA10123456784", found[0].value)
    }

    @Test
    fun `solid twelve digit run is a tracking number not a phone`() {
        val found = EntityExtractor.extract("Ticket 450987654321")
        assertEquals(EntityKind.TRACKING, found.single().kind)
    }

    @Test
    fun `valid iban is detected and checksummed`() {
        val found = EntityExtractor.extract("IBAN DE89 3704 0044 0532 0130 00 for rent")
        assertEquals(1, found.size)
        assertEquals(EntityKind.IBAN, found[0].kind)
        assertEquals("DE89 3704 0044 0532 0130 00", found[0].value)
    }

    @Test
    fun `invalid iban checksum is rejected`() {
        // Same shape, broken check digits.
        val found = EntityExtractor.extract("IBAN DE00 3704 0044 0532 0130 00 for rent")
        assertTrue(found.none { it.kind == EntityKind.IBAN })
    }

    @Test
    fun `urls are found and trailing punctuation trimmed`() {
        val found = EntityExtractor.extract("See https://example.com/page. Also www.test.org/path works")
        val urls = found.filter { it.kind == EntityKind.URL }.map { it.value }
        assertEquals(listOf("https://example.com/page", "www.test.org/path"), urls)
    }

    @Test
    fun `dates in several formats are detected`() {
        val found = EntityExtractor.extract("Meeting on 2026-11-29, again 29 Nov 2026, and Nov 29, 2026 at noon")
        val dates = found.filter { it.kind == EntityKind.DATE }.map { it.value }
        assertEquals(3, dates.size)
        assertTrue(dates.contains("2026-11-29"))
        assertTrue(dates.contains("29 Nov 2026"))
        assertTrue(dates.contains("Nov 29, 2026"))
    }

    @Test
    fun `numeric date is a date not a phone`() {
        val found = EntityExtractor.extract("Submitted 12/06/2025 by hand")
        assertEquals(1, found.size)
        assertEquals(EntityKind.DATE, found[0].kind)
    }

    @Test
    fun `prices and temperatures do not become phones`() {
        val text = "The price is 98.6 F and 3500 BDT, meeting at 5 pm, room 2."
        val found = EntityExtractor.extract(text)
        assertTrue(found.none { it.kind == EntityKind.PHONE })
    }

    @Test
    fun `offsets point exactly at the match`() {
        val text = "mail: a@b.co end"
        val found = EntityExtractor.extract(text)
        val email = found.first { it.kind == EntityKind.EMAIL }
        assertEquals("a@b.co", text.substring(email.charStart, email.charEnd))
    }

    @Test
    fun `blank text yields nothing`() {
        assertTrue(EntityExtractor.extract("   ").isEmpty())
    }
}
