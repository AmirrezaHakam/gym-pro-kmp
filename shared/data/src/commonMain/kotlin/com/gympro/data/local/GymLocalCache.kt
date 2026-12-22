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

interface GymLocalCache {
    // Implementations switch owners and run the operation under the same storage lock.
    suspend fun <T> withScope(
        isCurrent: () -> Boolean,
        storageScope: () -> String?,
        block: suspend GymLocalCache.() -> T,
    ): T?

    // Current shift
    suspend fun getCurrentShift(): ShiftDetailDto?
    suspend fun saveCurrentShift(shift: ShiftDetailDto)
    suspend fun clearCurrentShift()

    // Shift history
    suspend fun listShiftHistory(limit: Int, offset: Int): List<ShiftSummaryDto>
    suspend fun countShiftHistory(): Long
    suspend fun upsertShiftHistory(items: List<ShiftSummaryDto>)

    // Members
    suspend fun searchMembers(query: String, limit: Int, offset: Int): List<Member>
    suspend fun countMembers(query: String): Long
    suspend fun getMemberById(id: String): Member?
    suspend fun upsertMember(member: Member)
    suspend fun upsertMembers(members: List<Member>)

    // Plans
    suspend fun listPlans(activeOnly: Boolean): List<MembershipPlan>
    suspend fun upsertPlan(plan: MembershipPlan)
    suspend fun upsertPlans(plans: List<MembershipPlan>)

    // Subscriptions
    suspend fun getSubscriptionsByMemberId(memberId: String): List<Subscription>
    suspend fun upsertSubscription(subscription: Subscription)
    suspend fun upsertSubscriptions(subscriptions: List<Subscription>)

    // Lockers
    suspend fun listLockers(zone: String?): List<Locker>
    suspend fun upsertLocker(locker: Locker)
    suspend fun upsertLockers(lockers: List<Locker>)
    suspend fun clearLockers()

    // Active check-ins
    suspend fun listActiveCheckIns(): List<ActiveCheckInDto>
    suspend fun upsertActiveCheckIn(item: ActiveCheckInDto)
    suspend fun upsertActiveCheckIns(items: List<ActiveCheckInDto>)
    suspend fun deleteActiveCheckInById(id: String)
    suspend fun clearActiveCheckIns()

    // Products
    suspend fun listProducts(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
    ): List<Product>
    suspend fun upsertProduct(product: Product)
    suspend fun upsertProducts(products: List<Product>)
    suspend fun clearProducts()

    // Invoices
    suspend fun listInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
        limit: Int,
        offset: Int,
    ): List<Invoice>
    suspend fun countInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
    ): Long
    suspend fun getInvoiceById(id: String): Invoice?
    suspend fun upsertInvoice(invoice: Invoice)
    suspend fun upsertInvoices(invoices: List<Invoice>)

    // Expenses
    suspend fun listExpenses(shiftId: String?, limit: Int, offset: Int): List<Expense>
    suspend fun countExpenses(shiftId: String?): Long
    suspend fun upsertExpense(expense: Expense)
    suspend fun upsertExpenses(expenses: List<Expense>)

    // Owner Dashboard
    suspend fun getLatestDashboard(): OwnerDashboardDto?
    suspend fun saveLatestDashboard(dashboard: OwnerDashboardDto)
}
