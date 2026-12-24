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

    private val prefs = context.getSharedPreferences("elbendary_prefs", Context.MODE_PRIVATE)
    private val packsRoot: File
        get() = File(context.filesDir, "packs").apply { mkdirs() }

    private val packsRegistryFile: File
        get() = File(context.filesDir, "packs_registry.json")

    fun listPacks(): MutableList<StickerPackMeta> {
        if (!packsRegistryFile.exists()) {
            val defaultPack = StickerPackMeta(id = "elbendary_pack_1", name = "ستيكرات البنداري")
            savePacks(listOf(defaultPack))
            return mutableListOf(defaultPack)
        }
        return try {
            val arr = JSONArray(packsRegistryFile.readText())
            val out = mutableListOf<StickerPackMeta>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(StickerPackMeta(id = o.getString("id"), name = o.getString("name")))
            }
            if (out.isEmpty()) {
                val defaultPack = StickerPackMeta(id = "elbendary_pack_1", name = "ستيكرات البنداري")
                savePacks(listOf(defaultPack))
                mutableListOf(defaultPack)
            } else out
        } catch (e: Exception) {
            mutableListOf(StickerPackMeta(id = "elbendary_pack_1", name = "ستيكرات البنداري"))
        }
    }

    private fun savePacks(packs: List<StickerPackMeta>) {
        val arr = JSONArray()
        packs.forEach {
            val o = JSONObject()
            o.put("id", it.id)
            o.put("name", it.name)
            arr.put(o)
        }
        packsRegistryFile.writeText(arr.toString())
    }

    fun createPack(name: String): StickerPackMeta {
        val clean = name.trim().ifBlank { "باك جديد" }
        val packs = listPacks()
        val id = "pack_${System.currentTimeMillis()}"
        val meta = StickerPackMeta(id = id, name = clean)
        packs.add(meta)
        savePacks(packs)
        getPackDir(id).mkdirs()
        return meta
    }

    fun getPackDir(packId: String): File = File(packsRoot, packId).apply { mkdirs() }

    private fun getIndexFile(packId: String): File = File(getPackDir(packId), "index.json")

    fun listStickers(packId: String): MutableList<StickerItem> {
        val idx = getIndexFile(packId)
        if (!idx.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(idx.readText())
            val out = mutableListOf<StickerItem>()
            val dir = getPackDir(packId)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val fileName = obj.getString("fileName")
                val audioName = obj.optString("audioFileName", "").ifBlank { null }
                if (File(dir, fileName).exists()) {
                    out.add(StickerItem(fileName = fileName, audioFileName = audioName))
                }
            }
            out
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun saveIndex(packId: String, items: List<StickerItem>) {
        val arr = JSONArray()
        items.forEach {
            val obj = JSONObject()
            obj.put("fileName", it.fileName)
            if (!it.audioFileName.isNullOrBlank()) {
                obj.put("audioFileName", it.audioFileName)
            }
            arr.put(obj)
        }
        getIndexFile(packId).writeText(arr.toString())
    }

    fun getVersion(packId: String): Int = prefs.getInt("ver_$packId", 1)

    private fun bumpVersion(packId: String) {
        prefs.edit().putInt("ver_$packId", getVersion(packId) + 1).apply()
    }

    fun renderStickerBitmap(source: Bitmap, topText: String, bottomText: String, addBorder: Boolean = false): Bitmap {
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
        if (addBorder) {
            val borderRect = RectF(left - 8f, top - 8f, left + drawW + 8f, top + drawH + 8f)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
            canvas.drawRoundRect(borderRect, 20f, 20f, borderPaint)
        }
        canvas.drawBitmap(source, null, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

        if (topText.isNotBlank()) drawMemeText(canvas, topText.trim(), size / 2f, 68f)
        if (bottomText.isNotBlank()) drawMemeText(canvas, bottomText.trim(), size / 2f, size - 34f)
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
    fun saveSticker(packId: String, bitmap: Bitmap, audioSource: File?): StickerItem {
        val dir = getPackDir(packId)
        val items = listStickers(packId)
        if (items.size >= 30) throw IllegalStateException("الباك مكتمل (30 ستيكر)")

        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

        var quality = 90
        var bytes: ByteArray
        do {
            val bos = ByteArrayOutputStream()
            bitmap.compress(format, quality, bos)
            bytes = bos.toByteArray()
            quality -= 8
        } while (bytes.size > 98 * 1024 && quality >= 15)

        val stamp = System.currentTimeMillis()
        val fileName = "sticker_$stamp.webp"
        FileOutputStream(File(dir, fileName)).use { it.write(bytes) }

        var savedAudioName: String? = null
        if (audioSource != null && audioSource.exists()) {
            val ext = audioSource.extension.ifBlank { "m4a" }
            savedAudioName = "audio_$stamp.$ext"
            audioSource.copyTo(File(dir, savedAudioName), overwrite = true)
        }

        val trayFile = File(dir, "tray_icon.png")
        if (!trayFile.exists()) {
            val tray = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
            FileOutputStream(trayFile).use { tray.compress(Bitmap.CompressFormat.PNG, 95, it) }
        }

        val item = StickerItem(fileName = fileName, audioFileName = savedAudioName)
        items.add(item)
        saveIndex(packId, items)
        bumpVersion(packId)
        return item
    }

    fun deleteSticker(packId: String, item: StickerItem) {
        val dir = getPackDir(packId)
        File(dir, item.fileName).delete()
        if (!item.audioFileName.isNullOrBlank()) {
            File(dir, item.audioFileName).delete()
        }
        val items = listStickers(packId).filterNot { it.fileName == item.fileName }
        saveIndex(packId, items)
        bumpVersion(packId)
    }

    fun getFile(packId: String, fileName: String): File = File(getPackDir(packId), fileName)
}
