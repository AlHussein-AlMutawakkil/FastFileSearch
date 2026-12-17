package com.example.fastfilesearch.edition

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.fastfilesearch.R

@Composable
fun EditionBrandLogo(
    contentDescription: String?,
    tint: Color,
    standardSize: Dp = 60.dp,
    customSize: Dp = 84.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.ic_mp_brand_logo),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(customSize)
    )
}

@Composable
fun EditionAboutLogoBadge(
    badgeBackground: Color,
    iconTint: Color,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.ic_mp_brand_logo),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(40.dp)
    )
}
