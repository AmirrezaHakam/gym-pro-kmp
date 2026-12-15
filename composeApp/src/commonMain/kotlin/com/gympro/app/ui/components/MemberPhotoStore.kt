package com.gympro.app.ui.components

import androidx.compose.ui.graphics.ImageBitmap
import com.gympro.app.platform.decodeImageBitmap
import com.gympro.domain.repository.MemberRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class MemberPhotoEntry(
    val bitmap: ImageBitmap? = null,
    val loaded: Boolean = false,
    val version: Int = 0,
)

class MemberPhotoStore(
    private val memberRepository: MemberRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val inFlightIds = mutableSetOf<String>()

    private val _photos = MutableStateFlow<Map<String, MemberPhotoEntry>>(emptyMap())
    val photos: StateFlow<Map<String, MemberPhotoEntry>> = _photos.asStateFlow()

    fun ensureLoaded(memberId: String, hasPhoto: Boolean) {
        if (!hasPhoto) return
        val existing = _photos.value[memberId]
        if (existing != null && existing.loaded) return

        scope.launch {
            val shouldFetch = mutex.withLock {
                val current = _photos.value[memberId]
                if ((current != null && current.loaded) || memberId in inFlightIds) {
                    false
                } else {
                    inFlightIds += memberId
                    true
                }
            }
            if (!shouldFetch) return@launch

            try {
                memberRepository.getMemberPhotoBytes(memberId).fold(
                    onSuccess = { bytes ->
                        val decoded = bytes?.let { decodeImageBitmap(it) }
                        _photos.update { map ->
                            val prevVersion = map[memberId]?.version ?: 0
                            map + (
                                memberId to MemberPhotoEntry(
                                    bitmap = decoded,
                                    loaded = true,
                                    version = prevVersion + 1,
                                )
                            )
                        }
                    },
                    onFailure = {
                        // Do not mark loaded=true on transient error so retry on next render can work
                    },
                )
            } finally {
                mutex.withLock {
                    inFlightIds -= memberId
                }
            }
        }
    }

    fun putPhotoBytes(memberId: String, bytes: ByteArray) {
        val decoded = decodeImageBitmap(bytes)
        _photos.update { map ->
            val prevVersion = map[memberId]?.version ?: 0
            map + (
                memberId to MemberPhotoEntry(
                    bitmap = decoded,
                    loaded = true,
                    version = prevVersion + 1,
                )
            )
        }
    }

    fun invalidate(memberId: String) {
        _photos.update { map -> map - memberId }
    }

    fun clearAll() {
        _photos.value = emptyMap()
    }
}
