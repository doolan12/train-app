package com.doolan.train.data

import com.doolan.train.training.LiftGoal
import com.doolan.train.training.Program
import com.doolan.train.training.ProgramGenerator
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackupTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val program = ProgramGenerator.generate(LiftGoal.STRENGTH, 3, LocalDate.of(2026, 11, 29))

    private fun backupWith(files: Map<String, String>) = Backup.encode(
        BackupFile(
            createdAt = "2026-11-29T14:50",
            files = files,
            prefs = mapOf("train_prefs" to mapOf("age" to PrefValue("int", "34"))),
        ),
    )

    @Test
    fun goodBackupPassesTheCheck() {
        val text = backupWith(
            mapOf(
                "program.json" to json.encodeToString(Program.serializer(), program),
                "sessions.json" to "[]",
                "runs.json" to "[]",
                "food_log.json" to "[]",
            ),
        )
        assertNull(Backup.check(text))
        assertEquals(program, json.decodeFromString(Program.serializer(), Backup.parse(text).files.getValue("program.json")))
        assertEquals("29 Nov 2026, 2:50pm", Backup.describe(text))
    }

    @Test
    fun damagedPartsAreRejected() {
        val text = backupWith(mapOf("sessions.json" to "{not json"))
        val problem = Backup.check(text)
        assertNotNull(problem)
        assertTrue(problem!!.contains("sessions.json"))
    }

    @Test
    fun otherFilesAreRejected() {
        assertNotNull(Backup.check("hello"))
        assertNotNull(Backup.check("""{"app":"other","createdAt":"x","files":{},"prefs":{}}"""))
        assertNotNull(Backup.check("""{"app":"train","version":99,"createdAt":"x","files":{},"prefs":{}}"""))
    }

    @Test
    fun usdaKeyIsLeftOut() {
        val values = Backup.prefsToValues("food_prefs", mapOf("usda_key" to "secret", "other" to "x"))
        assertFalse("usda_key" in values)
        assertTrue("other" in values)
    }

    @Test
    fun settingTypesSurviveTheRoundTrip() {
        val original = mapOf("age" to 34, "height" to 180.5f, "use_custom" to true, "sex" to "MALE", "big" to 5_000_000_000L)
        val back = Backup.valuesToTyped(Backup.prefsToValues("train_prefs", original))
        assertEquals(original, back)
    }
}
