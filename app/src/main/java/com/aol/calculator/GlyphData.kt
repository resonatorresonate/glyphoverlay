package com.aol.calculator

import android.graphics.Bitmap

object GlyphData {

    data class Glyph(val name: String, val sequence: IntArray, val bitset: Int) {
        override fun equals(other: Any?) = other is Glyph && name == other.name && bitset == other.bitset
        override fun hashCode()         = 31 * name.hashCode() + bitset
        override fun toString()         = name
    }

    private fun bitsOf(vararg nodes: Int) = nodes.toSet().fold(0) { acc, n -> acc or (1 shl n) }

    private val _glyphs: List<Glyph> = listOf(

        Glyph("Gain",          intArrayOf(0,3),                           bitsOf(0,3)),
        Glyph("Forget",        intArrayOf(3,1),                           bitsOf(1,3)),
        Glyph("_1",            intArrayOf(2,3),                           bitsOf(2,3)),
        Glyph("Old",           intArrayOf(0,2,3),                         bitsOf(0,2,3)),
        Glyph("Grow",          intArrayOf(3,2,1),                         bitsOf(1,2,3)),
        Glyph("Past",          intArrayOf(0,2,3,1),                       bitsOf(0,1,2,3)),
        Glyph("Distance",      intArrayOf(4,0,1),                         bitsOf(0,1,4)),
        Glyph("See",           intArrayOf(4,2),                           bitsOf(2,4)),
        Glyph("Advance",       intArrayOf(4,2,1),                         bitsOf(1,2,4)),
        Glyph("Deteriorate",   intArrayOf(2,5,3,1),                       bitsOf(1,2,3,5)),
        Glyph("Before",        intArrayOf(0,2,5,3,1,0),                   bitsOf(0,1,2,3,5)),
        Glyph("Recharge",      intArrayOf(4,0,2,5,4),                     bitsOf(0,2,4,5)),
        Glyph("Path",          intArrayOf(4,5,3,1),                       bitsOf(1,3,4,5)),
        Glyph("Evolution",     intArrayOf(4,5,2,3),                       bitsOf(2,3,4,5)),
        Glyph("Lead",          intArrayOf(4,0,1,3,6),                     bitsOf(0,1,3,4,6)),
        Glyph("Nourish",       intArrayOf(5,3,1,6,5),                     bitsOf(1,3,5,6)),
        Glyph("Clear",         intArrayOf(4,5,6),                         bitsOf(4,5,6)),
        Glyph("Danger",        intArrayOf(4,2,5,6),                       bitsOf(2,4,5,6)),
        Glyph("Interrupt",     intArrayOf(4,5,2,0,1,3,5,6),               bitsOf(0,1,2,3,4,5,6)),
        Glyph("Pursue",        intArrayOf(0,2,4,7),                       bitsOf(0,2,4,7)),
        Glyph("Question",      intArrayOf(4,7,2,3),                       bitsOf(2,3,4,7)),
        Glyph("Mystery",       intArrayOf(0,2,4,7,2,3),                   bitsOf(0,2,3,4,7)),
        Glyph("Together",      intArrayOf(5,2,7,5,3,1),                   bitsOf(1,2,3,5,7)),
        Glyph("Victory",       intArrayOf(4,2,6,7,4),                     bitsOf(2,4,6,7)),
        Glyph("Knowledge",     intArrayOf(2,5,7,6,2),                     bitsOf(2,5,6,7)),
        Glyph("Easy",          intArrayOf(7,5,3,6),                       bitsOf(3,5,6,7)),
        Glyph("NZeer",         intArrayOf(6,5,4,7,5,2,4),                 bitsOf(2,4,5,6,7)),
        Glyph("Data",          intArrayOf(4,7,5,3,6),                     bitsOf(3,4,5,6,7)),
        Glyph("Resistance",    intArrayOf(7,2,4,5,6,3),                   bitsOf(2,3,4,5,6,7)),
        Glyph("Simple",        intArrayOf(3,8),                           bitsOf(3,8)),
        Glyph("L",             intArrayOf(2,3,8),                         bitsOf(2,3,8)),
        Glyph("Courage",       intArrayOf(1,2,3,8),                       bitsOf(1,2,3,8)),
        Glyph("More",          intArrayOf(3,5,8),                         bitsOf(3,5,8)),
        Glyph("Adapt",         intArrayOf(0,3,5,8),                       bitsOf(0,3,5,8)),
        Glyph("Help",          intArrayOf(0,2,5,3,8),                     bitsOf(0,2,3,5,8)),
        Glyph("Open",          intArrayOf(3,8,6,3),                       bitsOf(3,6,8)),
        Glyph("Want",          intArrayOf(1,3,6,8),                       bitsOf(1,3,6,8)),
        Glyph("Begin",         intArrayOf(4,3,6,8),                       bitsOf(3,4,6,8)),
        Glyph("Not",           intArrayOf(2,7,8),                         bitsOf(2,7,8)),
        Glyph("Weak",          intArrayOf(0,2,7,8),                       bitsOf(0,2,7,8)),
        Glyph("Answer",        intArrayOf(2,7,8,5),                       bitsOf(2,5,7,8)),
        Glyph("Again",         intArrayOf(8,7,5,3,2,1),                   bitsOf(1,2,3,5,7,8)),
        Glyph("Human",         intArrayOf(2,7,8,6,3,2),                   bitsOf(2,3,6,7,8)),
        Glyph("Soul",          intArrayOf(7,5,6,8,7),                     bitsOf(5,6,7,8)),
        Glyph("Link",          intArrayOf(0,9),                           bitsOf(0,9)),
        Glyph("Escape",        intArrayOf(4,9,7,2,3),                     bitsOf(2,3,4,7,9)),
        Glyph("Breathe",       intArrayOf(0,2,5,7,9),                     bitsOf(0,2,5,7,9)),
        Glyph("Create",        intArrayOf(9,7,5,3,1),                     bitsOf(1,3,5,7,9)),
        Glyph("Liberate",      intArrayOf(4,9,7,5,2,1),                   bitsOf(1,2,4,5,7,9)),
        Glyph("Journey",       intArrayOf(9,7,5,2,0,1,6),                 bitsOf(0,1,2,5,6,7,9)),
        Glyph("Abandon",       intArrayOf(9,7,5,3,1,6),                   bitsOf(1,3,5,6,7,9)),
        Glyph("Chaos",         intArrayOf(1,0,4,9,7,5,3,6),               bitsOf(0,1,3,4,5,6,7,9)),
        Glyph("Lose",          intArrayOf(9,8),                           bitsOf(8,9)),
        Glyph("Use",           intArrayOf(9,8,5),                         bitsOf(5,8,9)),
        Glyph("Message",       intArrayOf(9,8,5,2,1),                     bitsOf(1,2,5,8,9)),
        Glyph("Save",          intArrayOf(9,8,5,3),                       bitsOf(3,5,8,9)),
        Glyph("Worth",         intArrayOf(0,3,5,8,9),                     bitsOf(0,3,5,8,9)),
        Glyph("Capture",       intArrayOf(9,8,5,3,1,6),                   bitsOf(1,3,5,6,8,9)),
        Glyph("End",           intArrayOf(4,9,8,6,5,4),                   bitsOf(4,5,6,8,9)),
        Glyph("Fear",          intArrayOf(9,8,7,2),                       bitsOf(2,7,8,9)),
        Glyph("Hide",          intArrayOf(2,7,9,8,3),                     bitsOf(2,3,7,8,9)),
        Glyph("Civilization",  intArrayOf(0,2,3,8,7,9),                   bitsOf(0,2,3,7,8,9)),
        Glyph("Avoid",         intArrayOf(0,4,7,9,8),                     bitsOf(0,4,7,8,9)),
        Glyph("Improve",       intArrayOf(9,7,5,8),                       bitsOf(5,7,8,9)),
        Glyph("Difficult",     intArrayOf(9,7,8,5,3),                     bitsOf(3,5,7,8,9)),
        Glyph("Self",          intArrayOf(1,6,10),                        bitsOf(1,6,10)),
        Glyph("Safety",        intArrayOf(1,2,7,10),                      bitsOf(1,2,7,10)),
        Glyph("Retreat",       intArrayOf(4,7,10),                        bitsOf(4,7,10)),
        Glyph("Attack",        intArrayOf(1,2,4,7,10),                    bitsOf(1,2,4,7,10)),
        Glyph("Osiris",        intArrayOf(4,2,7,5,2,1,10,7,4),            bitsOf(1,2,4,5,7,10)),
        Glyph("Ignore",        intArrayOf(8,10),                          bitsOf(8,10)),
        Glyph("Stability",     intArrayOf(1,3,8,10),                      bitsOf(1,3,8,10)),
        Glyph("Consequence",   intArrayOf(0,2,3,8,10),                    bitsOf(0,2,3,8,10)),
        Glyph("Destroy",       intArrayOf(0,2,5,8,10),                    bitsOf(0,2,5,8,10)),
        Glyph("Die",           intArrayOf(1,3,5,8,10),                    bitsOf(1,3,5,8,10)),
        Glyph("Barrier",       intArrayOf(4,5,8,10),                      bitsOf(4,5,8,10)),
        Glyph("Share",         intArrayOf(10,8,3,1,6),                    bitsOf(1,3,6,8,10)),
        Glyph("Restraint",     intArrayOf(0,2,5,8,10,6),                  bitsOf(0,2,5,6,8,10)),
        Glyph("Balance",       intArrayOf(4,5,3,1,6,10,8,5),              bitsOf(1,3,4,5,6,8,10)),
        Glyph("New",           intArrayOf(7,8,10),                        bitsOf(7,8,10)),
        Glyph("Shapers",       intArrayOf(1,3,2,4,7,8,10),                bitsOf(1,2,3,4,7,8,10)),
        Glyph("React",         intArrayOf(7,2,5,8,10),                    bitsOf(2,5,7,8,10)),
        Glyph("Separate",      intArrayOf(0,2,3,5,7,8,10),                bitsOf(0,2,3,5,7,8,10)),
        Glyph("Harm",          intArrayOf(5,7,4,2,5,8,10),                bitsOf(2,4,5,7,8,10)),
        Glyph("Perspective",   intArrayOf(1,3,5,7,4,2,5,8,10),            bitsOf(1,2,3,4,5,7,8,10)),
        Glyph("Destination",   intArrayOf(9,10,6),                        bitsOf(6,9,10)),
        Glyph("Discover",      intArrayOf(9,10,6,1),                      bitsOf(1,6,9,10)),
        Glyph("All",           intArrayOf(4,0,1,6,10,9,4),                bitsOf(0,1,4,6,9,10)),
        Glyph("ClearAll",      intArrayOf(4,0,1,6,10,9,4,5,6),            bitsOf(0,1,4,5,6,9,10)),
        Glyph("Toast",         intArrayOf(0,9,7,10,1,2,0),                bitsOf(0,1,2,7,9,10)),
        Glyph("Follow",        intArrayOf(4,7,9,10),                      bitsOf(4,7,9,10)),
        Glyph("Rebel",         intArrayOf(0,3,5,7,9,10),                  bitsOf(0,3,5,7,9,10)),
        Glyph("Heart",         intArrayOf(0,2,5,7,9,10,6,1,0),            bitsOf(0,1,2,5,6,7,9,10)),
        Glyph("Enlightened",   intArrayOf(2,7,5,2,4,9,10,6),              bitsOf(2,4,5,6,7,9,10)),
        Glyph("Contemplate",   intArrayOf(7,5,2,3,6,10,9,4),              bitsOf(2,3,4,5,6,7,9,10)),
        Glyph("Potential",     intArrayOf(4,5,8,10,9),                    bitsOf(4,5,8,9,10)),
        Glyph("OpenAll",       intArrayOf(6,3,8,6,1,0,4,9,10,6),          bitsOf(0,1,3,4,6,8,9,10)),
        Glyph("Future",        intArrayOf(9,7,8,10),                      bitsOf(7,8,9,10)),
        Glyph("Portal",        intArrayOf(0,2,7,9,10,8,3,1,0),            bitsOf(0,1,2,3,7,8,9,10)),
        Glyph("Legacy",        intArrayOf(1,3,2,0,4,9,7,8,10),            bitsOf(0,1,2,3,4,7,8,9,10)),
        Glyph("After",         intArrayOf(9,7,5,8,10,9),                  bitsOf(5,7,8,9,10)),
        Glyph("Technology",    intArrayOf(9,7,5,3,2,5,8,10),              bitsOf(2,3,5,7,8,9,10)),
        Glyph("Shield",        intArrayOf(2,3,6,8,7,4,2),                 bitsOf(2,3,4,6,7,8)),

        Glyph("Impure",        intArrayOf(5,2,3,5,6),                     bitsOf(2,3,5,6)),
        Glyph("Mind",          intArrayOf(2,5,6,3,2),                     bitsOf(2,3,5,6)),

        Glyph("Body",          intArrayOf(2,7,5,2),                       bitsOf(2,5,7)),
        Glyph("Less",          intArrayOf(2,5,7),                         bitsOf(2,5,7)),

        Glyph("Complex",       intArrayOf(7,2,5,3),                       bitsOf(2,3,5,7)),
        Glyph("Imperfect",     intArrayOf(5,2,3,5,7,3),                   bitsOf(2,3,5,7)),

        Glyph("I",             intArrayOf(2,6,7,2),                       bitsOf(2,6,7)),
        Glyph("Us",            intArrayOf(2,7,6),                         bitsOf(2,6,7)),
        Glyph("Me",            intArrayOf(2,7,6,2),                       bitsOf(2,6,7)),

        Glyph("You",           intArrayOf(4,3,8,4),                       bitsOf(3,4,8)),
        Glyph("Them",          intArrayOf(4,3,8),                         bitsOf(3,4,8)),

        Glyph("Change",        intArrayOf(3,5,6,8),                       bitsOf(3,5,6,8)),
        Glyph("Have",          intArrayOf(8,5,3,6),                       bitsOf(3,5,6,8)),

        Glyph("Equal",         intArrayOf(3,2,7,8),                       bitsOf(2,3,7,8)),
        Glyph("Strong",        intArrayOf(2,7,8,3,2),                     bitsOf(2,3,7,8)),
        Glyph("Present",       intArrayOf(2,3,8,7),                       bitsOf(2,3,7,8)),
        Glyph("Now",           intArrayOf(2,3,8,7),                       bitsOf(2,3,7,8)),

        Glyph("N",             intArrayOf(2,3,5,7,8),                     bitsOf(2,3,5,7,8)),
        Glyph("Lie",           intArrayOf(5,7,8,5,2,3),                   bitsOf(2,3,5,7,8)),
        Glyph("Seek",          intArrayOf(5,7,2,3,8),                     bitsOf(2,3,5,7,8)),
        Glyph("Search",        intArrayOf(5,7,2,3,8),                     bitsOf(2,3,5,7,8)),
        Glyph("Truth",         intArrayOf(2,5,8,7,5,3,2),                 bitsOf(2,3,5,7,8)),
        Glyph("XM",            intArrayOf(2,7,8,5,3,2),                   bitsOf(2,3,5,7,8)),
        Glyph("_3",            intArrayOf(2,7,5,8,3),                     bitsOf(2,3,5,7,8)),

        Glyph("Failure",       intArrayOf(4,5,7,8),                       bitsOf(4,5,7,8)),
        Glyph("Pure",          intArrayOf(4,5,7,8,5),                     bitsOf(4,5,7,8)),

        Glyph("Destiny",       intArrayOf(2,5,7,8,3,6),                   bitsOf(2,3,5,6,7,8)),
        Glyph("Presence",      intArrayOf(3,2,5,7,8,3,6,8,3),             bitsOf(2,3,5,6,7,8)),
        Glyph("Key",           intArrayOf(6,5,2,3,5,7,8,5),               bitsOf(2,3,5,6,7,8)),

        Glyph("Harmony",       intArrayOf(4,2,5,3,6,8,5,7,4),             bitsOf(2,3,4,5,6,7,8)),
        Glyph("Speed",         intArrayOf(7,4,2,5,8,6,3),                 bitsOf(2,3,4,5,6,7,8)),

        Glyph("Intelligence",  intArrayOf(9,7,5,2,3,1),                   bitsOf(1,2,3,5,7,9)),
        Glyph("LiveAgain",     intArrayOf(9,7,5,3,2,1),                   bitsOf(1,2,3,5,7,9)),

        Glyph("Defend",        intArrayOf(0,3,6,8,9),                     bitsOf(0,3,6,8,9)),
        Glyph("Field",         intArrayOf(0,9,8,6,3,0),                   bitsOf(0,3,6,8,9)),

        Glyph("Conflict",      intArrayOf(1,2,3,8,7,10),                  bitsOf(1,2,3,7,8,10)),
        Glyph("Nature",        intArrayOf(1,3,2,7,8,10),                  bitsOf(1,2,3,7,8,10)),

        Glyph("Nemesis",       intArrayOf(0,9,7,5,3,1,10,8,5,2,0),        bitsOf(0,1,2,3,5,7,8,9,10)),
        Glyph("Thought",       intArrayOf(3,1,0,2,5,8,10,9,7),            bitsOf(0,1,2,3,5,7,8,9,10)),
        Glyph("Idea",          intArrayOf(7,9,10,8,5,2,0,1,3),            bitsOf(0,1,2,3,5,7,8,9,10)),
        Glyph("Refresh",       intArrayOf(5,7,9,10,8,5,2,0,1,3,5),        bitsOf(0,1,2,3,5,7,8,9,10)),

        Glyph("Star",          intArrayOf(4,5,2,0,2,5,3,1,3,5,6,5,8,10,8,5,7,9,7,5), bitsOf(0,1,2,3,4,5,6,7,8,9,10)),
        Glyph("Unbounded",     intArrayOf(5,7,2,3,8,9,4,0,1,6,10),        bitsOf(0,1,2,3,4,5,6,7,8,9,10)),
    )

    private var _importedGlyphs: List<Glyph>? = null
    private var _importedByBitset: Map<Int, List<Glyph>>? = null

    fun applyImport(imported: List<Glyph>?) {
        _importedGlyphs   = imported
        _importedByBitset = imported?.groupBy { it.bitset }
    }

    val glyphs: List<Glyph> get() = _importedGlyphs ?: _glyphs

    private val _builtinByBitset: Map<Int, List<Glyph>> by lazy { _glyphs.groupBy { it.bitset } }
    private val byBitset: Map<Int, List<Glyph>> get() = _importedByBitset ?: _builtinByBitset

    fun improve(bitmap: Bitmap, glyph: Glyph, detector: GlyphDetector): Glyph? {
        val candidates = byBitset[glyph.bitset] ?: return glyph
        if (candidates.size <= 1) return glyph

        return when (glyph.bitset) {

            bitsOf(2,3,5,6) ->
                if (detector.isConnected(bitmap, 3, 6)) find("Mind") else find("Impure")

            bitsOf(2,5,7) ->
                if (detector.isConnected(bitmap, 2, 7)) find("Body") else find("Less")

            bitsOf(2,3,5,7) ->
                if (detector.isConnected(bitmap, 3, 2)) find("Imperfect") else find("Complex")

            bitsOf(2,6,7) -> {
                val c26 = detector.isConnected(bitmap, 2, 6)
                val c27 = detector.isConnected(bitmap, 2, 7)
                when {
                    c26 && c27 -> find("Me")
                    c26        -> find("I")
                    else       -> find("Us")
                }
            }

            bitsOf(3,4,8) ->
                if (detector.isConnected(bitmap, 4, 8)) find("You") else find("Them")

            bitsOf(3,5,6,8) ->
                if (detector.isConnected(bitmap, 8, 6)) find("Change") else find("Have")

            bitsOf(2,3,7,8) -> {
                val c27 = detector.isConnected(bitmap, 2, 7)
                val c38 = detector.isConnected(bitmap, 3, 8)
                when {
                    c27 && c38 -> find("Strong")
                    c27        -> find("Equal")
                    c38        -> find("Present")
                    else       -> null
                }
            }

            bitsOf(2,3,5,7,8) -> {
                val c27 = detector.isConnected(bitmap, 2, 7)
                val c35 = detector.isConnected(bitmap, 3, 5)
                when {
                    c27 && c35 -> find("XM")
                    c27        -> if (detector.isConnected(bitmap, 2, 3)) find("Seek") else find("_3")
                    c35        -> find("Truth")
                    detector.isConnected(bitmap, 5, 7) -> find("Lie")
                    else       -> find("N")
                }
            }

            bitsOf(4,5,7,8) ->
                if (detector.isConnected(bitmap, 5, 8)) find("Pure") else find("Failure")

            bitsOf(2,3,5,6,7,8) -> {
                val c32 = detector.isConnected(bitmap, 3, 2)
                val c36 = detector.isConnected(bitmap, 3, 6)
                when {
                    !c32       -> find("Destiny")
                    c36        -> find("Presence")
                    else       -> find("Key")
                }
            }

            bitsOf(2,3,4,5,6,7,8) ->
                if (detector.isConnected(bitmap, 3, 5)) find("Harmony") else find("Speed")

            bitsOf(1,2,3,5,7,9) ->
                if (detector.isConnected(bitmap, 2, 5)) find("Intelligence") else find("LiveAgain")

            bitsOf(0,3,6,8,9) ->
                if (detector.isConnected(bitmap, 0, 9)) find("Field") else find("Defend")

            bitsOf(1,2,3,7,8,10) ->
                if (detector.isConnected(bitmap, 1, 2)) find("Conflict") else find("Nature")

            bitsOf(0,1,2,3,5,7,8,9,10) -> when {
                detector.isConnected(bitmap, 0, 9) -> find("Nemesis")
                detector.isConnected(bitmap, 5, 7) ||
                    detector.isConnected(bitmap, 3, 5) -> find("Refresh")
                else -> find("Thought")
            }

            bitsOf(0,1,2,3,4,5,6,7,8,9,10) ->
                if (detector.isConnected(bitmap, 0, 1)) find("Unbounded") else find("Star")

            else -> glyph
        }
    }

    private fun find(name: String): Glyph? = glyphs.firstOrNull { it.name == name }
}
