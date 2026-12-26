package com.octopet.app

import androidx.compose.ui.graphics.ImageBitmap

/** Opens the phone's share sheet for a picture. Each platform has its own. */
fun interface ImageSharer {
    suspend fun share(image: ImageBitmap)
}
