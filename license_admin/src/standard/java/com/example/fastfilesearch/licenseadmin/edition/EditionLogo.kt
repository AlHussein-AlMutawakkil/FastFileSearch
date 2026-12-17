package com.example.fastfilesearch.licenseadmin.edition

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.example.fastfilesearch.licenseadmin.R

@Composable
fun AdminEditionBrandLogo(
    standardSize: Dp,
    customSize: Dp,
    tint: Color,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    Icon(
        painter = painterResource(id = R.drawable.ic_encrypted_shield),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(standardSize)
    )
}
