package com.gympro.data.local

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor

@Database(
    entities = [
        MemberEntity::class,
        MembershipPlanEntity::class,
        SubscriptionEntity::class,
        LockerEntity::class,
        ActiveCheckInEntity::class,
        CurrentShiftEntity::class,
        PendingMutationEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@ConstructedBy(GymCacheDatabaseConstructor::class)
abstract class GymCacheDatabase : RoomDatabase() {
    abstract fun memberDao(): MemberDao
    abstract fun planDao(): PlanDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun lockerDao(): LockerDao
    abstract fun activeCheckInDao(): ActiveCheckInDao
    abstract fun shiftDao(): ShiftDao
    abstract fun pendingMutationDao(): PendingMutationDao
}

@Suppress("KotlinNoActualForExpect", "NO_ACTUAL_FOR_EXPECT")
expect object GymCacheDatabaseConstructor : RoomDatabaseConstructor<GymCacheDatabase> {
    override fun initialize(): GymCacheDatabase
}
