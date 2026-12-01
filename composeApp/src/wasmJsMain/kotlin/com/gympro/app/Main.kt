package com.gympro.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.gympro.app.di.appModule
import com.gympro.data.dataModule
import com.gympro.data.platformDataModule
import kotlinx.browser.document
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    if (GlobalContext.getOrNull() == null) {
        startKoin {
            modules(platformDataModule(), dataModule(), appModule())
        }
    }
    val body = document.body ?: return
    ComposeViewport(body) {
        App()
    }
}
