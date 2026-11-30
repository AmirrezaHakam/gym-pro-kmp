package com.gympro.app

import androidx.compose.ui.window.ComposeUIViewController
import com.gympro.app.di.appModule
import com.gympro.data.dataModule
import com.gympro.data.platformDataModule
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    if (GlobalContext.getOrNull() == null) {
        startKoin {
            modules(platformDataModule(), dataModule(), appModule())
        }
    }
    return ComposeUIViewController { App() }
}
