package com.elbendary.stickers

data class StickerItem(
    val fileName: String,
    val emojis: List<String> = listOf("😂", "🔥"),
    val audioFileName: String? = null
)

data class StickerPackMeta(
    val id: String,
    val name: String,
    val publisher: String = "ElBendary Studio",
    val trayIconFile: String = "tray_icon.png"
)
