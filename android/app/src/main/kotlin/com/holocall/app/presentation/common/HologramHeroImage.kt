package com.holocall.app.presentation.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.holocall.app.R

/** Shared HOLOCALL hero artwork used across splash and first-run welcome. */
@Composable
fun HologramHeroImage(
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .shadow(elevation = 20.dp, shape = shape, ambientColor = Color(0xFF42CFFF).copy(alpha = 0.2f))
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF0B1730), Color(0xFF17234A), Color(0xFF421D68)),
                ),
            )
            .semantics { contentDescription = "HOLOCALL human hologram emerging from a smartphone" },
    ) {
        Image(
            painter = painterResource(R.drawable.holocall_hologram_hero),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
