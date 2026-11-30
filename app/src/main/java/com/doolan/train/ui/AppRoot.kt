@file:OptIn(ExperimentalLayoutApi::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.ExerciseLibrary
import com.doolan.train.training.ExerciseRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Tab(val label: String, @androidx.annotation.DrawableRes val icon: Int)

private val TABS = listOf(
    Tab("Week", ForgeIcons.WEEK),
    Tab("Lift", ForgeIcons.LIFT),
    Tab("Run", ForgeIcons.RUN),
    Tab("History", ForgeIcons.HISTORY),
    Tab("Food", ForgeIcons.FOOD),
)

@Composable
fun AppRoot(profileStore: ProfileStore, trainingStore: TrainingStore) {
    val context = LocalContext.current
    val repo by produceState<ExerciseRepo?>(initialValue = null) {
        value = withContext(Dispatchers.Default) {
            val text = context.assets.open("exercises.json").bufferedReader().use { it.readText() }
            ExerciseRepo(ExerciseLibrary.parse(text))
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Back on another tab returns to Week; back on Week leaves the app as normal.
    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(androidx.compose.ui.res.painterResource(t.icon), contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            when (tab) {
                0 -> WeekScreen(trainingStore, profileStore) { tab = it }
                TAB_LIFT -> TrainScreen(trainingStore, profileStore, repo)
                TAB_RUN -> RunScreen(trainingStore)
                3 -> HistoryScreen(trainingStore, repo)
                else -> FoodScreen(profileStore, trainingStore)
            }
        }
    }
}
