package com.greywolf.relay.lock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.util.UUID

/**
 * Photos for the lock screen background. A picked photo is copied (downscaled to 1440 px) into the app's own files,
 * so the lock still has it if the original is deleted. Blur is done here in software (Compose's blur needs Android
 * 12; the OnePlus 6T runs 11): shrink the photo, box-blur the small copy, and let the screen scale it up smoothly.
 */
object LockPhoto {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 3
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "lock_bg").apply { mkdirs() }

    /** Copies the picked photo in; returns its file name, or null if it couldn't be read. */
    fun import(ctx: Context, uri: Uri): String? = runCatching {
        val src: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                val w = info.size.width; val h = info.size.height
                val scale = minOf(1f, 1440f / maxOf(w, h))
                d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        }
        val name = "bg-${UUID.randomUUID().toString().take(8)}.jpg"
        File(dir(ctx), name).outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        name
    }.getOrNull()

    /** Deletes photos no lock uses any more. */
    fun prune(ctx: Context, keep: Set<String>) {
        dir(ctx).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    fun load(ctx: Context, name: String, blur: Int): ImageBitmap? {
        if (name.isBlank()) return null
        val key = "$name@$blur"
        synchronized(cache) { cache[key]?.let { return it } }
        val f = File(dir(ctx), name)
        if (!f.exists()) return null
        val bmp = runCatching { BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) }.getOrNull() ?: return null
        val out = blurred(bmp, blur).asImageBitmap()
        synchronized(cache) { cache[key] = out }
        return out
    }

    /** Blur 0–100 by shrinking, then three box-blur passes on the small copy. */
    fun blurred(src: Bitmap, blur: Int): Bitmap {
        if (blur <= 0) return src
        val factor = 1f + blur / 5f                      // 100 → 1/21 size
        val w = (src.width / factor).toInt().coerceAtLeast(8)
        val h = (src.height / factor).toInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val r = if (blur < 25) 1 else 2
        repeat(3) { boxPass(px, w, h, r, horizontal = true); boxPass(px, w, h, r, horizontal = false) }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun boxPass(px: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val tmp = IntArray(len)
        for (line in 0 until lines) {
            fun idx(i: Int) = if (horizontal) line * w + i else i * w + line
            for (i in 0 until len) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var n = 0
                for (k in -r..r) {
                    val j = (i + k).coerceIn(0, len - 1)
                    val c = px[idx(j)]
                    a += c ushr 24; rr += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; n++
                }
                tmp[i] = ((a / n) shl 24) or ((rr / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
            for (i in 0 until len) px[idx(i)] = tmp[i]
        }
    }
}
