package com.gympro.data.local

import com.gympro.domain.dto.ActiveCheckInDto
import com.gympro.domain.dto.OwnerDashboardDto
import com.gympro.domain.dto.ShiftDetailDto
import com.gympro.domain.dto.ShiftSummaryDto
import com.gympro.domain.model.Expense
import com.gympro.domain.model.Invoice
import com.gympro.domain.model.InvoiceStatus
import com.gympro.domain.model.Locker
import com.gympro.domain.model.Member
import com.gympro.domain.model.MembershipPlan
import com.gympro.domain.model.Product
import com.gympro.domain.model.Subscription

// Captures the session at the start of a repository operation, before any network call.
internal class SessionScopedGymLocalCache(
    private val cache: GymLocalCache,
    private val isCurrent: () -> Boolean,
    private val storageScope: () -> String?,
) : GymLocalCache by cache {
    private suspend fun <T> access(fallback: T, block: suspend GymLocalCache.() -> T): T {
        val result = cache.withScope(isCurrent, storageScope, block)
        return if (result != null && isCurrent() && storageScope() != null) result else fallback
    }

    override suspend fun getCurrentShift(): ShiftDetailDto? =
        access(null) { getCurrentShift() }

    override suspend fun saveCurrentShift(shift: ShiftDetailDto): Unit =
        access(Unit) { saveCurrentShift(shift) }

    override suspend fun clearCurrentShift(): Unit =
        access(Unit) { clearCurrentShift() }

    override suspend fun listShiftHistory(limit: Int, offset: Int): List<ShiftSummaryDto> =
        access(emptyList()) { listShiftHistory(limit, offset) }

    override suspend fun countShiftHistory(): Long =
        access(0L) { countShiftHistory() }

    override suspend fun upsertShiftHistory(items: List<ShiftSummaryDto>): Unit =
        access(Unit) { upsertShiftHistory(items) }

    override suspend fun searchMembers(query: String, limit: Int, offset: Int): List<Member> =
        access(emptyList()) { searchMembers(query, limit, offset) }

    override suspend fun countMembers(query: String): Long =
        access(0L) { countMembers(query) }

    override suspend fun getMemberById(id: String): Member? =
        access(null) { getMemberById(id) }

    override suspend fun upsertMember(member: Member): Unit =
        access(Unit) { upsertMember(member) }

    override suspend fun upsertMembers(members: List<Member>): Unit =
        access(Unit) { upsertMembers(members) }

    override suspend fun listPlans(activeOnly: Boolean): List<MembershipPlan> =
        access(emptyList()) { listPlans(activeOnly) }

    override suspend fun upsertPlan(plan: MembershipPlan): Unit =
        access(Unit) { upsertPlan(plan) }

    override suspend fun upsertPlans(plans: List<MembershipPlan>): Unit =
        access(Unit) { upsertPlans(plans) }

    override suspend fun getSubscriptionsByMemberId(memberId: String): List<Subscription> =
        access(emptyList()) { getSubscriptionsByMemberId(memberId) }

    override suspend fun upsertSubscription(subscription: Subscription): Unit =
        access(Unit) { upsertSubscription(subscription) }

    override suspend fun upsertSubscriptions(subscriptions: List<Subscription>): Unit =
        access(Unit) { upsertSubscriptions(subscriptions) }

    override suspend fun listLockers(zone: String?): List<Locker> =
        access(emptyList()) { listLockers(zone) }

    override suspend fun upsertLocker(locker: Locker): Unit =
        access(Unit) { upsertLocker(locker) }

    override suspend fun upsertLockers(lockers: List<Locker>): Unit =
        access(Unit) { upsertLockers(lockers) }

    override suspend fun clearLockers(): Unit =
        access(Unit) { clearLockers() }

    override suspend fun listActiveCheckIns(): List<ActiveCheckInDto> =
        access(emptyList()) { listActiveCheckIns() }

    override suspend fun upsertActiveCheckIn(item: ActiveCheckInDto): Unit =
        access(Unit) { upsertActiveCheckIn(item) }

    override suspend fun upsertActiveCheckIns(items: List<ActiveCheckInDto>): Unit =
        access(Unit) { upsertActiveCheckIns(items) }

    override suspend fun deleteActiveCheckInById(id: String): Unit =
        access(Unit) { deleteActiveCheckInById(id) }

    override suspend fun clearActiveCheckIns(): Unit =
        access(Unit) { clearActiveCheckIns() }

    override suspend fun listProducts(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
    ): List<Product> =
        access(emptyList()) { listProducts(query, category, lowStockOnly, activeOnly) }

    override suspend fun upsertProduct(product: Product): Unit =
        access(Unit) { upsertProduct(product) }

    override suspend fun upsertProducts(products: List<Product>): Unit =
        access(Unit) { upsertProducts(products) }

    override suspend fun clearProducts(): Unit =
        access(Unit) { clearProducts() }

    override suspend fun listInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
        limit: Int,
        offset: Int,
    ): List<Invoice> =
        access(emptyList()) { listInvoices(shiftId, memberId, status, limit, offset) }

    override suspend fun countInvoices(shiftId: String?, memberId: String?, status: InvoiceStatus?): Long =
        access(0L) { countInvoices(shiftId, memberId, status) }

    override suspend fun getInvoiceById(id: String): Invoice? =
        access(null) { getInvoiceById(id) }

    override suspend fun upsertInvoice(invoice: Invoice): Unit =
        access(Unit) { upsertInvoice(invoice) }

    override suspend fun upsertInvoices(invoices: List<Invoice>): Unit =
        access(Unit) { upsertInvoices(invoices) }

    override suspend fun listExpenses(shiftId: String?, limit: Int, offset: Int): List<Expense> =
        access(emptyList()) { listExpenses(shiftId, limit, offset) }

    override suspend fun countExpenses(shiftId: String?): Long =
        access(0L) { countExpenses(shiftId) }

    override suspend fun upsertExpense(expense: Expense): Unit =
        access(Unit) { upsertExpense(expense) }

    override suspend fun upsertExpenses(expenses: List<Expense>): Unit =
        access(Unit) { upsertExpenses(expenses) }

    override suspend fun getLatestDashboard(): OwnerDashboardDto? =
        access(null) { getLatestDashboard() }

    override suspend fun saveLatestDashboard(dashboard: OwnerDashboardDto): Unit =
        access(Unit) { saveLatestDashboard(dashboard) }
}
