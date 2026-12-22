package com.gympro.data.local

import androidx.room.execSQL
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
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
import kotlinx.serialization.json.Json

class RoomGymLocalCache(
    private val db: GymCacheDatabase,
    private val json: Json,
) : GymLocalCache {
    override suspend fun <T> withScope(
        isCurrent: () -> Boolean,
        storageScope: () -> String?,
        block: suspend GymLocalCache.() -> T,
    ): T? = db.useWriterConnection { connection ->
        connection.immediateTransaction {
            if (!isCurrent()) return@immediateTransaction null
            val scope = storageScope()
            val scopeDao = db.cacheScopeDao()
            if (scopeDao.owner() != scope) {
                for (table in sessionTables) execSQL("DELETE FROM $table")
                if (scope == null) scopeDao.clear() else scopeDao.save(CacheScopeEntity(storageScope = scope))
            }
            if (scope == null) null else block(this@RoomGymLocalCache)
        }
    }

    private val sessionTables = listOf(
        "members_cache", "membership_plans_cache", "subscriptions_cache", "lockers_cache",
        "active_check_ins_cache", "current_shift_cache", "pending_mutations", "products_cache",
        "invoices_cache", "expenses_cache", "shifts_history_cache", "dashboard_snapshot_cache",
    )

    override suspend fun getCurrentShift(): ShiftDetailDto? =
        db.shiftDao().getCurrent()?.toDomain(json)

    override suspend fun saveCurrentShift(shift: ShiftDetailDto) {
        db.shiftDao().upsert(shift.toEntity(json))
    }

    override suspend fun clearCurrentShift() {
        db.shiftDao().clearAll()
    }

    override suspend fun listShiftHistory(limit: Int, offset: Int): List<ShiftSummaryDto> =
        db.shiftHistoryDao().list(limit, offset).map { it.toDomain() }

    override suspend fun countShiftHistory(): Long =
        db.shiftHistoryDao().count()

    override suspend fun upsertShiftHistory(items: List<ShiftSummaryDto>) {
        if (items.isNotEmpty()) {
            db.shiftHistoryDao().upsertAll(items.map { it.toEntity() })
        }
    }

    override suspend fun searchMembers(query: String, limit: Int, offset: Int): List<Member> =
        db.memberDao().search(query, limit, offset).map { it.toDomain() }

    override suspend fun countMembers(query: String): Long =
        db.memberDao().countSearch(query)

    override suspend fun getMemberById(id: String): Member? =
        db.memberDao().getById(id)?.toDomain()

    override suspend fun upsertMember(member: Member) {
        db.memberDao().upsert(member.toEntity())
    }

    override suspend fun upsertMembers(members: List<Member>) {
        if (members.isNotEmpty()) {
            db.memberDao().upsertAll(members.map { it.toEntity() })
        }
    }

    override suspend fun listPlans(activeOnly: Boolean): List<MembershipPlan> =
        db.planDao().list(activeOnly).map { it.toDomain() }

    override suspend fun upsertPlan(plan: MembershipPlan) {
        db.planDao().upsert(plan.toEntity())
    }

    override suspend fun upsertPlans(plans: List<MembershipPlan>) {
        if (plans.isNotEmpty()) {
            db.planDao().upsertAll(plans.map { it.toEntity() })
        }
    }

    override suspend fun getSubscriptionsByMemberId(memberId: String): List<Subscription> =
        db.subscriptionDao().getByMemberId(memberId).map { it.toDomain() }

    override suspend fun upsertSubscription(subscription: Subscription) {
        db.subscriptionDao().upsert(subscription.toEntity())
    }

    override suspend fun upsertSubscriptions(subscriptions: List<Subscription>) {
        if (subscriptions.isNotEmpty()) {
            db.subscriptionDao().upsertAll(subscriptions.map { it.toEntity() })
        }
    }

    override suspend fun listLockers(zone: String?): List<Locker> =
        db.lockerDao().list(zone).map { it.toDomain() }

    override suspend fun upsertLocker(locker: Locker) {
        db.lockerDao().upsert(locker.toEntity())
    }

    override suspend fun upsertLockers(lockers: List<Locker>) {
        if (lockers.isNotEmpty()) {
            db.lockerDao().upsertAll(lockers.map { it.toEntity() })
        }
    }

    override suspend fun clearLockers() {
        db.lockerDao().clearAll()
    }

    override suspend fun listActiveCheckIns(): List<ActiveCheckInDto> =
        db.activeCheckInDao().listAll().map { it.toDomain() }

    override suspend fun upsertActiveCheckIn(item: ActiveCheckInDto) {
        db.activeCheckInDao().upsert(item.toEntity())
    }

    override suspend fun upsertActiveCheckIns(items: List<ActiveCheckInDto>) {
        if (items.isNotEmpty()) {
            db.activeCheckInDao().upsertAll(items.map { it.toEntity() })
        }
    }

    override suspend fun deleteActiveCheckInById(id: String) {
        db.activeCheckInDao().deleteById(id)
    }

    override suspend fun clearActiveCheckIns() {
        db.activeCheckInDao().clearAll()
    }

    override suspend fun listProducts(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
    ): List<Product> =
        db.productDao().list(query, category, lowStockOnly, activeOnly).map { it.toDomain() }

    override suspend fun upsertProduct(product: Product) {
        db.productDao().upsert(product.toEntity())
    }

    override suspend fun upsertProducts(products: List<Product>) {
        if (products.isNotEmpty()) {
            db.productDao().upsertAll(products.map { it.toEntity() })
        }
    }

    override suspend fun clearProducts() {
        db.productDao().clearAll()
    }

    override suspend fun listInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
        limit: Int,
        offset: Int,
    ): List<Invoice> =
        db.invoiceDao().list(
            shiftId = shiftId,
            memberId = memberId,
            status = status?.name,
            limit = limit,
            offset = offset,
        ).map { it.toDomain(json) }

    override suspend fun countInvoices(
        shiftId: String?,
        memberId: String?,
        status: InvoiceStatus?,
    ): Long =
        db.invoiceDao().count(
            shiftId = shiftId,
            memberId = memberId,
            status = status?.name,
        )

    override suspend fun getInvoiceById(id: String): Invoice? =
        db.invoiceDao().getById(id)?.toDomain(json)

    override suspend fun upsertInvoice(invoice: Invoice) {
        db.invoiceDao().upsert(invoice.toEntity(json))
    }

    override suspend fun upsertInvoices(invoices: List<Invoice>) {
        if (invoices.isNotEmpty()) {
            db.invoiceDao().upsertAll(invoices.map { it.toEntity(json) })
        }
    }

    override suspend fun listExpenses(shiftId: String?, limit: Int, offset: Int): List<Expense> =
        db.expenseDao().list(shiftId, limit, offset).map { it.toDomain() }

    override suspend fun countExpenses(shiftId: String?): Long =
        db.expenseDao().count(shiftId)

    override suspend fun upsertExpense(expense: Expense) {
        db.expenseDao().upsert(expense.toEntity())
    }

    override suspend fun upsertExpenses(expenses: List<Expense>) {
        if (expenses.isNotEmpty()) {
            db.expenseDao().upsertAll(expenses.map { it.toEntity() })
        }
    }

    override suspend fun getLatestDashboard(): OwnerDashboardDto? =
        db.dashboardDao().getLatest()?.toDomain(json)

    override suspend fun saveLatestDashboard(dashboard: OwnerDashboardDto) {
        db.dashboardDao().upsert(dashboard.toEntity(json))
    }
}
