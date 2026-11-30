package com.gympro.server.plugins

import com.gympro.domain.model.StaffRole
import com.gympro.domain.rbac.Permission
import com.gympro.domain.rbac.RbacPolicy
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.auth.AuthenticationChecked
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext

data class AuthenticatedStaff(
    val staffId: String,
    val role: StaffRole,
    val deviceId: String,
)

fun ApplicationCall.requireStaff(): AuthenticatedStaff {
    val principal = principal<JWTPrincipal>()
        ?: throw AppException(
            status = HttpStatusCode.Unauthorized,
            code = "UNAUTHORIZED",
            messageFa = "احراز هویت الزامی است.",
        )
    val staffId = principal.subject
        ?: throw AppException(
            status = HttpStatusCode.Unauthorized,
            code = "INVALID_TOKEN",
            messageFa = "توکن نامعتبر است.",
        )
    val roleStr = principal.getClaim("role", String::class)
    val role = roleStr?.let { runCatching { StaffRole.valueOf(it) }.getOrNull() }
        ?: throw AppException(
            status = HttpStatusCode.Unauthorized,
            code = "INVALID_TOKEN",
            messageFa = "نقش کاربری در توکن نامعتبر است.",
        )
    val deviceId = principal.getClaim("deviceId", String::class) ?: "unknown"
    return AuthenticatedStaff(staffId = staffId, role = role, deviceId = deviceId)
}

class RbacConfig {
    var allowedRoles: Set<StaffRole> = emptySet()
    var requiredPermission: Permission? = null
}

val RbacPlugin = createRouteScopedPlugin(
    name = "RbacPlugin",
    createConfiguration = ::RbacConfig,
) {
    val allowedRoles = pluginConfig.allowedRoles
    val requiredPermission = pluginConfig.requiredPermission

    on(AuthenticationChecked) { call ->
        val staff = call.requireStaff()
        val roleOk = allowedRoles.isEmpty() || RbacPolicy.hasAnyRole(staff.role, allowedRoles)
        val permOk = requiredPermission == null || RbacPolicy.hasPermission(staff.role, requiredPermission)
        if (!roleOk || !permOk) {
            throw AppException(
                status = HttpStatusCode.Forbidden,
                code = "RBAC_DENIED",
                messageFa = "شما مجوز دسترسی به این بخش را ندارید.",
                details = mapOf("role" to staff.role.name),
            )
        }
    }
}

private class RoleRouteSelector(private val tag: String) : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int): RouteSelectorEvaluation =
        RouteSelectorEvaluation.Transparent

    override fun toString(): String = "(rbac:$tag)"
}

fun Route.requireRoles(vararg roles: StaffRole, build: Route.() -> Unit): Route {
    val authorizedRoute = createChild(RoleRouteSelector(roles.joinToString(",")))
    authorizedRoute.install(RbacPlugin) {
        allowedRoles = roles.toSet()
    }
    authorizedRoute.build()
    return authorizedRoute
}

fun Route.requirePermission(permission: Permission, build: Route.() -> Unit): Route {
    val authorizedRoute = createChild(RoleRouteSelector(permission.name))
    authorizedRoute.install(RbacPlugin) {
        requiredPermission = permission
    }
    authorizedRoute.build()
    return authorizedRoute
}
