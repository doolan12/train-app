package com.doolan.train.data

import android.content.Context
import com.doolan.train.route.SavedRoute
import com.doolan.train.track.Segment
import com.doolan.train.track.Track
import com.doolan.train.training.Draft
import com.doolan.train.training.Program
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunProgram
import com.doolan.train.training.Session
import com.doolan.train.training.WeekPlan
import com.doolan.train.training.WeightLog
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Saves the programme, logged sessions and any workout in progress as JSON on the phone. */
class TrainingStore(context: Context) {
    private val dir: File = context.filesDir
    private val json = Json { ignoreUnknownKeys = true }
    private val sessionList = ListSerializer(Session.serializer())

    /** The weights programme, with your current running plan folded in so leg work fits around it. */
    fun loadProgram(): Program? = read("program.json") { json.decodeFromString(Program.serializer(), it) }
        ?.let { com.doolan.train.training.ProgramGenerator.withRunning(it, loadRunProgram()) }

    fun saveProgram(p: Program?) = write("program.json", p?.let { json.encodeToString(Program.serializer(), it) })

    fun loadSessions(): List<Session> = read("sessions.json") { json.decodeFromString(sessionList, it) } ?: emptyList()

    fun saveSessions(list: List<Session>) = write("sessions.json", json.encodeToString(sessionList, list))

    fun loadDraft(): Draft? = read("draft.json") { json.decodeFromString(Draft.serializer(), it) }

    fun saveDraft(d: Draft?) = write("draft.json", d?.let { json.encodeToString(Draft.serializer(), it) })

    private val runList = ListSerializer(RunLog.serializer())

    fun loadRunProgram(): RunProgram? =
        read("run_program.json") { json.decodeFromString(RunProgram.serializer(), it) }

    fun saveRunProgram(p: RunProgram?) =
        write("run_program.json", p?.let { json.encodeToString(RunProgram.serializer(), it) })

    fun loadRuns(): List<RunLog> = read("runs.json") { json.decodeFromString(runList, it) } ?: emptyList()

    fun saveRuns(list: List<RunLog>) = write("runs.json", json.encodeToString(runList, list))

    private val weightList = ListSerializer(WeightLog.serializer())

    fun loadWeights(): List<WeightLog> = read("weights.json") { json.decodeFromString(weightList, it) } ?: emptyList()

    fun saveWeights(list: List<WeightLog>) = write("weights.json", json.encodeToString(weightList, list))

    private val trackList = ListSerializer(Track.serializer())

    /** GPS recordings of runs, linked from RunLog.trackId. */
    fun loadTracks(): List<Track> = read("tracks.json") { json.decodeFromString(trackList, it) } ?: emptyList()

    fun saveTracks(list: List<Track>) = write("tracks.json", json.encodeToString(trackList, list))

    private val routeList = ListSerializer(SavedRoute.serializer())

    /** Routes you saved to run again. */
    fun loadRoutes(): List<SavedRoute> = read("routes.json") { json.decodeFromString(routeList, it) } ?: emptyList()

    fun saveRoutes(list: List<SavedRoute>) = write("routes.json", json.encodeToString(routeList, list))

    private val segmentList = ListSerializer(Segment.serializer())

    /** Stretches you time yourself on. */
    fun loadSegments(): List<Segment> = read("segments.json") { json.decodeFromString(segmentList, it) } ?: emptyList()

    fun saveSegments(list: List<Segment>) = write("segments.json", json.encodeToString(segmentList, list))

    private val gymList = ListSerializer(com.doolan.train.training.GymProfile.serializer())

    /** Your gyms (bar and plates). The first one is the one in use. */
    fun loadGyms(): List<com.doolan.train.training.GymProfile> =
        read("gyms.json") { json.decodeFromString(gymList, it) }?.takeIf { it.isNotEmpty() }
            ?: listOf(com.doolan.train.training.GymProfile("My gym"))

    fun saveGyms(list: List<com.doolan.train.training.GymProfile>) = write("gyms.json", json.encodeToString(gymList, list))

    private val measureList = ListSerializer(com.doolan.train.training.Measurement.serializer())

    fun loadMeasurements(): List<com.doolan.train.training.Measurement> =
        read("measurements.json") { json.decodeFromString(measureList, it) } ?: emptyList()

    fun saveMeasurements(list: List<com.doolan.train.training.Measurement>) =
        write("measurements.json", json.encodeToString(measureList, list))

    /** Progress photos, saved as photos/2026-11-30.jpg (one per day). Not in backups: too big. */
    fun photoDir(): File = File(dir, "photos").apply { mkdirs() }

    fun photos(): List<File> = photoDir().listFiles { f -> f.name.endsWith(".jpg") }.orEmpty().sortedBy { it.name }

    private val noteMap = kotlinx.serialization.builtins.MapSerializer(
        kotlinx.serialization.serializer<String>(),
        com.doolan.train.training.ExerciseNote.serializer(),
    )

    /** Your notes per exercise, and which exercises are held for time. */
    fun loadNotes(): Map<String, com.doolan.train.training.ExerciseNote> =
        read("notes.json") { json.decodeFromString(noteMap, it) } ?: emptyMap()

    fun saveNotes(map: Map<String, com.doolan.train.training.ExerciseNote>) =
        write("notes.json", json.encodeToString(noteMap, map))

    fun loadWeekPlan(): WeekPlan? = read("week_plan.json") { json.decodeFromString(WeekPlan.serializer(), it) }

    fun saveWeekPlan(p: WeekPlan?) = write("week_plan.json", p?.let { json.encodeToString(WeekPlan.serializer(), it) })

    private fun <T> read(name: String, parse: (String) -> T): T? = runCatching {
        val f = File(dir, name)
        if (f.exists()) parse(f.readText()) else null
    }.getOrNull()

    private fun write(name: String, text: String?) {
        val f = File(dir, name)
        if (text == null) {
            f.delete()
            return
        }
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) {
            f.writeText(text)
            tmp.delete()
        }
    }
}
