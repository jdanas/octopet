package com.octopet.app

import androidx.compose.ui.graphics.ImageBitmap

/** Android has to copy a picture before reading it. */
internal fun ImageBitmap.readable(): ImageBitmap = this
