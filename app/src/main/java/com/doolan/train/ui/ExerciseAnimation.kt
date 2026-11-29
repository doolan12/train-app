package com.doolan.train.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.doolan.train.training.Exercise
import com.doolan.train.training.ExerciseImages
import kotlinx.coroutines.delay

/** Flips between the start and end photos once a second, like a simple animation. */
@Composable
fun ExerciseAnimation(exercise: Exercise, modifier: Modifier = Modifier) {
    val uris = remember(exercise.id) { exercise.images.map { ExerciseImages.uri(exercise.id, it) } }
    if (uris.isEmpty()) return

    var frame by remember(exercise.id) { mutableIntStateOf(0) }
    LaunchedEffect(exercise.id, uris.size) {
        while (uris.size > 1) {
            delay(1000)
            frame = (frame + 1) % uris.size
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp)),
    ) {
        // Both photos are loaded and stacked so switching doesn't flicker.
        uris.forEachIndexed { i, uri ->
            AsyncImage(
                model = uri,
                contentDescription = if (i == frame) "${exercise.name}, step ${i + 1}" else null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (i == frame) 1f else 0f),
            )
        }
    }
}
