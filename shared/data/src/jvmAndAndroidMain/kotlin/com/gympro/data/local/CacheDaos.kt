package com.gympro.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface CacheScopeDao {
    @Query("SELECT storageScope FROM cache_scope WHERE id = 1")
    suspend fun owner(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(owner: CacheScopeEntity)

    @Query("DELETE FROM cache_scope")
    suspend fun clear()
}

@Dao
interface MemberDao {
    @Query(
        """
        SELECT * FROM members_cache
        WHERE (:query = '' OR fullName LIKE '%' || :query || '%' OR mobile LIKE '%' || :query || '%' OR memberCode LIKE '%' || :query || '%')
        ORDER BY createdAtMs DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun search(query: String, limit: Int, offset: Int): List<MemberEntity>

    @Query(
        """
        SELECT COUNT(*) FROM members_cache
        WHERE (:query = '' OR fullName LIKE '%' || :query || '%' OR mobile LIKE '%' || :query || '%' OR memberCode LIKE '%' || :query || '%')
        """
    )
    suspend fun countSearch(query: String): Long

    @Query("SELECT * FROM members_cache WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MemberEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MemberEntity)
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM membership_plans_cache WHERE (:activeOnly = 0 OR isActive = 1) ORDER BY sortOrder ASC")
    suspend fun list(activeOnly: Boolean): List<MembershipPlanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MembershipPlanEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MembershipPlanEntity)
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions_cache WHERE memberId = :memberId ORDER BY createdAtMs DESC")
    suspend fun getByMemberId(memberId: String): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions_cache WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SubscriptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SubscriptionEntity)
}

@Dao
interface LockerDao {
    @Query("SELECT * FROM lockers_cache WHERE (:zone IS NULL OR :zone = '' OR zone = :zone) ORDER BY lockerNumber ASC")
    suspend fun list(zone: String?): List<LockerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LockerEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LockerEntity)

    @Query("DELETE FROM lockers_cache")
    suspend fun clearAll()
}

@Dao
interface ActiveCheckInDao {
    @Query("SELECT * FROM active_check_ins_cache ORDER BY checkedInAtMs DESC")
    suspend fun listAll(): List<ActiveCheckInEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ActiveCheckInEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ActiveCheckInEntity)

    @Query("DELETE FROM active_check_ins_cache WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM active_check_ins_cache")
    suspend fun clearAll()
}

@Dao
interface ShiftDao {
    @Query("SELECT * FROM current_shift_cache LIMIT 1")
    suspend fun getCurrent(): CurrentShiftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shift: CurrentShiftEntity)

    @Query("DELETE FROM current_shift_cache")
    suspend fun clearAll()
}

@Dao
interface PendingMutationDao {
    @Query("SELECT * FROM pending_mutations ORDER BY createdAtMs ASC")
    suspend fun listAll(): List<PendingMutationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(item: PendingMutationEntity)

    @Query("DELETE FROM pending_mutations WHERE idempotencyKey = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface ProductDao {
    @Query(
        """
        SELECT * FROM products_cache
        WHERE (:activeOnly = 0 OR isActive = 1)
          AND (:category IS NULL OR :category = '' OR UPPER(category) = UPPER(:category))
          AND (:lowStockOnly = 0 OR stockQty <= minStockAlert)
          AND (:query = '' OR name LIKE '%' || :query || '%' OR sku LIKE '%' || :query || '%' OR category LIKE '%' || :query || '%')
        ORDER BY name ASC
        """
    )
    suspend fun list(
        query: String,
        category: String?,
        lowStockOnly: Boolean,
        activeOnly: Boolean,
    ): List<ProductEntity>

    @Query("SELECT * FROM products_cache WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ProductEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ProductEntity)

    @Query("DELETE FROM products_cache")
    suspend fun clearAll()
}

@Dao
interface InvoiceDao {
    @Query(
        """
        SELECT * FROM invoices_cache
        WHERE (:shiftId IS NULL OR :shiftId = '' OR shiftId = :shiftId)
          AND (:memberId IS NULL OR :memberId = '' OR memberId = :memberId)
          AND (:status IS NULL OR :status = '' OR status = :status)
        ORDER BY createdAtMs DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun list(
        shiftId: String?,
        memberId: String?,
        status: String?,
        limit: Int,
        offset: Int,
    ): List<InvoiceSummaryEntity>

    @Query(
        """
        SELECT COUNT(*) FROM invoices_cache
        WHERE (:shiftId IS NULL OR :shiftId = '' OR shiftId = :shiftId)
          AND (:memberId IS NULL OR :memberId = '' OR memberId = :memberId)
          AND (:status IS NULL OR :status = '' OR status = :status)
        """
    )
    suspend fun count(
        shiftId: String?,
        memberId: String?,
        status: String?,
    ): Long

    @Query("SELECT * FROM invoices_cache WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InvoiceSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<InvoiceSummaryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: InvoiceSummaryEntity)
}

@Dao
interface ExpenseDao {
    @Query(
        """
        SELECT * FROM expenses_cache
        WHERE (:shiftId IS NULL OR :shiftId = '' OR shiftId = :shiftId)
        ORDER BY createdAtMs DESC
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun list(shiftId: String?, limit: Int, offset: Int): List<ExpenseEntity>

    @Query(
        """
        SELECT COUNT(*) FROM expenses_cache
        WHERE (:shiftId IS NULL OR :shiftId = '' OR shiftId = :shiftId)
        """
    )
    suspend fun count(shiftId: String?): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ExpenseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ExpenseEntity)
}

@Dao
interface ShiftHistoryDao {
    @Query("SELECT * FROM shifts_history_cache ORDER BY openedAtMs DESC LIMIT :limit OFFSET :offset")
    suspend fun list(limit: Int, offset: Int): List<ShiftHistoryEntity>

    @Query("SELECT COUNT(*) FROM shifts_history_cache")
    suspend fun count(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ShiftHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ShiftHistoryEntity)
}

@Dao
interface DashboardDao {
    @Query("SELECT * FROM dashboard_snapshot_cache WHERE id = 'latest' LIMIT 1")
    suspend fun getLatest(): DashboardSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: DashboardSnapshotEntity)
}
