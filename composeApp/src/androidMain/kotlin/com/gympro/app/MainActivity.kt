package com.gympro.app

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.gympro.app.di.appModule
import com.gympro.app.platform.AndroidMediaBridge
import com.gympro.data.dataModule
import com.gympro.data.platformDataModule
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val openImageLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            AndroidMediaBridge.onUriPicked(uri)
        }
        AndroidMediaBridge.register(applicationContext, openImageLauncher)

        if (GlobalContext.getOrNull() == null) {
            val appContext = applicationContext
            startKoin {
                modules(
                    module { single<Context> { appContext } },
                    platformDataModule(),
                    dataModule(),
                    appModule(),
                )
            }
        }
        setContent {
            App()
        }
    }
}
