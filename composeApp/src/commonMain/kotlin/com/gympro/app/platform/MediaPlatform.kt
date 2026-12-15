package com.gympro.app.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.gympro.domain.validation.IranianInputValidator

const val MAX_MEMBER_PHOTO_BYTES = 204_800 // 200 KB

class PickedImage(
    val bytes: ByteArray,
    val contentType: String,
    val fileName: String,
)

expect suspend fun pickImageFile(): PickedImage?

expect fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

expect fun openExternalUrl(url: String)

fun buildWhatsAppUrl(
    iranianMobile: String,
    prefilledMessage: String? = null,
): String? {
    val digits = IranianInputValidator.normalizeDigits(iranianMobile).filter { it.isDigit() }
    val international = when {
        digits.startsWith("09") && digits.length == 11 -> "98${digits.drop(1)}"
        digits.startsWith("989") && digits.length == 12 -> digits
        digits.startsWith("9") && digits.length == 10 -> "98$digits"
        else -> return null
    }
    val base = "https://wa.me/$international"
    val msg = prefilledMessage?.trim()?.takeIf { it.isNotEmpty() } ?: return base
    return "$base?text=${percentEncodeUtf8(msg)}"
}

private fun percentEncodeUtf8(input: String): String {
    val utf8 = input.encodeToByteArray()
    val hex = "0123456789ABCDEF"
    return buildString(utf8.size * 2) {
        for (b in utf8) {
            val unsigned = b.toInt() and 0xFF
            val isUnreserved = (unsigned in 'A'.code..'Z'.code) ||
                (unsigned in 'a'.code..'z'.code) ||
                (unsigned in '0'.code..'9'.code) ||
                unsigned == '-'.code ||
                unsigned == '_'.code ||
                unsigned == '.'.code ||
                unsigned == '~'.code
            if (isUnreserved) {
                append(unsigned.toChar())
            } else {
                append('%')
                append(hex[unsigned ushr 4])
                append(hex[unsigned and 0x0F])
            }
        }
    }
}
