package com.doolan.train

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.reminders.WeeklyReminder
import com.doolan.train.ui.AppRoot
import com.doolan.train.ui.theme.ForgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = ProfileStore(applicationContext)
        val trainingStore = TrainingStore(applicationContext)
        WeeklyReminder.ensureScheduled(applicationContext)
        setContent {
            ForgeTheme {
                AppRoot(store, trainingStore)
            }
        }
    }
}
