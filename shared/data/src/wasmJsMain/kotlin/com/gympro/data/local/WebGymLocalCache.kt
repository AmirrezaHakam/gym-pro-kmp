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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WebGymLocalCache : GymLocalCache {
    private val mutex = Mutex()
    private val scopeMutex = Mutex()
    private var owner: String? = null

    private var currentShift: ShiftDetailDto? = null
    private val shiftHistory = linkedMapOf<String, ShiftSummaryDto>()
    private val members = linkedMapOf<String, Member>()
    private val plans = linkedMapOf<String, MembershipPlan>()
    private val subscriptions = linkedMapOf<String, Subscription>()
    private val lockers = linkedMapOf<String, Locker>()
    private val activeCheckIns = linkedMapOf<String, ActiveCheckInDto>()
    private val products = linkedMapOf<String, Product>()
    private val invoices = linkedMapOf<String, Invoice>()
    private val expenses = linkedMapOf<String, Expense>()
    private var latestDashboard: OwnerDashboardDto? = null

    override suspend fun <T> withScope(
        isCurrent: () -> Boolean,
        storageScope: () -> String?,
        block: suspend GymLocalCache.() -> T,
    ): T? = scopeMutex.withLock {
        if (!isCurrent()) return@withLock null
        val scope = storageScope()
        if (owner != scope) {
            mutex.withLock {
                currentShift = null
                shiftHistory.clear()
                members.clear()
                plans.clear()
                subscriptions.clear()
                lockers.clear()
                activeCheckIns.clear()
                products.clear()
                invoices.clear()
                expenses.clear()
                latestDashboard = null
                owner = scope
            }
        }
        if (scope == null) null else block(this)
    }

    override suspend fun getCurrentShift(): ShiftDetailDto? = mutex.withLock { currentShift }

    override suspend fun saveCurrentShift(shift: ShiftDetailDto) = mutex.withLock {
        currentShift = shift
    }

    override suspend fun clearCurrentShift() = mutex.withLock {
        currentShift = null
    }

    override suspend fun listShiftHistory(limit: Int, offset: Int): List<ShiftSummaryDto> = mutex.withLock {
        shiftHistory.values
            .sortedByDescending { it.shift.openedAtMs }
            .drop(offset.coerceAtLeast(0))
            .take(limit.coerceAtLeast(0))
    }

    override suspend fun countShiftHistory(): Long = mutex.withLock {
        shiftHistory.size.toLong()
    }

    override suspend fun upsertShiftHistory(items: List<ShiftSummaryDto>) = mutex.withLock {
        items.forEach { shiftHistory[it.shift.id] = it }
    }

    override suspend fun searchMembers(query: String, limit: Int, offset: Int): List<Member> = mutex.withLock {
        filterMembers(query)
            .sortedByDescending { it.createdAtMs }
            .drop(offset.coerceAtLeast(0))
            .take(limit.coerceAtLeast(0))
    }

    override suspend fun countMembers(query: String): Long = mutex.withLock {
        filterMembers(query).size.toLong()
    }

    private fun filterMembers(query: String): List<Member> {
        val q = query.trim()
        if (q.isEmpty()) return members.values.toList()
        return members.values.filter {
            it.fullName.contains(q, ignoreCase = true) ||
                it.mobile.contains(q, ignoreCase = true) ||
                it.memberCode.contains(q, ignoreCase = true)
        }
    }

    override suspend fun getMemberById(id: String): Member? = mutex.withLock { members[id] }

    override suspend fun upsertMember(member: Member) = mutex.withLock {
        members[member.id] = member
    }

    override suspend fun upsertMembers(members: List<Member>) = mutex.withLock {
        members.forEach { this.members[it.id] = it }
    }

    override suspend fun listPlans(activeOnly: Boolean): List<MembershipPlan> = mutex.withLock {
        plans.values
            .filter { !activeOnly || it.isActive }
            .sortedBy { it.sortOrder }
    }

    override suspend fun upsertPlan(plan: MembershipPlan) = mutex.withLock {
        plans[plan.id] = plan
    }

    override suspend fun upsertPlans(plans: List<MembershipPlan>) = mutex.withLock {
        plans.forEach { this.plans[it.id] = it }
    }

    override suspend fun getSubscriptionsByMemberId(memberId: String): List<Subscription> = mutex.withLock {
        subscriptions.values
            .filter { it.memberId == memberId }
            .sortedByDescending { it.createdAtMs }
    }

    override suspend fun upsertSubscription(subscription: Subscription) = mutex.withLock {
        subscriptions[subscription.id] = subscription
    }

    override suspend fun upsertSubscriptions(subscriptions: List<Subscription>) = mutex.withLock {
        subscriptions.forEach { this.subscriptions[it.id] = it }
    }

    override suspend fun listLockers(zone: String?): List<Locker> = mutex.withLock {
        val z = zone?.takeIf { it.isNotBlank() }
        lockers.values
            .filter { z == null || it.zone == z }
            .sortedBy { it.lockerNumber }
    }

    override suspend fun upsertLocker(locker: Locker) = mutex.withLock {
        lockers[locker.id] = locker
    }

    override suspend fun upsertLockers(lockers: List<Locker>) = mutex.withLock {
        lockers.forEach { this.lockers[it.id] = it }
    }

    override suspend fun clearLockers() = mutex.withLock {
        lockers.clear()
    }

    override suspend fun listActiveCheckIns(): List<ActiveCheckInDto> = mutex.withLock {
        activeCheckIns.values.sortedByDescending { it.checkIn.checkedInAtMs }
    }

    override suspend fun upsertActiveCheckIn(item: ActiveCheckInDto) = mutex.withLock {
        activeCheckIns[item.checkIn.id] = item
    }

    override suspend fun upsertActiveCheckIns(items: List<ActiveCheckInDto>) = mutex.withLock {
        items.forEach { activeCheckIns[it.checkIn.id] = it }
    }

    override suspend fun deleteActiveCheckInById(id: String) = mutex.withLock {
        activeCheckIns.remove(id)
        Unit
    }

    override suspend fun clearActiveCheckIns() = mutex.withLock {
        activeCheckIns.clear()
    }

    override suspend fun listProducts(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
    ): List<Product> = mutex.withLock {
        val q = query.trim()
        val cat = category?.trim()?.takeIf { it.isNotEmpty() }
        products.values
            .filter { prod ->
                (!activeOnly || prod.isActive) &&
                    (cat == null || prod.category.equals(cat, ignoreCase = true)) &&
                    (!lowStockOnly || prod.stockQty <= prod.minStockAlert) &&
                    (q.isEmpty() ||
                        prod.name.contains(q, ignoreCase = true) ||
                        prod.sku.contains(q, ignoreCase = true) ||
                        prod.category.contains(q, ignoreCase = true))
            }
            .sortedBy { it.name }
    }

    override suspend fun upsertProduct(product: Product) = mutex.withLock {
        products[product.id] = product
    }

    override suspend fun upsertProducts(products: List<Product>) = mutex.withLock {
        products.forEach { this.products[it.id] = it }
    }

    override suspend fun clearProducts() = mutex.withLock {
        products.clear()
    }

    override suspend fun listInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
        limit: Int,
        offset: Int,
    ): List<Invoice> = mutex.withLock {
        filterInvoices(shiftId, memberId, status)
            .sortedByDescending { it.createdAtMs }
            .drop(offset.coerceAtLeast(0))
            .take(limit.coerceAtLeast(0))
    }

    override suspend fun countInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
    ): Long = mutex.withLock {
        filterInvoices(shiftId, memberId, status).size.toLong()
    }

    private fun filterInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
    ): List<Invoice> {
        val sId = shiftId?.takeIf { it.isNotBlank() }
        val mId = memberId?.takeIf { it.isNotBlank() }
        return invoices.values.filter { inv ->
            (sId == null || inv.shiftId == sId) &&
                (mId == null || inv.memberId == mId) &&
                (status == null || inv.status == status)
        }
    }

    override suspend fun getInvoiceById(id: String): Invoice? = mutex.withLock { invoices[id] }

    override suspend fun upsertInvoice(invoice: Invoice) = mutex.withLock {
        invoices[invoice.id] = invoice
    }

    override suspend fun upsertInvoices(invoices: List<Invoice>) = mutex.withLock {
        invoices.forEach { this.invoices[it.id] = it }
    }

    override suspend fun listExpenses(shiftId: String?, limit: Int, offset: Int): List<Expense> = mutex.withLock {
        filterExpenses(shiftId)
            .sortedByDescending { it.createdAtMs }
            .drop(offset.coerceAtLeast(0))
            .take(limit.coerceAtLeast(0))
    }

    override suspend fun countExpenses(shiftId: String?): Long = mutex.withLock {
        filterExpenses(shiftId).size.toLong()
    }

    private fun filterExpenses(shiftId: String?): List<Expense> {
        val sId = shiftId?.takeIf { it.isNotBlank() }
        return expenses.values.filter { sId == null || it.shiftId == sId }
    }

    override suspend fun upsertExpense(expense: Expense) = mutex.withLock {
        expenses[expense.id] = expense
    }

    override suspend fun upsertExpenses(expenses: List<Expense>) = mutex.withLock {
        expenses.forEach { this.expenses[it.id] = it }
    }

    override suspend fun getLatestDashboard(): OwnerDashboardDto? = mutex.withLock { latestDashboard }

    override suspend fun saveLatestDashboard(dashboard: OwnerDashboardDto) = mutex.withLock {
        latestDashboard = dashboard
    }
}
