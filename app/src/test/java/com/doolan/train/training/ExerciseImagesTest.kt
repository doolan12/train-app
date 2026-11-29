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
}
