package com.gympro.app.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.Locale
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.swing.SwingUtilities
import kotlin.coroutines.resume
import kotlin.math.min

actual suspend fun pickImageFile(): PickedImage? {
    val selectedFile: File? = suspendCancellableCoroutine { cont ->
        SwingUtilities.invokeLater {
            val dialog = FileDialog(null as Frame?, "انتخاب تصویر عضو (حداکثر ۲۰۰ کیلوبایت)", FileDialog.LOAD)
            dialog.setFilenameFilter { _, name ->
                val lower = name.lowercase(Locale.ROOT)
                lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                    lower.endsWith(".png") || lower.endsWith(".webp")
            }
            dialog.isVisible = true
            val file = if (dialog.file != null && dialog.directory != null) {
                File(dialog.directory, dialog.file)
            } else {
                null
            }
            dialog.dispose()
            if (cont.isActive) cont.resume(file)
        }
    }

    val file = selectedFile ?: return null
    return withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        val rawBytes = file.readBytes()
        val ext = file.extension.lowercase(Locale.ROOT)
        val rawContentType = when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }

        if (rawBytes.size <= MAX_MEMBER_PHOTO_BYTES) {
            return@withContext PickedImage(
                bytes = rawBytes,
                contentType = rawContentType,
                fileName = file.name,
            )
        }

        // Try downscaling/compressing oversized JPEG/PNG to <= MAX_MEMBER_PHOTO_BYTES
        val compressed = runCatching { compressToJpegUnderLimit(rawBytes) }.getOrNull()
        if (compressed != null && compressed.size <= MAX_MEMBER_PHOTO_BYTES) {
            PickedImage(
                bytes = compressed,
                contentType = "image/jpeg",
                fileName = file.nameWithoutExtension + ".jpg",
            )
        } else {
            PickedImage(
                bytes = rawBytes,
                contentType = rawContentType,
                fileName = file.name,
            )
        }
    }
}

private fun compressToJpegUnderLimit(rawBytes: ByteArray): ByteArray? {
    val original = ImageIO.read(ByteArrayInputStream(rawBytes)) ?: return null
    val sizes = listOf(512, 384, 280)
    val qualities = listOf(0.85f, 0.72f, 0.58f, 0.45f)

    for (maxDim in sizes) {
        val scale = min(1.0, maxDim.toDouble() / maxOf(original.width, original.height).toDouble())
        val targetW = (original.width * scale).toInt().coerceAtLeast(1)
        val targetH = (original.height * scale).toInt().coerceAtLeast(1)
        val rgbImage = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
        val g: Graphics2D = rgbImage.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.color = java.awt.Color.WHITE
            g.fillRect(0, 0, targetW, targetH)
            g.drawImage(original, 0, 0, targetW, targetH, null)
        } finally {
            g.dispose()
        }

        for (q in qualities) {
            val out = ByteArrayOutputStream()
            val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull() ?: return null
            try {
                ImageIO.createImageOutputStream(out).use { ios ->
                    writer.output = ios
                    val param = writer.defaultWriteParam
                    if (param.canWriteCompressed()) {
                        param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                        param.compressionQuality = q
                    }
                    writer.write(null, IIOImage(rgbImage, null, null), param)
                }
            } finally {
                writer.dispose()
            }
            val candidate = out.toByteArray()
            if (candidate.size <= MAX_MEMBER_PHOTO_BYTES) {
                return candidate
            }
        }
    }
    return null
}

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

actual fun openExternalUrl(url: String) {
    runCatching {
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().browse(URI(url))
        }
    }
}
