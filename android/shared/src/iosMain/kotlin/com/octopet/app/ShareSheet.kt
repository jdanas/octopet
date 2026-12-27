@file:OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)

package com.octopet.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIImage
import platform.UIKit.UIViewController

/** Opens the iOS share sheet on top of [host]. "Save Image" there needs NSPhotoLibraryAddUsageDescription in Info.plist. */
internal class ShareSheet(private val host: () -> UIViewController) : ImageSharer {
    override suspend fun share(image: ImageBitmap) {
        val picture = withContext(Dispatchers.Default) { UIImage(data = image.toPng()) }
        val sheet = UIActivityViewController(activityItems = listOf(picture), applicationActivities = null)
        host().presentViewController(sheet, animated = true, completion = null)
    }
}

internal fun ImageBitmap.toPng(): NSData {
    val png = Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG) ?: error("The picture can't be encoded")
    return png.bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = png.size.toULong()) }
}
