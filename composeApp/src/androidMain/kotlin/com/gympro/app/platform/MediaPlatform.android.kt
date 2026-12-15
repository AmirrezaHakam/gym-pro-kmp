package com.gympro.app.platform

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlin.math.min

object AndroidMediaBridge {
    private var launcherRef: WeakReference<ActivityResultLauncher<Array<String>>>? = null
    private var contextRef: WeakReference<Context>? = null
    private var pendingCont: CancellableContinuation<Uri?>? = null

    fun register(context: Context, launcher: ActivityResultLauncher<Array<String>>) {
        contextRef = WeakReference(context.applicationContext)
        launcherRef = WeakReference(launcher)
    }

    fun onUriPicked(uri: Uri?) {
        val cont = pendingCont
        pendingCont = null
        if (cont != null && cont.isActive) {
            cont.resume(uri)
        }
    }

    suspend fun launchImagePicker(): Uri? {
        val launcher = launcherRef?.get() ?: return null
        return suspendCancellableCoroutine { cont ->
            pendingCont?.let { prev ->
                if (prev.isActive) prev.resume(null)
            }
            pendingCont = cont
            cont.invokeOnCancellation {
                if (pendingCont === cont) {
                    pendingCont = null
                }
            }
            launcher.launch(arrayOf("image/jpeg", "image/png", "image/webp"))
        }
    }

    fun resolveContext(): Context? =
        contextRef?.get() ?: GlobalContext.getOrNull()?.getOrNull<Context>()
}

actual suspend fun pickImageFile(): PickedImage? {
    val uri = AndroidMediaBridge.launchImagePicker() ?: return null
    val context = AndroidMediaBridge.resolveContext() ?: return null
    return withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        val mime = resolver.getType(uri)?.lowercase() ?: "image/jpeg"
        val normalizedMime = when {
            mime.contains("png") -> "image/png"
            mime.contains("webp") -> "image/webp"
            else -> "image/jpeg"
        }

        if (rawBytes.size <= MAX_MEMBER_PHOTO_BYTES) {
            return@withContext PickedImage(
                bytes = rawBytes,
                contentType = normalizedMime,
                fileName = "member-photo",
            )
        }

        val compressed = runCatching { compressAndroidBitmap(rawBytes) }.getOrNull()
        if (compressed != null && compressed.size <= MAX_MEMBER_PHOTO_BYTES) {
            PickedImage(
                bytes = compressed,
                contentType = "image/jpeg",
                fileName = "member-photo.jpg",
            )
        } else {
            PickedImage(
                bytes = rawBytes,
                contentType = normalizedMime,
                fileName = "member-photo",
            )
        }
    }
}

private fun compressAndroidBitmap(rawBytes: ByteArray): ByteArray? {
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
    val sizes = listOf(512, 384, 280)
    val qualities = listOf(85, 70, 55, 42)
    try {
        for (maxDim in sizes) {
            val scale = min(1.0f, maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat())
            val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
            val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
            val scaled = if (scale < 1.0f) {
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }
            try {
                for (q in qualities) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, q, out)
                    val candidate = out.toByteArray()
                    if (candidate.size <= MAX_MEMBER_PHOTO_BYTES) {
                        return candidate
                    }
                }
            } finally {
                if (scaled !== decoded) {
                    scaled.recycle()
                }
            }
        }
    } finally {
        decoded.recycle()
    }
    return null
}

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? =
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()

actual fun openExternalUrl(url: String) {
    val context = AndroidMediaBridge.resolveContext() ?: return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
