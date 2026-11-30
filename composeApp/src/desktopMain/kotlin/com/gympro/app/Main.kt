package com.gympro.app

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gympro.app.di.appModule
import com.gympro.data.dataModule
import com.gympro.data.platformDataModule
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

fun main() = application {
    if (GlobalContext.getOrNull() == null) {
        startKoin {
            modules(platformDataModule(), dataModule(), appModule())
        }
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = "مدیریت باشگاه بدنسازی",
        state = rememberWindowState(width = 1280.dp, height = 820.dp),
    ) {
        App()
    }
}
