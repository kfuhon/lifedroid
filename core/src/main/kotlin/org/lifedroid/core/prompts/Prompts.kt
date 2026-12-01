package org.lifedroid.core.prompts

import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.config.UploadProvider
import org.lifedroid.core.log.Streams

/** Facts about this installation that prompts refer to. */
data class PromptContext(
    val provider: UploadProvider,
    val rootFolder: String,
    val device: String,
    val timeZone: String,
    val enabledStreams: List<String>,
) {
    val location: String
        get() = when (provider) {
            UploadProvider.DROPBOX -> "the Dropbox folder `/${rootFolder.trim('/')}`"
            UploadProvider.NONE -> "the folder `${rootFolder.trim('/')}` (wherever I make it available to you)"
        }

    companion object {
        fun from(config: LifeDroidConfig, device: String, timeZone: String): PromptContext {
            val c = config.collectors
            val enabled = buildList {
                if (c.location.enabled) add(Streams.LOCATION.id)
                if (c.battery.enabled) add(Streams.BATTERY.id)
                if (c.appUsage.enabled) add(Streams.APP_USAGE.id)
                if (c.screen.enabled) add(Streams.SCREEN.id)
                if (c.network.enabled) add(Streams.NETWORK.id)
                if (c.steps.enabled) add(Streams.STEPS.id)
                if (c.device.enabled) add(Streams.DEVICE.id)
                if (c.system.enabled) add(Streams.SYSTEM.id)
                if (c.notifications.enabled) add(Streams.NOTIFICATIONS.id)
                if (config.collection.recordMetaEvents) add(Streams.META.id)
            }
            return PromptContext(config.upload.provider, config.upload.rootFolder, device, timeZone, enabled)
        }
    }
}

/** A ready-to-paste instruction for an AI agent that can read the LifeDroid folder. */
data class Prompt(
    val id: String,
    val title: String,
    val description: String,
    /** When the prompt is meant to be used, shown in the app. */
    val usage: String,
    private val template: (PromptContext) -> String,
) {
    fun render(context: PromptContext): String = template(context).trim() + "\n"
}

object Prompts {

    private fun PromptContext.basics() = """
My phone logs my life with LifeDroid into $location. Inside it:
- `README.md` explains the layout and every record field. Read it once before anything else.
- `$device/<yyyy>/<yyyy-MM-dd>/summary.md` is an overview of one day. Prefer it over the raw files.
- `$device/<yyyy>/<yyyy-MM-dd>/<stream>.jsonl` are the raw records (one JSON object per line, each with an ISO 8601 time `t`).
Recorded streams: ${enabledStreams.joinToString(", ")}. My time zone: $timeZone.
""".trim()

    val all: List<Prompt> = listOf(
        Prompt(
            "memory", "Remember where my life log is",
            "Tells the agent once, for its long-term memory, that this data exists and when to use it.",
            "Paste once into an agent that has persistent memory or custom instructions.",
        ) { c ->
            """
Please remember the following permanently and apply it in future conversations.

${c.basics()}

Whenever answering would benefit from knowing what I actually did — where I was, when I slept or woke up, how I spent my time, how much I used my phone or which apps, how active I was, when something happened — look it up in this folder instead of guessing or asking me. Typical cues: "yesterday", "last week", "when did I…", "how much time…", "where was I…", planning that depends on my routines.

How to look things up:
1. Work out which dates are relevant, in my time zone.
2. Read those days' `summary.md` files first. Only open `.jsonl` files when you need detail the summary lacks, and read only the streams you need.
3. Before concluding that something did not happen, check `lifedroid.jsonl` for that day: `stop`, `permission_missing` and `collector_error` events mean data is missing, not that nothing happened.
4. When you state facts from the log, mention the date and time they come from. Say when the data is incomplete.

This is private data. Do not quote raw coordinates, notification contents or Wi-Fi names back to me unless they are needed for the answer, and never share them with third parties or tools other than the ones reading this folder.
""".trimIndent()
        },
        Prompt(
            "calendar_daily", "Write yesterday into my calendar",
            "Creates calendar events for places, trips and activities from the previous day.",
            "Run daily, e.g. as a scheduled task of an agent that can read the folder and write to your calendar.",
        ) { c ->
            """
${c.basics()}

Task: turn yesterday (in my time zone) into a life log in my calendar.

1. Read yesterday's `summary.md`, then `location.jsonl` and any other streams you need.
2. Build a timeline of the day without gaps you cannot justify:
   - Each stay of 15 minutes or more becomes an event titled with the place. Resolve coordinates to a place name (use `places.md` in the root folder if it exists; otherwise reverse geocode, and prefer names like "Home" or "Office" once a pattern is clear). Put the coordinates in the description.
   - Movement between stays becomes a "Travel: A → B" event with the mode if you can infer it from speed (walk < 7 km/h, bike/run < 25 km/h, otherwise vehicle) and the distance.
   - If screen and steps data allow it, add "Sleep" for the main overnight screen-off period that overlaps with no movement.
3. Write the events to the calendar named "Life log" (create it if missing). Never touch other calendars.
4. Make the run idempotent: tag each event description with `lifedroid:<yyyy-MM-dd>` and before writing, delete existing events in "Life log" carrying yesterday's tag.
5. If the data for yesterday is missing or mostly empty, create no events and tell me why, citing `lifedroid.jsonl`.

Reply with a short list of the events you created.
""".trimIndent()
        },
        Prompt(
            "journal_daily", "Draft a daily journal entry",
            "Writes a short, factual diary entry for a day from the logs.",
            "Run daily or ask for a specific date.",
        ) { c ->
            """
${c.basics()}

Write a journal entry for {DATE, default yesterday} from my logs, in the first person, about 150–250 words.

- Describe the shape of the day: when it started and ended (first unlock, last screen-off), where I went and for how long, how I moved, how active I was.
- Mention phone use only where it was notable (unusually high, late at night, a dominant app).
- Stick to what the data shows. Do not invent feelings, people or reasons. Mark inferences as such ("probably", "looks like").
- End with a single line of three key numbers, e.g. "Steps 8,240 · Screen 3 h 10 min · 2 places".

If I keep a journal file or note you can write to, append the entry there under a heading with the date; otherwise just reply with it.
""".trimIndent()
        },
        Prompt(
            "weekly_review", "Weekly review",
            "Summarises the last seven days and compares them with the week before.",
            "Run weekly, e.g. on Sunday evening.",
        ) { c ->
            """
${c.basics()}

Review my last 7 complete days and compare them with the 7 days before.

Cover, with a small table of daily values where useful:
- Sleep window (last screen-off of the evening to first unlock of the morning), and its regularity.
- Screen time and unlocks; top 5 apps by time and how they changed.
- Steps and time spent away from my most frequent place.
- Places: new places visited, time at the usual ones.
- Anything unusual: late nights, very low activity, days with missing data (check `lifedroid.jsonl`).

Finish with three concrete, specific observations — not generic advice. Keep it under 400 words.
""".trimIndent()
        },
        Prompt(
            "places", "Build my places file",
            "Lets the agent name frequently visited locations once, so later prompts can use the names.",
            "Run once after a few weeks of data, and again when your routine changes.",
        ) { c ->
            """
${c.basics()}

Build a gazetteer of the places I spend time at.

1. Read `summary.md` for the last 30 days and collect all stays.
2. Cluster stays within ~150 m. For each cluster with at least 3 stays, record: a name, the centroid (5 decimals), a radius in meters, typical days and hours, total time.
3. Name clusters by function when the pattern is clear (overnight most days → "Home"; weekday daytime → "Work"), otherwise by reverse geocoding. Ask me about clusters you cannot name confidently instead of guessing.
4. Write the result to `places.md` in the root of the LifeDroid folder (LifeDroid never overwrites it) as a Markdown table, and tell me what you wrote.
""".trimIndent()
        },
        Prompt(
            "where_when", "Where was I / what was I doing?",
            "A template for one-off questions about a specific moment.",
            "Paste and fill in the question.",
        ) { c ->
            """
${c.basics()}

Question: {e.g. "Where was I on 2026-11-14 around 15:00, and what was I doing on my phone?"}

Answer from the logs: give the place (use `places.md` if it exists, otherwise a reverse-geocoded name plus coordinates), how long I had been there, how I got there, and any phone activity within 30 minutes of that time. State the evidence (stream, times) and say clearly if the data around that time is missing.
""".trimIndent()
        },
        Prompt(
            "screen_time", "Screen time coach",
            "Analyses phone habits and suggests specific changes.",
            "Run when you want to change your phone habits.",
        ) { c ->
            """
${c.basics()}

Analyse my phone use over the last 14 days using `app_usage.jsonl` and `screen.jsonl`.

- When during the day do I use the phone most? Show an hour-of-day profile.
- Which apps dominate, and which are used in many short sessions (compulsive checking) versus few long ones?
- How soon after waking and how close to sleeping do I pick up the phone?
- How many unlocks per day, and what typically follows an unlock?

Then propose at most three specific rules (e.g. "no {app} after 23:00 — you used it on 9 of 14 nights for 40 min on average"), each backed by numbers from the data.
""".trimIndent()
        },
        Prompt(
            "data_check", "Check my logging",
            "Finds gaps and problems in the recorded data so they can be fixed in the app.",
            "Run occasionally, or when an answer seems to be missing data.",
        ) { c ->
            """
${c.basics()}

Audit the last 7 days of LifeDroid data for completeness.

For each day and each recorded stream report: record count, the largest gap between consecutive records, and whether the gap is explained by `lifedroid.jsonl` events. Expected intervals are in `${c.device}/device.json`.

Then list the problems in order of impact with the probable cause (permission revoked, battery optimisation killing the app, location off, phone off) and what I should change in LifeDroid or in Android settings.
""".trimIndent()
        },
    )

    val byId: Map<String, Prompt> = all.associateBy { it.id }
}
