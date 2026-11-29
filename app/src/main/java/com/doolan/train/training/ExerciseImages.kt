package com.doolan.train.training

import java.net.URLEncoder

/**
 * Where an exercise's start/end photos come from.
 * Programme exercises are built into the app; anything else loads online
 * (and the image loader keeps a copy on the phone after the first time).
 */
object ExerciseImages {
    const val ASSET_FOLDER = "exercise-images"
    private const val REMOTE_BASE =
        "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/"

    private val bundledIds: Set<String> by lazy { ProgramGenerator.allTemplateIds() }

    fun isBundled(exerciseId: String): Boolean = exerciseId in bundledIds

    /** [path] is from the exercise list, e.g. "Hack_Squat/0.jpg". */
    fun uri(exerciseId: String, path: String): String =
        if (isBundled(exerciseId)) "file:///android_asset/$ASSET_FOLDER/$path" else REMOTE_BASE + path

    /** Opens YouTube (app or website) on a search for the exercise. */
    fun videoSearchUrl(exerciseName: String): String =
        "https://www.youtube.com/results?search_query=" +
            URLEncoder.encode("$exerciseName exercise how to", "UTF-8")
}
