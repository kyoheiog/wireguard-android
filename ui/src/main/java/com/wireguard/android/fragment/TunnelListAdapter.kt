/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.viewbinding.ViewBinding
import androidx.recyclerview.widget.RecyclerView
import com.wireguard.android.R
import com.wireguard.android.databinding.TunnelGroupItemBinding
import com.wireguard.android.databinding.TunnelListItemBinding
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.android.model.TunnelGroup
import com.wireguard.android.model.TunnelListEntry

internal class TunnelListAdapter(
    private val onBindTunnel: (TunnelListItemBinding, ObservableTunnel) -> Unit,
    private val onOpenGroup: (TunnelGroup) -> Unit,
    private val onToggleGroup: (TunnelGroup, Boolean) -> Unit,
    private val onShowDetails: (ObservableTunnel) -> Unit
) : RecyclerView.Adapter<TunnelListAdapter.Holder>() {
    var entries: List<TunnelListEntry> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemCount() = entries.size

    override fun getItemViewType(position: Int) = when (entries[position]) {
        is TunnelListEntry.Single -> R.layout.tunnel_list_item
        is TunnelListEntry.Group -> R.layout.tunnel_group_item
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val inflater = LayoutInflater.from(parent.context)
        return Holder(
            if (viewType == R.layout.tunnel_list_item) TunnelListItemBinding.inflate(inflater, parent, false)
            else TunnelGroupItemBinding.inflate(inflater, parent, false)
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        when (val entry = entries[position]) {
            is TunnelListEntry.Single -> {
                val binding = holder.binding as TunnelListItemBinding
                binding.key = entry.key
                binding.item = entry.tunnel
                onBindTunnel(binding, entry.tunnel)
                binding.executePendingBindings()
            }
            is TunnelListEntry.Group -> bindGroup(holder.binding as TunnelGroupItemBinding, entry.group)
        }
    }

    fun rebind(key: String) {
        val position = entries.indexOfFirst { it.key == key }
        if (position >= 0) notifyItemChanged(position)
    }

    private fun bindGroup(binding: TunnelGroupItemBinding, group: TunnelGroup) {
        val resources = binding.root.resources
        val active = group.activeTunnels().firstOrNull()
        val lastUsed = group.lastUsedTunnel
        binding.groupTitle.text = group.title
        binding.groupSummary.text = when {
            active != null -> resources.getString(R.string.tunnel_group_active, active.displayName)
            lastUsed != null -> resources.getString(R.string.tunnel_group_last_used, lastUsed.displayName)
            else -> resources.getQuantityString(R.plurals.tunnel_group_count, group.tunnels.size, group.tunnels.size)
        }
        binding.root.setOnClickListener { onOpenGroup(group) }

        val details = active ?: lastUsed
        binding.groupDetails.isVisible = details != null
        binding.groupDetails.contentDescription = details?.let {
            resources.getString(R.string.tunnel_group_details_for, it.displayName)
        }
        binding.groupDetails.setOnClickListener { details?.let(onShowDetails) }

        binding.groupSwitch.contentDescription = resources.getString(R.string.tunnel_group_toggle, group.title)
        binding.groupSwitch.setCheckedInternal(active != null)
        binding.groupSwitch.setOnBeforeCheckedChangeListener { switch, checked ->
            switch?.setCheckedInternal(active != null)
            onToggleGroup(group, checked)
        }
    }

    class Holder(val binding: ViewBinding) : RecyclerView.ViewHolder(binding.root)
}
