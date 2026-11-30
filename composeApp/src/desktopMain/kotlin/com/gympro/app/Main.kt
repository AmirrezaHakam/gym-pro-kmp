package com.gympro.app

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.gympro.data.dataModule
import org.koin.core.context.startKoin

fun main() = application {
    startKoin {
        modules(dataModule())
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = "مدیریت باشگاه",
    ) {
        App()
    }
}
