package com.gympro.server.service

import com.gympro.domain.model.LockerStatus
import com.gympro.domain.model.PlanType
import com.gympro.domain.model.StaffRole
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.LockersTable
import com.gympro.server.db.MembershipPlansTable
import com.gympro.server.db.StaffUsersTable
import com.gympro.server.security.PasswordHasher
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID

object SeedService {
    fun seedIfEmpty(database: Database, config: ServerConfig) {
        if (!config.seedEnabled) return

        transaction(database) {
            val nowMs = System.currentTimeMillis()
            val hasStaff = StaffUsersTable.selectAll().limit(1).any()
            if (!hasStaff) {
                val ownerId = UUID.randomUUID().toString()
                StaffUsersTable.insert {
                    it[id] = ownerId
                    it[fullName] = "مدیر باشگاه"
                    it[username] = config.seedOwnerUsername
                    it[mobile] = config.seedOwnerMobile
                    it[role] = StaffRole.OWNER.name
                    it[passwordHash] = PasswordHasher.hash(config.seedOwnerPassword)
                    it[pinHash] = null
                    it[allowPinSwitch] = 0
                    it[isActive] = 1
                    it[createdAtMs] = nowMs
                    it[updatedAtMs] = nowMs
                }
            }

            val hasPlans = MembershipPlansTable.selectAll().limit(1).any()
            if (!hasPlans) {
                MembershipPlansTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[title] = "اشتراک ماهانه نامحدود"
                    it[planType] = PlanType.UNLIMITED_TIME.name
                    it[durationDays] = 30
                    it[includedSessions] = null
                    it[maxFreezeDays] = 7
                    it[priceToman] = 1_500_000L
                    it[isActive] = 1
                    it[sortOrder] = 1
                    it[createdAtMs] = nowMs
                    it[updatedAtMs] = nowMs
                }
                MembershipPlansTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[title] = "پکیج ۱۲ جلسه‌ای"
                    it[planType] = PlanType.SESSION_PACK.name
                    it[durationDays] = 45
                    it[includedSessions] = 12
                    it[maxFreezeDays] = 5
                    it[priceToman] = 1_200_000L
                    it[isActive] = 1
                    it[sortOrder] = 2
                    it[createdAtMs] = nowMs
                    it[updatedAtMs] = nowMs
                }
            }

            val hasLockers = LockersTable.selectAll().limit(1).any()
            if (!hasLockers) {
                for (i in 1..6) {
                    val code = "M-${i.toString().padStart(2, '0')}"
                    LockersTable.insert {
                        it[id] = UUID.randomUUID().toString()
                        it[lockerNumber] = code
                        it[zone] = "GENERAL"
                        it[status] = LockerStatus.AVAILABLE.name
                        it[currentCheckInId] = null
                        it[updatedAtMs] = nowMs
                    }
                }
            }
        }
    }
}
