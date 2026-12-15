package com.gympro.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MemberAvatar(
    memberId: String,
    fullName: String,
    hasPhoto: Boolean,
    photoStore: MemberPhotoStore?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    val photoMapState = photoStore?.photos?.collectAsState()
    val entry = photoMapState?.value?.get(memberId)

    LaunchedEffect(memberId, hasPhoto, entry?.loaded) {
        if (hasPhoto && photoStore != null && entry?.loaded != true) {
            photoStore.ensureLoaded(memberId, true)
        }
    }

    val initial = fullName.trim().firstOrNull()?.toString() ?: "؟"
    val fontSize = when {
        size >= 80.dp -> 28.sp
        size >= 56.dp -> 20.sp
        else -> 16.sp
    }

    Surface(
        modifier = modifier.size(size),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
    ) {
        val bitmap = entry?.bitmap
        if (hasPhoto && bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "تصویر $fullName",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Text(
                    text = initial,
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}
