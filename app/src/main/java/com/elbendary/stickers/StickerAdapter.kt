package com.elbendary.stickers

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.elbendary.stickers.databinding.ItemStickerCardBinding

class StickerAdapter(
    private val storage: StickerStorage,
    private val onDelete: (StickerItem) -> Unit
) : RecyclerView.Adapter<StickerAdapter.VH>() {

    private val items = mutableListOf<StickerItem>()

    fun submitList(newItems: List<StickerItem>) {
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
        val file = storage.getStickerFile(item.fileName)
        if (file.exists()) {
            holder.binding.imgSticker.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        }
        holder.binding.btnDelete.setOnClickListener { onDelete(item) }
    }
}
