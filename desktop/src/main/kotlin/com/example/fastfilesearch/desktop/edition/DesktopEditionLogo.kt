package com.example.fastfilesearch.desktop.edition

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import javax.imageio.ImageIO

internal fun loadDesktopBrandBitmap(resourceName: String?): ImageBitmap? {
    if (resourceName.isNullOrBlank()) return null
    return try {
        Thread.currentThread().contextClassLoader.getResourceAsStream(resourceName)?.use { stream ->
            ImageIO.read(stream)?.toComposeImageBitmap()
        }
    } catch (_: Throwable) {
        null
    }
}

@Composable
internal fun DesktopEditionLogo(
    fallbackIcon: ImageVector,
    standardSize: Dp,
    customSize: Dp,
    tint: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val resourceName = DesktopEditionConfig.current.brandLogoResource
    val bitmap = remember(resourceName) { loadDesktopBrandBitmap(resourceName) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(customSize)
        )
    } else {
        Icon(
            imageVector = fallbackIcon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier.size(standardSize)
        )
    }
}
