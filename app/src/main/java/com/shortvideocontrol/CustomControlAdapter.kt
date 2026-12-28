package com.shortvideocontrol

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.shortvideocontrol.config.CustomControlPoint
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.databinding.ItemCustomControlBinding
import com.shortvideocontrol.input.GamepadKeys

class CustomControlAdapter(
    private val onDelete: (CustomControlPoint) -> Unit,
) : ListAdapter<CustomControlPoint, CustomControlAdapter.ViewHolder>(DIFF_CALLBACK) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemCustomControlBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemCustomControlBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(cp: CustomControlPoint) {
            val context = binding.root.context
            binding.tvName.text = cp.name
            val keyName = cp.boundKeyCode?.let { KeyCodeNames.getName(it, GamepadKeys.connectedLabelStyle(context)) }
                ?: context.getString(R.string.not_bound)
            val scope = if (cp.appPackage == "*") {
                context.getString(R.string.custom_control_global_label)
            } else {
                cp.appPackage.substringAfterLast(".")
            }
            val detail = context.getString(
                R.string.custom_control_detail_format,
                cp.gestureType.displayName,
                cp.xRatio * 100,
                cp.yRatio * 100,
                scope,
                keyName,
            )
            binding.tvDetail.text = detail
            binding.btnDelete.setOnClickListener { onDelete(cp) }
        }
    }

    private companion object {
        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<CustomControlPoint>() {
            override fun areItemsTheSame(
                oldItem: CustomControlPoint,
                newItem: CustomControlPoint,
            ): Boolean = oldItem.id == newItem.id

            override fun areContentsTheSame(
                oldItem: CustomControlPoint,
                newItem: CustomControlPoint,
            ): Boolean = oldItem == newItem
        }
    }
}
