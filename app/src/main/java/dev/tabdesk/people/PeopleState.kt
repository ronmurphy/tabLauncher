package dev.tabdesk.people

import org.json.JSONException
import org.json.JSONObject

/**
 * The chat DroidACP has open, as its people link sends it (docs/people-link.md, Part 2), cleaned. It comes from another
 * app, so it's only drawn, never trusted: it decides nothing, its text is cut short and cleaned, and its names are
 * checked against `sprites.txt` when it's drawn ([PeopleShown]).
 */
class PeopleState(
    /** False for a `v` other than 1: "Needs a newer TabDesk". */
    val knownVersion: Boolean,
    /** False only while DroidACP's "Show the open chat on TabDesk's desktop" is off. */
    val sharing: Boolean,
    /** The open chat's name; null when no chat is open. */
    val chat: String?,
    val phaseId: String?,
    /** The agent's name as DroidACP shows it ("Claude"). */
    val agent: String?,
    /** The `sprites.txt` agent key for its colours. */
    val colors: String?,
    val skin: String?,
    val hair: String?,
    val hairColor: String?,
    /** Null: no letter. */
    val letter: Char?,
    /** Null: the shirt in [colors]. */
    val shirt: String?,
    val bottom: String?,
    val bottomColor: String?,
    val accessories: List<String>,
    val pose: String?,
    val words: String?,
    val detail: String?,
    val busy: Boolean,
) {
    companion object {
        const val MAX_JSON = 4096
        private const val PLAIN = "-_.,:()/+'&#…!?"
        /** Kept in a tool's title too, since commands and paths are made of them. */
        private const val COMMAND = "~\"$|<>=*@%;[]{}"

        /** [json] as DroidACP sent it; null when it's too big or broken, so the last good state stays. */
        fun parse(json: String): PeopleState? {
            if (json.length > MAX_JSON) return null
            val o = try { JSONObject(json) } catch (_: JSONException) { return null }
            val v = o.opt("v") as? Number ?: return null
            if (v.toDouble() != 1.0) return unknownVersion
            val p = o.optJSONObject("person")
            fun person(key: String) = p?.let { text(it, key, 20) }
            val accessories = p?.optJSONArray("accessories")?.let { a ->
                (0 until minOf(a.length(), 4)).mapNotNull { (a.opt(it) as? String)?.let { s -> clean(s, 20) }?.takeIf { s -> s.isNotEmpty() } }
            }.orEmpty()
            return PeopleState(
                knownVersion = true,
                sharing = o.opt("sharing") != false,
                chat = text(o, "chat", 32),
                phaseId = text(o, "phase_id", 40),
                agent = text(o, "agent", 40),
                colors = text(o, "colors", 20),
                skin = person("skin"),
                hair = person("hair"),
                hairColor = person("haircolor"),
                letter = person("letter")?.singleOrNull(),
                shirt = person("shirt"),
                bottom = person("bottom"),
                bottomColor = person("bottomcolor"),
                accessories = accessories,
                pose = text(o, "pose", 20),
                words = text(o, "words", 60),
                detail = (o.opt("detail") as? String)?.let { spaced(it, 80) }?.takeIf { it.isNotEmpty() },
                busy = o.opt("busy") == true,
            )
        }

        private val unknownVersion = PeopleState(false, true, null, null, null, null, null, null, null, null, null, null,
            null, emptyList(), null, null, null, false)

        private fun text(o: JSONObject, key: String, max: Int) = (o.opt(key) as? String)?.let { clean(it, max) }?.takeIf { it.isNotEmpty() }

        private fun allowed(c: Char) = c.isLetterOrDigit() || c == ' ' || c in PLAIN

        /** Letters, digits, spaces and plain punctuation only (no control or direction marks), at most [max] characters. */
        fun clean(s: String, max: Int) = s.filter(::allowed).trim().take(max).trim()

        /**
         * As [clean], but each character that isn't allowed becomes a space, so a tool's title still reads, and the
         * characters of commands and paths stay.
         */
        fun spaced(s: String, max: Int) =
            s.map { if (allowed(it) || it in COMMAND) it else ' ' }.joinToString("").replace(Regex(" {2,}"), " ").trim().take(max).trim()
    }
}

/** How TabDesk's link to DroidACP stands (docs/people-link.md, "When TabDesk binds"). */
enum class Reach {
    NOT_INSTALLED, TOO_OLD, NOT_RUNNING, NOT_OWN_BUILD, REFUSED,
    /** Bound, with no answer yet: a moment while a running DroidACP answers. */
    WAITING,
    CONNECTED,
}

/**
 * What the Pixel Person item draws and says, from the link's [Reach] and DroidACP's last [PeopleState]: a pose, whether
 * it's DroidACP's person (with its look and bar) or the empty room, and up to three lines.
 */
class PeopleShown(
    val pose: String,
    /** DroidACP's chat, drawn in its look with its bar; false: the room, with [message] saying why. */
    val isChat: Boolean,
    /** Line 1: the chat and the agent ("Show the chat's name"). */
    val name: String?,
    /** Line 2: what it's doing ("Show what it's doing"), or the link's own message. */
    val doing: String?,
    /** Line 3, smaller: the running tool's title ("Show what it's doing"). */
    val detail: String?,
    /** For TalkBack and the tooltip. */
    val description: String,
) {
    companion object {
        const val ROOM = "room"
        const val UNKNOWN_POSE = "laptop"

        fun of(reach: Reach, state: PeopleState?, poses: Set<String>, showName: Boolean, showDoing: Boolean): PeopleShown {
            fun room(message: String?) = PeopleShown(ROOM, false, null, message, null,
                if (message == null) "Pixel Person" else "Pixel Person: $message")
            when (reach) {
                Reach.NOT_INSTALLED -> return room("DroidACP isn't installed")
                Reach.TOO_OLD -> return room("Needs a newer DroidACP")
                Reach.NOT_RUNNING -> return room("DroidACP isn't running")
                Reach.NOT_OWN_BUILD -> return room("Not DroidACP's own build")
                Reach.REFUSED -> return room("DroidACP didn't let TabDesk see its chat")
                Reach.WAITING -> return room(null)
                Reach.CONNECTED -> {}
            }
            val s = state ?: return room(null)
            if (!s.knownVersion) return room("Needs a newer TabDesk")
            if (!s.sharing) return room("DroidACP isn't sharing its chat")
            val chat = s.chat ?: return room("No chat open in DroidACP")
            val pose = s.pose?.takeIf { it in poses } ?: UNKNOWN_POSE
            val name = if (showName) listOfNotNull(chat, s.agent).joinToString(" · ") else null
            val doing = if (showDoing) s.words else null
            val detail = if (showDoing) s.detail else null
            val said = listOfNotNull(name, doing, detail)
            return PeopleShown(pose, true, name, doing, detail,
                if (said.isEmpty()) "Pixel Person" else said.joinToString(": "))
        }
    }
}
