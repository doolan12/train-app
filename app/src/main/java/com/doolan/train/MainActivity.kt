package com.doolan.train

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import com.doolan.train.data.ProfileStore
import com.doolan.train.ui.MacroScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = ProfileStore(applicationContext)
        setContent {
            MaterialTheme {
                MacroScreen(store)
            }
        }
    }
}
