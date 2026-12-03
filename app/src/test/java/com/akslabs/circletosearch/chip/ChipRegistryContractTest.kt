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

package com.akslabs.circletosearch.chip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chip registry contract tests (M7 execution contract + master plan §8
 * "chip contract tests"). These run on the JVM: chips are constructed
 * here, so constructors must stay free of Android framework calls —
 * resources are R constants and icons are pure Compose vectors.
 */
class ChipRegistryContractTest {

    private val wave1 = listOf("ocr.extract", "dict.lookup", "tts.read", "copy.text", "qr.scan")
    private val wave2 = listOf(
        "text.entities", "text.convert", "text.translit", "text.summarize", "tts.word"
    )

    @Test
    fun `every chip id is unique`() {
        val ids = ChipRegistry.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `ids follow the dotted lowercase convention`() {
        for (chip in ChipRegistry.all) {
            assertTrue(
                "bad id: ${chip.id}",
                Regex("^[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*$").matches(chip.id)
            )
        }
    }

    @Test
    fun `wave 1 and wave 2 are all present, wave 1 first`() {
        val ids = ChipRegistry.all.map { it.id }
        assertEquals(wave1 + wave2, ids)
    }

    @Test
    fun `every chip carries complete metadata`() {
        for (chip in ChipRegistry.all) {
            assertNotNull("no group: ${chip.id}", chip.group)
            assertNotNull("no tier: ${chip.id}", chip.tier)
            assertTrue("no capabilities: ${chip.id}", chip.capabilities.isNotEmpty())
            assertTrue("no label: ${chip.id}", chip.labelRes != 0)
            assertTrue("no description: ${chip.id}", chip.descriptionRes != 0)
            assertNotNull("no icon: ${chip.id}", chip.icon)
        }
    }

    @Test
    fun `all wave 2 text intelligence chips are offline`() {
        for (chip in ChipRegistry.all.filter { it.id.startsWith("text.") || it.id == "tts.word" }) {
            assertEquals("not offline: ${chip.id}", ChipTier.OFFLINE, chip.tier)
        }
    }

    @Test
    fun `byId resolves every registered id`() {
        for (chip in ChipRegistry.all) {
            assertEquals(chip.id, ChipRegistry.byId(chip.id)?.id)
        }
    }

    @Test
    fun `action adapter mirrors the registry`() {
        assertEquals(ChipRegistry.all.size, ChipRegistry.actions.size)
        for (action in ChipRegistry.actions) {
            assertEquals(action.id, ChipRegistry.actionById(action.id)?.id)
        }
    }

    @Test
    fun `unknown ids resolve to null`() {
        assertEquals(null, ChipRegistry.byId("no.such"))
        assertEquals(null, ChipRegistry.actionById("no.such"))
    }
}
