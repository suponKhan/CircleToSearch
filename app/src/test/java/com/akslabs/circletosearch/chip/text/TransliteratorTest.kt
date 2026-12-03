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

import com.akslabs.circletosearch.chip.text.Transliterator.Direction
import org.junit.Assert.assertEquals
import org.junit.Test

class TransliteratorTest {

    // ------------------------------------------------------------------ //
    // Bangla -> Banglish
    // ------------------------------------------------------------------ //

    @Test
    fun `anthem line transliterates`() {
        assertEquals("amar shonar bangla", Transliterator.bnToEn("আমার সোনার বাংলা"))
    }

    @Test
    fun `ami banglay gan gai transliterates`() {
        assertEquals("ami banglay gan gai", Transliterator.bnToEn("আমি বাংলায় গান গাই"))
    }

    @Test
    fun `word final consonant has no inherent vowel`() {
        assertEquals("desh", Transliterator.bnToEn("দেশ"))
        assertEquals("mon", Transliterator.bnToEn("মন"))
    }

    @Test
    fun `anusvara gets inherent vowel on the consonant`() {
        assertEquals("rong", Transliterator.bnToEn("রং"))
    }

    @Test
    fun `special conjuncts map to their own sound`() {
        assertEquals("ggan", Transliterator.bnToEn("জ্ঞান"))
        assertEquals("bokkh", Transliterator.bnToEn("বক্ষ"))
    }

    @Test
    fun `digits transliterate`() {
        assertEquals("123", Transliterator.bnToEn("১২৩"))
    }

    @Test
    fun `latin words pass through untouched`() {
        assertEquals("hello bangla", Transliterator.bnToEn("hello বাংলা"))
    }

    // ------------------------------------------------------------------ //
    // Banglish -> Bangla
    // ------------------------------------------------------------------ //

    @Test
    fun `anthem line reverse transliterates`() {
        assertEquals("আমার সোনার বাংলা", Transliterator.enToBn("amar shonar bangla"))
    }

    @Test
    fun `syllable rules build conjuncts and vowel signs`() {
        assertEquals("আমি বাংলায় গান গাই", Transliterator.enToBn("ami banglay gan gai"))
    }

    @Test
    fun `dictionary resolves ambiguous spellings`() {
        assertEquals("দেশ", Transliterator.enToBn("desh"))
        assertEquals("ভাষা", Transliterator.enToBn("bhasha"))
        assertEquals("ধন্যবাদ", Transliterator.enToBn("dhonnobad"))
    }

    @Test
    fun `unknown words follow the deterministic rules`() {
        assertEquals("পাতা", Transliterator.enToBn("pata"))
        assertEquals("কাল", Transliterator.enToBn("kal"))
        assertEquals("কোনা", Transliterator.enToBn("kona"))
    }

    @Test
    fun `doubled consonant becomes a conjunct`() {
        // s + i + k + k + h + a -> সিক্খা
        assertEquals("সিক্খা", Transliterator.enToBn("sikkha"))
    }

    @Test
    fun `bangla words pass through untouched in reverse too`() {
        assertEquals("আমার বাংলা", Transliterator.enToBn("amar বাংলা"))
    }

    @Test
    fun `digits pass through in reverse`() {
        assertEquals("123 আমি", Transliterator.enToBn("123 ami"))
    }

    // ------------------------------------------------------------------ //
    // direction detection + convenience
    // ------------------------------------------------------------------ //

    @Test
    fun `detect uses the script mix`() {
        assertEquals(Direction.BN_TO_EN, Transliterator.detect("আমার সোনার বাংলা"))
        assertEquals(Direction.EN_TO_BN, Transliterator.detect("amar shonar bangla"))
        assertEquals(Direction.EN_TO_BN, Transliterator.detect("12345"))
    }

    @Test
    fun `convert dispatches to the detected direction`() {
        assertEquals("amar shonar bangla", Transliterator.convert("আমার সোনার বাংলা"))
        assertEquals("আমার সোনার বাংলা", Transliterator.convert("amar shonar bangla"))
    }
}
