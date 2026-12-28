package com.shortvideocontrol

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.KeyCodeNames
import com.shortvideocontrol.config.KeyMappingRepository
import com.shortvideocontrol.databinding.ItemKeyMappingBinding
import com.shortvideocontrol.input.GamepadKeys

class KeyMappingAdapter(
    private val repository: KeyMappingRepository,
    private val onItemClick: (GamepadCommand) -> Unit,
    /** 返回被自定义控制点占用的按键 → 控制点名称列表（用于覆盖提示） */
    private val customOverrides: () -> Map<Int, List<String>> = { emptyMap() },
) : RecyclerView.Adapter<KeyMappingAdapter.ViewHolder>() {

    private var assigningCommand: GamepadCommand? = null
    private var highlightedCommand: GamepadCommand? = null
    private val commands = GamepadCommand.entries
    private val handler = Handler(Looper.getMainLooper())

    fun setAssigningCommand(command: GamepadCommand?) {
        val prev = assigningCommand
        assigningCommand = command
        if (prev != null) notifyItemChanged(commands.indexOf(prev))
        if (command != null) notifyItemChanged(commands.indexOf(command))
    }

    fun refresh() {
        notifyItemRangeChanged(0, itemCount)
    }

    /** 按下对应按键时高亮该项 */
    fun setHighlightedCommand(command: GamepadCommand?) {
        handler.removeCallbacks(highlightClearRunnable)
        val prev = highlightedCommand
        highlightedCommand = command
        if (prev != null) notifyItemChanged(commands.indexOf(prev))
        if (command != null) {
            notifyItemChanged(commands.indexOf(command))
            handler.postDelayed(highlightClearRunnable, 350)
        }
    }

    private val highlightClearRunnable = Runnable {
        val prev = highlightedCommand
        highlightedCommand = null
        if (prev != null) notifyItemChanged(commands.indexOf(prev))
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemKeyMappingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val command = commands[position]
        val mappings = repository.getMappings()
        val style = GamepadKeys.connectedLabelStyle(holder.itemView.context)
        val keyCodes = mappings.filter { it.value == command }.keys
        val overrides = customOverrides()
        val overriddenBy = keyCodes.flatMap { overrides[it].orEmpty() }.distinct()

        holder.bind(
            command = command,
            keyNames = keyCodes.joinToString(", ") { KeyCodeNames.getName(it, style) }
                .ifEmpty { holder.itemView.context.getString(R.string.not_bound) },
            isAssigning = assigningCommand == command,
            isHighlighted = highlightedCommand == command,
            conflictHint = if (overriddenBy.isEmpty()) null else {
                holder.itemView.context.getString(
                    R.string.conflict_custom_override,
                    overriddenBy.joinToString("、"),
                )
            },
        )
        holder.itemView.setOnClickListener { onItemClick(command) }
    }

    override fun getItemCount(): Int = commands.size

    class ViewHolder(private val binding: ItemKeyMappingBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(
            command: GamepadCommand,
            keyNames: String,
            isAssigning: Boolean,
            isHighlighted: Boolean,
            conflictHint: String?,
        ) {
            binding.tvActionName.text = command.displayName
            binding.tvActionHint.text = command.hint
            binding.tvKeyName.text = keyNames
            binding.tvConflictHint.text = conflictHint.orEmpty()
            binding.tvConflictHint.visibility = if (conflictHint != null) View.VISIBLE else View.GONE
            binding.tvAssignHint.visibility = if (isAssigning) View.VISIBLE else View.GONE
            val card = binding.root as com.google.android.material.card.MaterialCardView
            val ctx = card.context
            if (isHighlighted) {
                card.strokeColor = ContextCompat.getColor(ctx, R.color.highlight_stroke)
                card.strokeWidth = (3 * ctx.resources.displayMetrics.density).toInt()
                card.cardElevation = 8f
            } else {
                card.strokeColor = ContextCompat.getColor(ctx, android.R.color.transparent)
                card.strokeWidth = 0
                card.cardElevation = 2f
            }
        }
    }
}
