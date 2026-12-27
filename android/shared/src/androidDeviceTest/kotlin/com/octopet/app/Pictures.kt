package com.octopet.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** A captured picture lives in graphics memory, where its pixels can't be read. */
internal fun ImageBitmap.readable(): ImageBitmap = asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).asImageBitmap()
