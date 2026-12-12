package com.forgelab.ai.core

/**
 * Application roles. Authorization is enforced by repositories/services through
 * [Authorizer], never by hiding UI alone.
 */
enum class Role(val label: String) {
    OWNER("Owner"),
    ADMIN("Admin"),
    VIP("VIP User");

    val permissions: Set<Permission> get() = Permissions.of(this)

    fun can(permission: Permission): Boolean = permission in permissions
}

enum class Permission {
    AI_CHAT,
    AI_MODELS_CONFIGURE,
    PROMPTS_PERSONAL,
    PROMPTS_MANAGE,
    MONITOR_READ,
    SSH_CONNECT,
    SSH_EXEC_RESTRICTED,
    SSH_EXEC_FULL,
    FILES_READ,
    FILES_WRITE,
    FILES_DELETE,
    FILES_DOWNLOAD,
    SECRETS_VIEW_MASKED,
    SECRETS_REVEAL,
    SECRETS_EDIT,
    BACKUP_CREATE,
    BACKUP_RESTORE,
    BACKUP_DOWNLOAD,
    USERS_VIEW,
    USERS_MANAGE,
    SYSTEM_SETTINGS,
    AUDIT_VIEW
}

object Permissions {
    private val owner = Permission.entries.toSet()
    private val admin = setOf(
        Permission.AI_CHAT,
        Permission.PROMPTS_PERSONAL,
        Permission.MONITOR_READ,
        Permission.SSH_CONNECT,
        Permission.SSH_EXEC_RESTRICTED,
        Permission.FILES_READ,
        Permission.FILES_WRITE,
        Permission.FILES_DOWNLOAD,
        Permission.BACKUP_CREATE,
        Permission.BACKUP_DOWNLOAD,
        Permission.USERS_VIEW,
        Permission.AUDIT_VIEW
    )
    private val vip = setOf(
        Permission.AI_CHAT,
        Permission.PROMPTS_PERSONAL,
        Permission.MONITOR_READ,
        Permission.FILES_READ,
        Permission.FILES_DOWNLOAD
    )

    fun of(role: Role): Set<Permission> = when (role) {
        Role.OWNER -> owner
        Role.ADMIN -> admin
        Role.VIP -> vip
    }
}

class AuthorizationException(message: String) : SecurityException(message)

/** Trusted boundary used by every privileged operation. */
class Authorizer(private val roleProvider: () -> Role?) {

    fun require(permission: Permission): Role {
        val role = roleProvider() ?: throw AuthorizationException("Not signed in")
        if (!role.can(permission)) {
            throw AuthorizationException("${role.label} is not allowed to ${permission.name.lowercase().replace('_', ' ')}")
        }
        return role
    }

    fun can(permission: Permission): Boolean = roleProvider()?.can(permission) == true
}

/** Restricted file trees for non-owner roles, resolved through [PathGuard]. */
object FileScope {
    val defaultRestrictedRoots = listOf("/opt", "/var/www", "/home", "/srv", "/var/log")

    fun rootsFor(role: Role, configuredRoots: List<String>): List<String> =
        if (role == Role.OWNER) listOf("/") else configuredRoots.ifEmpty { defaultRestrictedRoots }
}
