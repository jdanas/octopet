package com.octopet.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        error("deliberate launch crash test")
        enableEdgeToEdge()
        val store = DataStorePetStore(applicationContext)
        setContent { OctopetApp(store) }
    }
}
