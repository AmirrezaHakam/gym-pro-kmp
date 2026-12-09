package com.gympro.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gympro.app.feature.auth.AuthViewModel
import com.gympro.app.feature.auth.LoginScreen
import com.gympro.app.feature.shell.AppShellViewModel
import com.gympro.app.feature.shell.MainShell
import com.gympro.app.ui.theme.GymProTheme
import com.gympro.data.repository.SessionState
import com.gympro.data.storage.AppConfigStore
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun App() {
    val appConfigStore: AppConfigStore = koinInject()
    val themeMode by appConfigStore.themeModeFlow.collectAsStateWithLifecycle()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        GymProTheme(themeMode = themeMode) {
            Surface(modifier = Modifier.fillMaxSize()) {
                val shellViewModel: AppShellViewModel = koinViewModel()
                val sessionState by shellViewModel.sessionState.collectAsStateWithLifecycle()

                when (val session = sessionState) {
                    is SessionState.Unauthenticated -> {
                        val authViewModel: AuthViewModel = koinViewModel()
                        LoginScreen(viewModel = authViewModel)
                    }
                    is SessionState.Authenticated -> {
                        MainShell(
                            staff = session.staff,
                            shellViewModel = shellViewModel,
                        )
                    }
                }
            }
        }
    }
}
