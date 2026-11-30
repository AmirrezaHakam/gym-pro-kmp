package com.gympro.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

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
