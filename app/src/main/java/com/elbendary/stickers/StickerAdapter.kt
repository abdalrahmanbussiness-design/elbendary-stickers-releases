package com.elbendary.stickers

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.elbendary.stickers.databinding.ItemStickerCardBinding

class StickerAdapter(
    private val storage: StickerStorage,
    private val onDelete: (StickerItem) -> Unit,
    private val onAudioTap: (StickerItem) -> Unit
) : RecyclerView.Adapter<StickerAdapter.VH>() {

    private var currentPackId: String = "elbendary_pack_1"
    private val items = mutableListOf<StickerItem>()

    fun submitList(packId: String, newItems: List<StickerItem>) {
        currentPackId = packId
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    inner class VH(val binding: ItemStickerCardBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemStickerCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val file = storage.getFile(currentPackId, item.fileName)
        if (file.exists()) {
            holder.binding.imgSticker.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        }
        holder.binding.btnDelete.setOnClickListener { onDelete(item) }
        if (!item.audioFileName.isNullOrBlank()) {
            holder.binding.btnAudioBadge.visibility = View.VISIBLE
            holder.binding.btnAudioBadge.setOnClickListener { onAudioTap(item) }
        } else {
            holder.binding.btnAudioBadge.visibility = View.GONE
        }
    }
}
