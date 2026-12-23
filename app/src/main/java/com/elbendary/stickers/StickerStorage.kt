package com.elbendary.stickers

import android.content.Context
import android.graphics.*
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class StickerStorage(private val context: Context) {

    private val packDir: File
        get() = File(context.filesDir, "packs/${PackMeta.IDENTIFIER}").apply { mkdirs() }

    private val indexFile: File
        get() = File(packDir, "index.json")

    fun getPackDir(): File = packDir

    fun listStickers(): MutableList<StickerItem> {
        if (!indexFile.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(indexFile.readText())
            val out = mutableListOf<StickerItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val fileName = obj.getString("fileName")
                if (File(packDir, fileName).exists()) {
                    out.add(StickerItem(fileName = fileName))
                }
            }
            out
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun saveIndex(items: List<StickerItem>) {
        val arr = JSONArray()
        items.forEach {
            val obj = JSONObject()
            obj.put("fileName", it.fileName)
            arr.put(obj)
        }
        indexFile.writeText(arr.toString())
    }

    fun getVersion(): Int {
        val pref = context.getSharedPreferences("elbendary_prefs", Context.MODE_PRIVATE)
        return pref.getInt("pack_version", 1)
    }

    private fun bumpVersion() {
        val pref = context.getSharedPreferences("elbendary_prefs", Context.MODE_PRIVATE)
        pref.edit().putInt("pack_version", getVersion() + 1).apply()
    }

    fun renderStickerBitmap(source: Bitmap, topText: String, bottomText: String): Bitmap {
        val size = 512
        val margin = 16
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val maxDim = (size - margin * 2).toFloat()
        val scale = minOf(maxDim / source.width, maxDim / source.height)
        val drawW = source.width * scale
        val drawH = source.height * scale
        val left = (size - drawW) / 2f
        val top = (size - drawH) / 2f

        val rect = RectF(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(source, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

        if (topText.isNotBlank()) {
            drawMemeText(canvas, topText.trim(), size / 2f, 68f)
        }
        if (bottomText.isNotBlank()) {
            drawMemeText(canvas, bottomText.trim(), size / 2f, size - 34f)
        }
        return out
    }

    private fun drawMemeText(canvas: Canvas, text: String, x: Float, y: Float) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = 9f
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.FILL
        }
        canvas.drawText(text, x, y, stroke)
        canvas.drawText(text, x, y, fill)
    }

    @Suppress("DEPRECATION")
    fun saveSticker(bitmap: Bitmap): StickerItem {
        val items = listStickers()
        if (items.size >= 30) throw IllegalStateException("الباك مكتمل (30 ستيكر)")

        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

        // Auto-compress to stay strictly under WhatsApp's 100 KB static limit
        var quality = 90
        var bytes: ByteArray
        do {
            val bos = ByteArrayOutputStream()
            bitmap.compress(format, quality, bos)
            bytes = bos.toByteArray()
            quality -= 8
        } while (bytes.size > 98 * 1024 && quality >= 15)

        val fileName = "sticker_${System.currentTimeMillis()}.webp"
        FileOutputStream(File(packDir, fileName)).use { it.write(bytes) }

        val trayFile = File(packDir, PackMeta.TRAY_ICON_FILE)
        if (!trayFile.exists()) {
            val tray = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
            FileOutputStream(trayFile).use { tray.compress(Bitmap.CompressFormat.PNG, 95, it) }
        }

        val item = StickerItem(fileName = fileName)
        items.add(item)
        saveIndex(items)
        bumpVersion()
        return item
    }

    fun deleteSticker(fileName: String) {
        val items = listStickers().filterNot { it.fileName == fileName }
        File(packDir, fileName).delete()
        saveIndex(items)
        bumpVersion()
    }

    fun getStickerFile(fileName: String): File = File(packDir, fileName)
}
