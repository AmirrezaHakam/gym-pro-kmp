package com.gympro.app

import androidx.compose.ui.window.ComposeUIViewController
import com.gympro.data.dataModule
import org.koin.core.context.startKoin
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    startKoin {
        modules(dataModule())
    }
    return ComposeUIViewController { App() }
}
