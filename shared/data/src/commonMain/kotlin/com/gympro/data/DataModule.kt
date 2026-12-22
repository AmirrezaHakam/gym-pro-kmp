package com.gympro.data

import com.gympro.data.remote.GymProApiClient
import com.gympro.data.remote.HttpClientFactory
import com.gympro.data.remote.LiveMetricsSocketClient
import com.gympro.data.remote.clearCachedBearerTokens
import com.gympro.data.repository.AdminRepositoryImpl
import com.gympro.data.repository.AuditRepositoryImpl
import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.repository.BiometricRepositoryImpl
import com.gympro.data.repository.CheckInRepositoryImpl
import com.gympro.data.repository.GateAndLockerRepositoryImpl
import com.gympro.data.repository.DashboardRepositoryImpl
import com.gympro.data.repository.ExpenseRepositoryImpl
import com.gympro.data.repository.LockerAdminRepository
import com.gympro.data.repository.MemberRepositoryImpl
import com.gympro.data.repository.PosRepositoryImpl
import com.gympro.data.repository.ProductRepositoryImpl
import com.gympro.data.repository.ReportRepositoryImpl
import com.gympro.data.repository.RetentionSmsRepositoryImpl
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.ShiftRepositoryImpl
import com.gympro.data.repository.StaffAdminRepository
import com.gympro.data.repository.SubscriptionRepositoryImpl
import com.gympro.domain.hardware.AccessControlBridge
import com.gympro.domain.hardware.NoOpAccessControlBridge
import com.gympro.domain.hardware.NoOpReceiptPrinter
import com.gympro.domain.hardware.ReceiptPrinter
import com.gympro.domain.repository.AdminRepository
import com.gympro.domain.repository.AuditRepository
import com.gympro.domain.repository.AuthRepository
import com.gympro.domain.repository.BiometricRepository
import com.gympro.domain.repository.CheckInRepository
import com.gympro.domain.repository.GateAndLockerRepository
import com.gympro.domain.repository.DashboardRepository
import com.gympro.domain.repository.ExpenseRepository
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.PosRepository
import com.gympro.domain.repository.ProductRepository
import com.gympro.domain.repository.ReportRepository
import com.gympro.domain.repository.RetentionSmsRepository
import com.gympro.domain.repository.ShiftRepository
import com.gympro.domain.repository.SubscriptionRepository
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module

expect fun platformDataModule(): Module

fun dataModule(): Module = module {
    single<Json> { HttpClientFactory.createJson() }
    single { SessionManager(tokenStore = get(), appConfigStore = get()) }
    single {
        val sessionManager: SessionManager = get()
        var httpClientRef: HttpClient? = null
        val client = HttpClientFactory.create(
            engine = get(),
            tokenStore = get(),
            appConfigStore = get(),
            json = get(),
            onSessionInvalidated = {
                httpClientRef?.clearCachedBearerTokens()
                sessionManager.onLoggedOut()
            },
            enableLogging = false,
        )
        httpClientRef = client
        client
    }
    single {
        GymProApiClient(
            httpClient = get(),
            appConfigStore = get(),
            json = get(),
        )
    }

    single {
        AuthRepositoryImpl(
            api = get(),
            httpClient = get(),
            sessionManager = get(),
            appConfigStore = get(),
        )
    } binds arrayOf(AuthRepository::class, StaffAdminRepository::class)

    single<ShiftRepository> {
        ShiftRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    }

    single<MemberRepository> {
        MemberRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    }

    single<SubscriptionRepository> {
        SubscriptionRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    }

    single {
        CheckInRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    } binds arrayOf(CheckInRepository::class, LockerAdminRepository::class)

    single<ProductRepository> {
        ProductRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    }
    single<PosRepository> {
        PosRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    }
    single {
        LiveMetricsSocketClient(
            httpClient = get(),
            appConfigStore = get(),
            tokenStore = get(),
            json = get(),
        )
    }
    single<ExpenseRepository> {
        ExpenseRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
        )
    }
    single<DashboardRepository> {
        DashboardRepositoryImpl(
            api = get(),
            cache = get(),
            sessionManager = get(),
            socketClient = get(),
        )
    }
    single<AuditRepository> {
        AuditRepositoryImpl(
            api = get(),
            sessionManager = get(),
        )
    }
    single<AdminRepository> {
        AdminRepositoryImpl(
            api = get(),
            sessionManager = get(),
        )
    }
    single<ReportRepository> {
        ReportRepositoryImpl(
            api = get(),
            sessionManager = get(),
        )
    }
    single<RetentionSmsRepository> {
        RetentionSmsRepositoryImpl(
            api = get(),
            sessionManager = get(),
        )
    }

    single<GateAndLockerRepository> {
        GateAndLockerRepositoryImpl(
            api = get(),
            sessionManager = get(),
        )
    }
    single<BiometricRepository> {
        BiometricRepositoryImpl(
            api = get(),
            sessionManager = get(),
        )
    }

    single<ReceiptPrinter> { NoOpReceiptPrinter() }
    single<AccessControlBridge> { NoOpAccessControlBridge() }
}
