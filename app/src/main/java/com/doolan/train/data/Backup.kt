package com.doolan.train.data

import android.content.Context
import com.doolan.train.food.FoodEntry
import com.doolan.train.training.Draft
import com.doolan.train.training.Program
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunProgram
import com.doolan.train.training.Session
import com.doolan.train.training.WeekPlan
import com.doolan.train.training.WeightLog
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Serializable
data class PrefValue(val type: String, val value: String)

@Serializable
data class BackupFile(
    val app: String = Backup.APP_ID,
    val version: Int = Backup.VERSION,
    /** Local date-time, e.g. 2026-11-29T14:50 */
    val createdAt: String,
    val files: Map<String, String>,
    val prefs: Map<String, Map<String, PrefValue>>,
)

/** One file with everything in the app, to keep safe or move to a new phone. */
object Backup {
    const val APP_ID = "train"
    const val VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** Each data file and the shape it must have. */
    private val FILES: Map<String, KSerializer<*>> = linkedMapOf(
        "program.json" to Program.serializer(),
        "sessions.json" to ListSerializer(Session.serializer()),
        "draft.json" to Draft.serializer(),
        "run_program.json" to RunProgram.serializer(),
        "runs.json" to ListSerializer(RunLog.serializer()),
        "week_plan.json" to WeekPlan.serializer(),
        "food_log.json" to ListSerializer(FoodEntry.serializer()),
        "weights.json" to ListSerializer(WeightLog.serializer()),
        "tracks.json" to ListSerializer(com.doolan.train.track.Track.serializer()),
        "routes.json" to ListSerializer(com.doolan.train.route.SavedRoute.serializer()),
        "segments.json" to ListSerializer(com.doolan.train.track.Segment.serializer()),
        "gyms.json" to ListSerializer(com.doolan.train.training.GymProfile.serializer()),
        "measurements.json" to ListSerializer(com.doolan.train.training.Measurement.serializer()),
        "notes.json" to kotlinx.serialization.builtins.MapSerializer(
            kotlinx.serialization.serializer<String>(),
            com.doolan.train.training.ExerciseNote.serializer(),
        ),
    )

    private val PREFS = listOf("train_prefs", "food_prefs", "reminder_prefs")

    /** Settings left out of backups: your private USDA key. */
    val EXCLUDED: Map<String, Set<String>> = mapOf("food_prefs" to setOf("usda_key", "fatsecret_key", "fatsecret_secret"))

    // ---- Android side ----

    fun create(context: Context, now: LocalDateTime = LocalDateTime.now()): String {
        val files = FILES.keys.mapNotNull { name ->
            val f = File(context.filesDir, name)
            if (f.exists()) name to f.readText() else null
        }.toMap()
        val prefs = PREFS.associateWith { name ->
            prefsToValues(name, context.getSharedPreferences(name, Context.MODE_PRIVATE).all)
        }
        return encode(BackupFile(createdAt = now.format(STAMP), files = files, prefs = prefs))
    }

    /** Replaces everything in the app with the backup. Call [check] first. */
    fun restore(context: Context, text: String) {
        val backup = parse(text)
        FILES.keys.forEach { name ->
            val f = File(context.filesDir, name)
            val content = backup.files[name]
            if (content == null) f.delete() else f.writeText(content)
        }
        PREFS.forEach { name ->
            val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val excluded = EXCLUDED[name].orEmpty()
            val keep = excluded.associateWith { sp.all[it] }
            val editor = sp.edit().clear()
            valuesToTyped(backup.prefs[name].orEmpty()).forEach { (key, value) ->
                if (key in excluded) return@forEach
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                }
            }
            keep.forEach { (key, value) -> if (value is String) editor.putString(key, value) }
            editor.commit()
        }
    }

    // ---- Pure parts (tested without a phone) ----

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    fun encode(b: BackupFile): String = json.encodeToString(BackupFile.serializer(), b)

    fun parse(text: String): BackupFile = json.decodeFromString(BackupFile.serializer(), text)

    /** Returns a plain-English problem, or null if the backup is good to restore. */
    fun check(text: String): String? {
        val backup = runCatching { parse(text) }.getOrNull()
            ?: return "That file isn't a Forge backup."
        if (backup.app != APP_ID) return "That file isn't a Forge backup."
        if (backup.version > VERSION) return "That backup is from a newer version of the app. Update the app first."
        backup.files.forEach { (name, content) ->
            val serializer = FILES[name] ?: return@forEach
            val ok = runCatching { json.decodeFromString(serializer, content) }.isSuccess
            if (!ok) return "Part of that backup ($name) is damaged, so nothing was restored."
        }
        return null
    }

    /** Human-readable date the backup was made, e.g. "29 Nov 2026, 2:50pm". */
    fun describe(text: String): String {
        val created = runCatching { LocalDateTime.parse(parse(text).createdAt, STAMP) }.getOrNull()
            ?: return "an unknown date"
        return created.format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mma")).replace("AM", "am").replace("PM", "pm")
    }

    fun prefsToValues(prefsName: String, all: Map<String, *>): Map<String, PrefValue> =
        all.mapNotNull { (key, value) ->
            if (key in EXCLUDED[prefsName].orEmpty()) return@mapNotNull null
            val pv = when (value) {
                is Boolean -> PrefValue("bool", value.toString())
                is Int -> PrefValue("int", value.toString())
                is Long -> PrefValue("long", value.toString())
                is Float -> PrefValue("float", value.toString())
                is String -> PrefValue("string", value)
                else -> null
            }
            pv?.let { key to it }
        }.toMap()

    fun valuesToTyped(values: Map<String, PrefValue>): Map<String, Any> =
        values.mapNotNull { (key, pv) ->
            val v: Any? = when (pv.type) {
                "bool" -> pv.value.toBooleanStrictOrNull()
                "int" -> pv.value.toIntOrNull()
                "long" -> pv.value.toLongOrNull()
                "float" -> pv.value.toFloatOrNull()
                "string" -> pv.value
                else -> null
            }
            v?.let { key to it }
        }.toMap()
}
