package com.gympro.data

import com.gympro.data.remote.GymProApiClient
import com.gympro.data.remote.HttpClientFactory
import com.gympro.data.repository.AuditRepositoryStubImpl
import com.gympro.data.repository.AuthRepositoryImpl
import com.gympro.data.repository.CheckInRepositoryImpl
import com.gympro.data.repository.LockerAdminRepository
import com.gympro.data.repository.MemberRepositoryImpl
import com.gympro.data.repository.PosRepositoryImpl
import com.gympro.data.repository.ProductRepositoryImpl
import com.gympro.data.repository.SessionManager
import com.gympro.data.repository.ShiftRepositoryImpl
import com.gympro.data.repository.StaffAdminRepository
import com.gympro.data.repository.SubscriptionRepositoryImpl
import com.gympro.domain.hardware.AccessControlBridge
import com.gympro.domain.hardware.NoOpAccessControlBridge
import com.gympro.domain.hardware.NoOpReceiptPrinter
import com.gympro.domain.hardware.ReceiptPrinter
import com.gympro.domain.repository.AuditRepository
import com.gympro.domain.repository.AuthRepository
import com.gympro.domain.repository.CheckInRepository
import com.gympro.domain.repository.MemberRepository
import com.gympro.domain.repository.PosRepository
import com.gympro.domain.repository.ProductRepository
import com.gympro.domain.repository.ShiftRepository
import com.gympro.domain.repository.SubscriptionRepository
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.binds
import org.koin.dsl.module

expect fun platformDataModule(): Module

fun dataModule(): Module = module {
    single<Json> { HttpClientFactory.createJson() }
    single { SessionManager(tokenStore = get()) }
    single {
        val sessionManager: SessionManager = get()
        HttpClientFactory.create(
            engine = get(),
            tokenStore = get(),
            appConfigStore = get(),
            json = get(),
            onSessionInvalidated = { sessionManager.onLoggedOut() },
            enableLogging = false,
        )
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
            db = get(),
            json = get(),
            sessionManager = get(),
        )
    }

    single<MemberRepository> {
        MemberRepositoryImpl(
            api = get(),
            db = get(),
            sessionManager = get(),
        )
    }

    single<SubscriptionRepository> {
        SubscriptionRepositoryImpl(
            api = get(),
            db = get(),
            sessionManager = get(),
        )
    }

    single {
        CheckInRepositoryImpl(
            api = get(),
            db = get(),
            sessionManager = get(),
        )
    } binds arrayOf(CheckInRepository::class, LockerAdminRepository::class)

    single<ProductRepository> {
        ProductRepositoryImpl(
            api = get(),
            db = get(),
            sessionManager = get(),
        )
    }
    single<PosRepository> {
        PosRepositoryImpl(
            api = get(),
            db = get(),
            json = get(),
            sessionManager = get(),
        )
    }
    single<AuditRepository> { AuditRepositoryStubImpl() }

    single<ReceiptPrinter> { NoOpReceiptPrinter() }
    single<AccessControlBridge> { NoOpAccessControlBridge() }
}
