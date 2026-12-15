package com.gympro.server.service

import com.gympro.domain.model.AuditSeverity
import com.gympro.domain.model.Member
import com.gympro.server.config.ServerConfig
import com.gympro.server.db.MembersTable
import com.gympro.server.plugins.AppException
import com.gympro.server.service.MemberAndPlanService.Companion.toMember
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

class MemberPhotoService(
    private val database: Database,
    private val config: ServerConfig,
) {
    private val membersDir: Path
        get() = Paths.get(config.mediaDir, "members").toAbsolutePath().normalize()

    fun uploadPhoto(staffId: String, memberId: String, bytes: ByteArray): Member {
        if (bytes.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "EMPTY_PHOTO",
                messageFa = "فایل تصویر خالی است.",
            )
        }
        if (bytes.size > MAX_PHOTO_BYTES) {
            throw AppException(
                status = HttpStatusCode.PayloadTooLarge,
                code = "PHOTO_TOO_LARGE",
                messageFa = "حجم تصویر نباید بیشتر از ۲۰۰ کیلوبایت باشد.",
                details = mapOf("maxBytes" to MAX_PHOTO_BYTES.toString(), "actualBytes" to bytes.size.toString()),
            )
        }

        val detected = detectImageFormat(bytes)
            ?: throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_IMAGE_FORMAT",
                messageFa = "فرمت فایل تصویر معتبر نیست. فقط JPEG، PNG یا WebP پشتیبانی می‌شود.",
            )

        val existingMember = transaction(database) {
            MembersTable.selectAll()
                .where { MembersTable.id eq memberId }
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "MEMBER_NOT_FOUND",
                    messageFa = "عضو مورد نظر یافت نشد.",
                )
        }
        val memberName = existingMember[MembersTable.fullName]
        val oldFilename = existingMember[MembersTable.photoFilename]

        val safeMemberKey = memberId.replace(Regex("[^A-Za-z0-9_-]"), "")
        if (safeMemberKey.isEmpty()) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_MEMBER_ID",
                messageFa = "شناسه عضو نامعتبر است.",
            )
        }

        val dir = membersDir
        Files.createDirectories(dir)

        val targetFilename = "$safeMemberKey.${detected.extension}"
        val targetPath = dir.resolve(targetFilename).normalize()
        if (!targetPath.startsWith(dir)) {
            throw AppException(
                status = HttpStatusCode.BadRequest,
                code = "INVALID_PHOTO_PATH",
                messageFa = "مسیر ذخیره تصویر نامعتبر است.",
            )
        }

        val tempFile = Files.createTempFile(dir, "$safeMemberKey-", ".tmp")
        try {
            Files.write(tempFile, bytes)
            try {
                Files.move(tempFile, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            runCatching { Files.deleteIfExists(tempFile) }
        }

        // Remove stale files with alternate extensions or old filename
        for (ext in ALLOWED_EXTENSIONS) {
            if (ext != detected.extension) {
                runCatching { Files.deleteIfExists(dir.resolve("$safeMemberKey.$ext")) }
            }
        }
        if (!oldFilename.isNullOrBlank() && oldFilename != targetFilename) {
            val oldPath = dir.resolve(oldFilename).normalize()
            if (oldPath.startsWith(dir)) {
                runCatching { Files.deleteIfExists(oldPath) }
            }
        }

        val nowMs = System.currentTimeMillis()
        return transaction(database) {
            MembersTable.update({ MembersTable.id eq memberId }) {
                it[photoFilename] = targetFilename
                it[updatedAtMs] = nowMs
            }
            AuditService.appendInTx(
                staffId = staffId,
                actionType = "MEMBER_PHOTO_UPDATED",
                severity = AuditSeverity.INFO,
                entityType = "MEMBER",
                entityId = memberId,
                description = "به‌روزرسانی تصویر عضو $memberName (${detected.extension.uppercase()}, ${bytes.size} بایت)",
                metadataJson = """{"filename":"$targetFilename","sizeBytes":${bytes.size},"contentType":"${detected.mimeType}"}""",
                timestampMs = nowMs,
            )
            MembersTable.selectAll()
                .where { MembersTable.id eq memberId }
                .single()
                .toMember()
        }
    }

    fun loadPhoto(memberId: String): Pair<ByteArray, ContentType> {
        val row = transaction(database) {
            MembersTable.selectAll()
                .where { MembersTable.id eq memberId }
                .limit(1)
                .firstOrNull()
                ?: throw AppException(
                    status = HttpStatusCode.NotFound,
                    code = "MEMBER_NOT_FOUND",
                    messageFa = "عضو مورد نظر یافت نشد.",
                )
        }
        val filename = row[MembersTable.photoFilename]?.takeIf { it.isNotBlank() }
            ?: throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PHOTO_NOT_FOUND",
                messageFa = "تصویری برای این عضو ثبت نشده است.",
            )

        val dir = membersDir
        val filePath = dir.resolve(filename).normalize()
        if (!filePath.startsWith(dir) || !Files.isRegularFile(filePath)) {
            throw AppException(
                status = HttpStatusCode.NotFound,
                code = "PHOTO_NOT_FOUND",
                messageFa = "فایل تصویر عضو یافت نشد.",
            )
        }

        val ext = filename.substringAfterLast('.', "").lowercase()
        val contentType = when (ext) {
            "jpg", "jpeg" -> ContentType.Image.JPEG
            "png" -> ContentType.Image.PNG
            "webp" -> ContentType("image", "webp")
            else -> ContentType.Application.OctetStream
        }
        return Files.readAllBytes(filePath) to contentType
    }

    private data class DetectedImage(
        val extension: String,
        val mimeType: String,
    )

    companion object {
        const val MAX_PHOTO_BYTES = 204_800 // 200 KB
        private val ALLOWED_EXTENSIONS = listOf("jpg", "png", "webp")

        private fun detectImageFormat(bytes: ByteArray): DetectedImage? {
            // JPEG: FF D8 FF
            if (bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            ) {
                return DetectedImage("jpg", "image/jpeg")
            }
            // PNG: 89 50 4E 47 0D 0A 1A 0A
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() &&
                bytes[5] == 0x0A.toByte() &&
                bytes[6] == 0x1A.toByte() &&
                bytes[7] == 0x0A.toByte()
            ) {
                return DetectedImage("png", "image/png")
            }
            // WebP: RIFF....WEBP
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() &&
                bytes[11] == 'P'.code.toByte()
            ) {
                return DetectedImage("webp", "image/webp")
            }
            return null
        }
    }
}
