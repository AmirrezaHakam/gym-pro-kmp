package com.gympro.app.di

import com.gympro.app.feature.auth.AuthViewModel
import com.gympro.app.feature.checkin.CheckInViewModel
import com.gympro.app.feature.dashboard.DashboardViewModel
import com.gympro.app.feature.gate.GateKioskViewModel
import com.gympro.app.feature.lockers.LockerGridViewModel
import com.gympro.app.feature.members.MembersViewModel
import com.gympro.app.feature.pos.PosViewModel
import com.gympro.app.feature.settings.SettingsViewModel
import com.gympro.app.feature.shell.AppShellViewModel
import com.gympro.app.feature.shift.ShiftViewModel
import com.gympro.app.ui.components.MemberPhotoStore
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

fun appModule(): Module = module {
    single { MemberPhotoStore(memberRepository = get()) }
    viewModel { AuthViewModel(authRepository = get(), appConfigStore = get()) }
    viewModel {
        AppShellViewModel(
            shiftRepository = get(),
            authRepository = get(),
            sessionManager = get(),
        )
    }
    viewModel {
        DashboardViewModel(
            dashboardRepository = get(),
            liveMetricsSocketClient = get(),
            sessionManager = get(),
            retentionSmsRepository = get(),
        )
    }
    viewModel {
        CheckInViewModel(
            checkInRepository = get(),
            memberRepository = get(),
            photoStore = get(),
        )
    }
    viewModel {
        GateKioskViewModel(gateAndLockerRepository = get())
    }
    viewModel {
        LockerGridViewModel(gateAndLockerRepository = get())
    }
    viewModel {
        MembersViewModel(
            memberRepository = get(),
            subscriptionRepository = get(),
            retentionSmsRepository = get(),
            biometricRepository = get(),
            photoStore = get(),
        )
    }
    viewModel {
        PosViewModel(
            productRepository = get(),
            posRepository = get(),
            memberRepository = get(),
        )
    }
    viewModel {
        ShiftViewModel(
            shiftRepository = get(),
            expenseRepository = get(),
            reportRepository = get(),
        )
    }
    viewModel {
        SettingsViewModel(
            subscriptionRepository = get(),
            checkInRepository = get(),
            lockerAdminRepository = get(),
            authRepository = get(),
            staffAdminRepository = get(),
            auditRepository = get(),
            adminRepository = get(),
            appConfigStore = get(),
            retentionSmsRepository = get(),
        )
    }
}
