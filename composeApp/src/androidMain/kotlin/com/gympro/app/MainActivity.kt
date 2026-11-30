package com.gympro.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.gympro.app.di.appModule
import com.gympro.data.dataModule
import com.gympro.data.platformDataModule
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
