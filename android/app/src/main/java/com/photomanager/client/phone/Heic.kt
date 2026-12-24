package com.photomanager.client.phone

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer

/**
 * Android's own HEIC decoder, for the library on this phone.
 *
 * `pm_phone.py` calls it by its name: there is no HEIC decoder built for Python
 * on Android, and every phone since Android 9 has one. [ImageDecoder] and not
 * BitmapFactory, because it alone turns the picture the way the photo says.
 */
object Heic {
    @JvmStatic fun can(): Boolean = Build.VERSION.SDK_INT >= 28

    /** Width and height, the right way up, without decoding the picture. */
    @RequiresApi(28)
    @JvmStatic fun size(file: ByteArray): IntArray {
        var got: IntArray? = null
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(file))) { _, info, _ ->
                got = intArrayOf(info.size.width, info.size.height)
                throw Enough()             // the one way to stop before the pixels
            }
        } catch (e: Enough) { }
        return got ?: throw java.io.IOException("not a picture")
    }

    /** The pixels at this size, four bytes each: red, green, blue and one to skip. */
    @RequiresApi(28)
    @JvmStatic fun pixels(file: ByteArray, wide: Int, tall: Int): ByteArray {
        var bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(file))) { d, info, _ ->
            // 200 million pixels are 800 megabytes, and Android ends an app for that.
            // Then the decoder does leave some out, and the rest is scaled below.
            var by = 1
            while (info.size.width.toLong() / by * (info.size.height / by) > MOST) by *= 2
            if (by > 1) d.setTargetSampleSize(by)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE          // the other kind cannot be read back
            d.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        }
        // Ten bits a colour, from some phones, comes as something else.
        if (bitmap.config != Bitmap.Config.ARGB_8888) bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false).also { bitmap.recycle() }
        // Scaled here and not by the decoder, which leaves pixels out: a thin
        // line then breaks up, and Find blurry takes that for sharpness.
        if (bitmap.width != wide || bitmap.height != tall)
            bitmap = Bitmap.createScaledBitmap(bitmap, wide, tall, true).also { bitmap.recycle() }
        return try { ByteArray(wide * tall * 4).also { bitmap.copyPixelsToBuffer(ByteBuffer.wrap(it)) } }
               finally { bitmap.recycle() }
    }

    private const val MOST = 51_000_000L

    private class Enough : RuntimeException()
}
