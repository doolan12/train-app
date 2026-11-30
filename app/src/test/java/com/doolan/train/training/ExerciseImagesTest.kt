package com.doolan.train.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExerciseImagesTest {

    private val repo = ExerciseRepo(ExerciseLibrary.parse(File("src/main/assets/exercises.json").readText()))

    @Test
    fun everyProgrammeExerciseHasItsPhotosBuiltIn() {
        val missing = ProgramGenerator.allTemplateIds().flatMap { id ->
            val ex = repo.get(id)!!
            assertTrue("$id has no photos listed", ex.images.isNotEmpty())
            ex.images.filter { !File("src/main/assets/${ExerciseImages.ASSET_FOLDER}/$it").exists() }
        }
        assertTrue("Missing built-in photos: $missing", missing.isEmpty())
    }

    @Test
    fun programmeExercisesUseBuiltInPhotos() {
        assertEquals(
            "file:///android_asset/exercise-images/Hack_Squat/0.jpg",
            ExerciseImages.uri("Hack_Squat", "Hack_Squat/0.jpg"),
        )
    }

    @Test
    fun otherExercisesLoadOnline() {
        assertEquals(
            "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/Narrow_Stance_Leg_Press/0.jpg",
            ExerciseImages.uri("Narrow_Stance_Leg_Press", "Narrow_Stance_Leg_Press/0.jpg"),
        )
    }

    @Test
    fun videoSearchIsEncoded() {
        assertEquals(
            "https://www.youtube.com/results?search_query=Hack+Squat+exercise+how+to",
            ExerciseImages.videoSearchUrl("Hack Squat"),
        )
    }

    @Test
    fun everyEasierAndHarderExerciseIsInTheLibrary() {
        val missing = Variations.allIds().filter { repo.get(it) == null }
        assertTrue("Not in the library: $missing", missing.isEmpty())
    }

    @Test
    fun everyProgrammeExerciseHasAnEasierOrHarderVersion() {
        val without = ProgramGenerator.allTemplateIds().filter { Variations.of(it) == null }
        assertTrue("No variations for: $without", without.isEmpty())
    }

    @Test
    fun swappedExercisesPointBackTheWayTheyCame() {
        // Hack squat's harder version is the front squat, so the front squat's easier version is the hack squat.
        assertEquals("Front_Barbell_Squat", Variations.of("Hack_Squat")!!.harderId)
        assertEquals("Hack_Squat", Variations.of("Front_Barbell_Squat")!!.easierId)
        assertEquals("Goblet_Squat", Variations.of("Leg_Press")!!.easierId)
    }
}
