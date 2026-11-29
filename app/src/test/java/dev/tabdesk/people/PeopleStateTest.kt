package dev.tabdesk.people

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The people link's JSON (docs/people-link.md, Part 2) and what the Pixel Person item makes of it (Part 3). */
class PeopleStateTest {
    private val poses = setOf("sleep", "laptop", "book", "write", "paint", "empty", "room")

    private val full = """
        {"v":1, "sharing":true, "chat":"TabDesk", "phase_id":"tab-7", "agent":"Claude", "colors":"claude",
         "person":{"skin":"light","hair":"swoop","haircolor":"teal","letter":"T","shirt":"yellow","bottom":"pants",
                   "bottomcolor":"navy","accessories":["glasses","headphones"]},
         "pose":"paint", "words":"making art", "detail":"Write `app/…/sprites.txt`", "busy":true}
    """.trimIndent()

    @Test
    fun aFullStateReadsAsSent() {
        val s = PeopleState.parse(full)!!
        assertTrue(s.knownVersion)
        assertTrue(s.sharing)
        assertEquals("TabDesk", s.chat)
        assertEquals("tab-7", s.phaseId)
        assertEquals("Claude", s.agent)
        assertEquals("claude", s.colors)
        assertEquals("teal", s.hairColor)
        assertEquals('T', s.letter)
        assertEquals("yellow", s.shirt)
        assertEquals(listOf("glasses", "headphones"), s.accessories)
        assertEquals("paint", s.pose)
        assertEquals("making art", s.words)
        assertTrue(s.busy)
    }

    @Test
    fun theShirtAndLetterLeftOutMeanTheAgentsColoursAndNoLetter() {
        val s = PeopleState.parse("""{"v":1,"chat":"x","person":{"skin":"light"},"pose":"book"}""")!!
        assertNull(s.shirt)
        assertNull(s.letter)
        assertTrue(s.sharing)
        assertFalse(s.busy)
    }

    @Test
    fun aToolsTitleKeepsReadingWithItsOddCharactersAsSpaces() {
        assertEquals("Write app/…/sprites.txt", PeopleState.parse(full)!!.detail)
        assertEquals("Run ls -la ~ | grep \"x\" > out", PeopleState.spaced("Run `ls -la ~ | grep \"x\" > out`", 80))
        assertEquals("a b", PeopleState.spaced("a‮\u0000b", 80))
    }

    @Test
    fun otherTextIsCleanedAndCutShort() {
        val s = PeopleState.parse("""{"v":1,"chat":"Tab‮Desk ${"x".repeat(40)}","words":"${"w".repeat(90)}"}""")!!
        assertEquals("TabDesk " + "x".repeat(24), s.chat)
        assertEquals(60, s.words!!.length)
        assertNull(PeopleState.parse("""{"v":1,"chat":"  \u0007 "}""")!!.chat)
    }

    @Test
    fun tooBigBrokenOrWithoutAVersionIsIgnored() {
        assertNull(PeopleState.parse("""{"v":1,"chat":"${"x".repeat(PeopleState.MAX_JSON)}"}"""))
        assertNull(PeopleState.parse("""{"v":1,"chat":"""))
        assertNull(PeopleState.parse("""{"chat":"TabDesk"}"""))
        assertNull(PeopleState.parse("""[1]"""))
    }

    @Test
    fun anotherVersionNeedsANewerTabDesk() {
        val s = PeopleState.parse("""{"v":2,"chat":"TabDesk","pose":"paint"}""")!!
        assertFalse(s.knownVersion)
        val shown = PeopleShown.of(Reach.CONNECTED, s, poses, true, true)
        assertEquals(PeopleShown.ROOM, shown.pose)
        assertEquals("Needs a newer TabDesk", shown.doing)
    }

    @Test
    fun aChatShowsItsPoseAndLinesAsTheSwitchesSay() {
        val s = PeopleState.parse(full)!!
        val both = PeopleShown.of(Reach.CONNECTED, s, poses, true, true)
        assertTrue(both.isChat)
        assertEquals("paint", both.pose)
        assertEquals("TabDesk · Claude", both.name)
        assertEquals("making art", both.doing)
        assertEquals("Write app/…/sprites.txt", both.detail)
        assertEquals("TabDesk · Claude: making art: Write app/…/sprites.txt", both.description)

        val nameOnly = PeopleShown.of(Reach.CONNECTED, s, poses, true, false)
        assertNull(nameOnly.doing)
        assertNull(nameOnly.detail)
        assertEquals("TabDesk · Claude", nameOnly.description)

        val neither = PeopleShown.of(Reach.CONNECTED, s, poses, false, false)
        assertTrue(neither.isChat)
        assertNull(neither.name)
        assertEquals("Pixel Person", neither.description)
    }

    @Test
    fun anUnknownPoseIsTheLaptop() {
        val s = PeopleState.parse("""{"v":1,"chat":"x","pose":"juggle"}""")!!
        assertEquals("laptop", PeopleShown.of(Reach.CONNECTED, s, poses, true, true).pose)
    }

    @Test
    fun aChatThatIsntRunningKeepsItsNameAndChair() {
        val s = PeopleState.parse("""{"v":1,"chat":"DroidACP","pose":"empty","words":"not running"}""")!!
        val shown = PeopleShown.of(Reach.CONNECTED, s, poses, true, true)
        assertTrue(shown.isChat)
        assertEquals("empty", shown.pose)
        assertEquals("DroidACP", shown.name)
        assertEquals("not running", shown.doing)
    }

    @Test
    fun noChatOrNotSharingIsTheRoomSayingWhyEvenWithTheSwitchesOff() {
        val none = PeopleState.parse("""{"v":1,"chat":null}""")!!
        val off = PeopleState.parse("""{"v":1,"chat":null,"sharing":false}""")!!
        for (sw in listOf(true, false)) {
            val a = PeopleShown.of(Reach.CONNECTED, none, poses, sw, sw)
            assertFalse(a.isChat)
            assertEquals(PeopleShown.ROOM, a.pose)
            assertEquals("No chat open in DroidACP", a.doing)
            assertEquals("DroidACP isn't sharing its chat", PeopleShown.of(Reach.CONNECTED, off, poses, sw, sw).doing)
        }
        assertEquals("Pixel Person: No chat open in DroidACP", PeopleShown.of(Reach.CONNECTED, none, poses, false, false).description)
    }

    @Test
    fun theLinksOwnStateWinsOverAnyChat() {
        val s = PeopleState.parse(full)!!
        val said = mapOf(
            Reach.NOT_INSTALLED to "DroidACP isn't installed",
            Reach.TOO_OLD to "Needs a newer DroidACP",
            Reach.NOT_RUNNING to "DroidACP isn't running",
            Reach.NOT_OWN_BUILD to "Not DroidACP's own build",
            Reach.REFUSED to "DroidACP didn't let TabDesk see its chat",
        )
        for ((reach, words) in said) {
            val shown = PeopleShown.of(reach, s, poses, true, true)
            assertFalse(shown.isChat)
            assertEquals(PeopleShown.ROOM, shown.pose)
            assertEquals(words, shown.doing)
        }
        val waiting = PeopleShown.of(Reach.WAITING, null, poses, true, true)
        assertEquals(PeopleShown.ROOM, waiting.pose)
        assertNull(waiting.doing)
        assertNull(PeopleShown.of(Reach.CONNECTED, null, poses, true, true).doing)
    }
}
