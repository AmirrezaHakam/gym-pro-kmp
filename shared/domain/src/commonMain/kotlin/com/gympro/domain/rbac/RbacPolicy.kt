package com.gympro.domain.rbac

import com.gympro.domain.model.StaffRole

enum class Permission {
    MANAGE_STAFF,
    TRIGGER_BACKUP,
    VERIFY_AUDIT_CHAIN,
    VIEW_AUDIT_LOGS,
    VIEW_DASHBOARD_ANALYTICS,
    VIEW_FINANCIAL_REPORTS,
    VIEW_SYSTEM_HEALTH,
    VIEW_PAST_SHIFTS,
    MANAGE_PLANS,
    MANAGE_PRODUCTS,
    ADJUST_INVENTORY,
    VOID_INVOICE,
    VOID_CHECKIN,
    MANAGE_LOCKERS,
    APPROVE_CREDIT_OR_BONUS,
    DISABLE_MEMBER,
    RECORD_PAYROLL_EXPENSE,
    RECORD_OPERATIONAL_EXPENSE,
    OPEN_SHIFT,
    CLOSE_SHIFT,
    MANAGE_MEMBER_BASIC,
    SELL_SUBSCRIPTION_AND_POS,
    PERFORM_CHECKIN_AND_FREEZE,
    VIEW_RETENTION_RADAR,
    SEND_SMS_REMINDER,
    VIEW_SMS_LOGS,
    PIN_QUICK_SWITCH,
}

object RbacPolicy {
    private val receptionistPermissions: Set<Permission> = setOf(
        Permission.RECORD_OPERATIONAL_EXPENSE,
        Permission.OPEN_SHIFT,
        Permission.MANAGE_MEMBER_BASIC,
        Permission.SELL_SUBSCRIPTION_AND_POS,
        Permission.PERFORM_CHECKIN_AND_FREEZE,
        Permission.VIEW_RETENTION_RADAR,
        Permission.SEND_SMS_REMINDER,
        Permission.PIN_QUICK_SWITCH,
    )

    private val managerPermissions: Set<Permission> = receptionistPermissions + setOf(
        Permission.CLOSE_SHIFT,
        Permission.VERIFY_AUDIT_CHAIN,
        Permission.VIEW_AUDIT_LOGS,
        Permission.VIEW_DASHBOARD_ANALYTICS,
        Permission.VIEW_FINANCIAL_REPORTS,
        Permission.VIEW_SYSTEM_HEALTH,
        Permission.VIEW_PAST_SHIFTS,
        Permission.VIEW_SMS_LOGS,
        Permission.MANAGE_PLANS,
        Permission.MANAGE_PRODUCTS,
        Permission.ADJUST_INVENTORY,
        Permission.VOID_INVOICE,
        Permission.VOID_CHECKIN,
        Permission.MANAGE_LOCKERS,
        Permission.APPROVE_CREDIT_OR_BONUS,
        Permission.DISABLE_MEMBER,
        Permission.RECORD_PAYROLL_EXPENSE,
    )

    private val ownerPermissions: Set<Permission> = (managerPermissions - Permission.PIN_QUICK_SWITCH) + setOf(
        Permission.MANAGE_STAFF,
        Permission.TRIGGER_BACKUP,
    )

    fun permissionsFor(role: StaffRole): Set<Permission> = when (role) {
        StaffRole.OWNER -> ownerPermissions
        StaffRole.MANAGER -> managerPermissions
        StaffRole.RECEPTIONIST -> receptionistPermissions
    }

    fun hasPermission(role: StaffRole, permission: Permission): Boolean =
        permission in permissionsFor(role)

    fun hasAnyRole(role: StaffRole, allowedRoles: Set<StaffRole>): Boolean =
        role in allowedRoles
}
