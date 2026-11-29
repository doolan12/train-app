package com.doolan.train

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.reminders.WeeklyReminder
import com.doolan.train.ui.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = ProfileStore(applicationContext)
        val trainingStore = TrainingStore(applicationContext)
        WeeklyReminder.ensureScheduled(applicationContext)
        setContent {
            MaterialTheme {
                AppRoot(store, trainingStore)
            }
        }
    }
}
