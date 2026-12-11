/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.wireguard.android.R
import com.wireguard.android.databinding.TunnelGroupItemBinding
import com.wireguard.android.model.TunnelGroup

internal class TunnelGroupAdapter(
    private val onOpen: (TunnelGroup) -> Unit,
    private val onToggle: (TunnelGroup, Boolean) -> Unit
) : RecyclerView.Adapter<TunnelGroupAdapter.Holder>() {
    var groups: List<TunnelGroup> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemCount() = groups.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(TunnelGroupItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val binding = holder.binding
        val group = groups[position]
        val resources = binding.root.resources
        binding.groupTitle.text = group.title
        val active = group.activeTunnels().firstOrNull()
        val lastUsed = group.lastUsedTunnel
        binding.groupSummary.text = when {
            active != null -> resources.getString(R.string.tunnel_group_active, active.displayName)
            lastUsed != null -> resources.getString(R.string.tunnel_group_last_used, lastUsed.displayName)
            else -> resources.getQuantityString(R.plurals.tunnel_group_count, group.tunnels.size, group.tunnels.size)
        }
        binding.root.setOnClickListener { onOpen(group) }
        binding.groupSwitch.contentDescription = resources.getString(R.string.tunnel_group_toggle, group.title)
        binding.groupSwitch.setCheckedInternal(active != null)
        binding.groupSwitch.setOnBeforeCheckedChangeListener { switch, checked ->
            switch?.setCheckedInternal(active != null)
            onToggle(group, checked)
        }
    }

    class Holder(val binding: TunnelGroupItemBinding) : RecyclerView.ViewHolder(binding.root)
}
