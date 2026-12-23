package com.elbendary.stickers

data class StickerItem(
    val fileName: String,
    val emojis: List<String> = listOf("😂", "🔥")
)

object PackMeta {
    const val IDENTIFIER = "elbendary_pack_1"
    const val NAME = "ستيكرات البنداري"
    const val PUBLISHER = "ElBendary Studio"
    const val TRAY_ICON_FILE = "tray_icon.png"
    const val IMAGE_DATA_VERSION = "1"
}
