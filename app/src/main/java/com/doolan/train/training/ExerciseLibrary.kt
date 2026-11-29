package com.doolan.train.training

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

object ExerciseLibrary {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun parse(text: String): List<Exercise> =
        json.decodeFromString(ListSerializer(Exercise.serializer()), text)
}

/** Lookup helpers over the bundled exercise list. */
class ExerciseRepo(val all: List<Exercise>) {
    private val byId = all.associateBy { it.id }

    fun get(id: String): Exercise? = byId[id]

    fun name(id: String): String = byId[id]?.name ?: id.replace('_', ' ')

    /** Lifting exercises that share the main muscle of [id], for swapping. */
    fun alternatives(id: String): List<Exercise> {
        val muscle = byId[id]?.primaryMuscles?.firstOrNull() ?: return emptyList()
        return all.filter {
            it.id != id && muscle in it.primaryMuscles && it.category in LIFTING_CATEGORIES
        }.sortedBy { it.name }
    }

    companion object {
        val LIFTING_CATEGORIES = setOf("strength", "powerlifting", "olympic weightlifting")
    }
}
