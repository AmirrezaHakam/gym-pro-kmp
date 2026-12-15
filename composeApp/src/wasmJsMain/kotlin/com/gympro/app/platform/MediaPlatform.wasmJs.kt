@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalEncodingApi::class)

package com.gympro.app.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.skia.Image
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private fun launchBrowserImagePicker(
    maxBytes: Int,
    onResult: (dataUrl: String, mimeType: String, fileName: String) -> Unit,
): Unit = js(
    """((limitBytes, cb) => {
        const input = document.createElement('input');
        input.type = 'file';
        input.accept = 'image/jpeg,image/png,image/webp';
        input.style.display = 'none';
        let settled = false;
        const finish = (dataUrl, mime, name) => {
            if (settled) return;
            settled = true;
            window.removeEventListener('focus', onFocus, true);
            if (input.parentNode) input.parentNode.removeChild(input);
            cb(dataUrl || '', mime || '', name || '');
        };
        const onFocus = () => {
            setTimeout(() => {
                if (!settled && (!input.files || input.files.length === 0)) {
                    finish('', '', '');
                }
            }, 400);
        };
        input.addEventListener('cancel', () => finish('', '', ''));
        input.addEventListener('change', () => {
            const file = input.files && input.files[0];
            if (!file) {
                finish('', '', '');
                return;
            }
            const reader = new FileReader();
            reader.onerror = () => finish('', '', '');
            reader.onload = () => {
                const rawDataUrl = typeof reader.result === 'string' ? reader.result : '';
                if (file.size <= limitBytes || !rawDataUrl) {
                    finish(rawDataUrl, file.type || 'image/jpeg', file.name || 'photo');
                    return;
                }
                const img = new Image();
                img.onerror = () => finish(rawDataUrl, file.type || 'image/jpeg', file.name || 'photo');
                img.onload = () => {
                    const maxDims = [512, 384, 280];
                    const qualities = [0.85, 0.72, 0.58, 0.44];
                    for (const maxDim of maxDims) {
                        const scale = Math.min(1, maxDim / Math.max(img.width || 1, img.height || 1));
                        const w = Math.max(1, Math.round(img.width * scale));
                        const h = Math.max(1, Math.round(img.height * scale));
                        const canvas = document.createElement('canvas');
                        canvas.width = w;
                        canvas.height = h;
                        const ctx = canvas.getContext('2d');
                        if (!ctx) break;
                        ctx.fillStyle = '#FFFFFF';
                        ctx.fillRect(0, 0, w, h);
                        ctx.drawImage(img, 0, 0, w, h);
                        for (const q of qualities) {
                            const candidate = canvas.toDataURL('image/jpeg', q);
                            const b64 = candidate.split(',')[1] || '';
                            const approxBytes = Math.floor((b64.length * 3) / 4);
                            if (approxBytes <= limitBytes) {
                                finish(candidate, 'image/jpeg', file.name || 'photo.jpg');
                                return;
                            }
                        }
                    }
                    finish(rawDataUrl, file.type || 'image/jpeg', file.name || 'photo');
                };
                img.src = rawDataUrl;
            };
            reader.readAsDataURL(file);
        });
        document.body.appendChild(input);
        window.addEventListener('focus', onFocus, true);
        input.click();
    })(maxBytes, onResult)"""
)

private fun openBrowserWindow(url: String): Unit = js(
    """((targetUrl) => {
        window.open(targetUrl, '_blank', 'noopener,noreferrer');
    })(url)"""
)

actual suspend fun pickImageFile(): PickedImage? {
    val picked = suspendCancellableCoroutine { cont ->
        launchBrowserImagePicker(MAX_MEMBER_PHOTO_BYTES) { dataUrl, mimeType, fileName ->
            if (!cont.isActive) return@launchBrowserImagePicker
            if (dataUrl.isBlank()) {
                cont.resume(null)
            } else {
                val base64Part = dataUrl.substringAfter("base64,", "")
                val bytes = runCatching { Base64.Default.decode(base64Part) }.getOrNull()
                if (bytes == null || bytes.isEmpty()) {
                    cont.resume(null)
                } else {
                    cont.resume(
                        PickedImage(
                            bytes = bytes,
                            contentType = mimeType.ifBlank { "image/jpeg" },
                            fileName = fileName.ifBlank { "member-photo.jpg" },
                        )
                    )
                }
            }
        }
    }
    return picked
}

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

actual fun openExternalUrl(url: String) {
    runCatching { openBrowserWindow(url) }
}
