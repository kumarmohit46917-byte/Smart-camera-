package com.aismartcamera.coach.storage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

/**
 * Physically normalizes JPEG EXIF rotation and optionally mirrors horizontally
 * so every Gallery app and Share target displays the exact orientation the user chose
 * (avoids inconsistent EXIF flip tags ignored by many Android apps).
 */
object ImageMirrorHelper {

    fun processCapturedFile(file: File, mirrorHorizontal: Boolean): File {
        if (!file.exists()) return file
        return try {
            val exif = ExifInterface(file.absolutePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )

            val matrix = Matrix()
            var needsTransform = mirrorHorizontal

            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> {
                    matrix.postRotate(90f); needsTransform = true
                }
                ExifInterface.ORIENTATION_ROTATE_180 -> {
                    matrix.postRotate(180f); needsTransform = true
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> {
                    matrix.postRotate(270f); needsTransform = true
                }
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                    matrix.postScale(-1f, 1f); needsTransform = true
                }
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    matrix.postScale(1f, -1f); needsTransform = true
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f); matrix.postScale(-1f, 1f); needsTransform = true
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f); matrix.postScale(-1f, 1f); needsTransform = true
                }
            }

            if (mirrorHorizontal) {
                matrix.postScale(-1f, 1f)
            }

            if (!needsTransform) return file

            val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return file
            val transformed = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            if (transformed != bitmap) bitmap.recycle()

            FileOutputStream(file).use { out ->
                transformed.compress(Bitmap.CompressFormat.JPEG, 98, out)
            }
            transformed.recycle()

            // Reset EXIF orientation so Gallery won't rotate or flip it a second time
            val outExif = ExifInterface(file.absolutePath)
            outExif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            outExif.saveAttributes()
            file
        } catch (e: Exception) {
            file
        }
    }

    fun flipFileHorizontally(file: File): File {
        if (!file.exists()) return file
        return try {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return file
            val matrix = Matrix().apply { postScale(-1f, 1f) }
            val flipped = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            if (flipped != bitmap) bitmap.recycle()
            FileOutputStream(file).use { out ->
                flipped.compress(Bitmap.CompressFormat.JPEG, 98, out)
            }
            flipped.recycle()
            file
        } catch (e: Exception) {
            file
        }
    }
}
