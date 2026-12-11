/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.databinding.TunnelOrderItemBinding
import com.wireguard.android.model.TunnelListEntry
import com.wireguard.android.util.ErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class TunnelOrderDialog : DialogFragment() {
    private lateinit var keys: ArrayList<String>
    private lateinit var titles: Map<String, String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val args = requireArguments()
        val originalKeys = args.getStringArrayList(KEYS) ?: args.getStringArrayList(LEGACY_NAMES).orEmpty()
        keys = savedInstanceState?.getStringArrayList(KEYS) ?: ArrayList(originalKeys)
        titles = originalKeys.zip(args.getStringArrayList(TITLES).orEmpty()).toMap()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEYS, ArrayList(keys))
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val list = RecyclerView(builder.context)
        list.layoutManager = LinearLayoutManager(list.context)
        val adapter = OrderAdapter()
        list.adapter = adapter
        val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun isLongPressDragEnabled() = false
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun onMove(
                recyclerView: RecyclerView,
                source: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ) = adapter.move(source.bindingAdapterPosition, target.bindingAdapterPosition)
        })
        adapter.touchHelper = touchHelper
        touchHelper.attachToRecyclerView(list)

        val dm = resources.displayMetrics
        val height = minOf((keys.size * 56 * dm.density).roundToInt(), (dm.heightPixels * 0.45f).roundToInt())
        return builder
            .setTitle(R.string.tunnel_order)
            .setMessage(R.string.tunnel_order_help)
            .setView(list)
            .setNeutralButton(R.string.tunnel_order_by_name) { _, _ -> save(emptyList()) }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tunnel_order_save) { _, _ -> save(keys.toList()) }
            .create().also { dialog ->
                dialog.setOnShowListener {
                    // The dialog's custom view container supplies its own layout params.
                    list.layoutParams = list.layoutParams.apply { this.height = height }
                }
            }
    }

    private fun save(order: List<String>) {
        val activity = requireActivity()
        activity.lifecycleScope.launch {
            try {
                Application.getTunnelManager().setTunnelOrder(order)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(activity, ErrorMessages[e], Toast.LENGTH_LONG).show()
            }
        }
    }

    private class Holder(val binding: TunnelOrderItemBinding) : RecyclerView.ViewHolder(binding.root)

    private inner class OrderAdapter : RecyclerView.Adapter<Holder>() {
        lateinit var touchHelper: ItemTouchHelper

        override fun getItemCount() = keys.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(TunnelOrderItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val binding = holder.binding
            val key = keys[position]
            val title = titles[key] ?: key
            binding.tunnelName.text = title
            binding.groupIcon.isVisible = key.startsWith('/')
            binding.dragHandle.contentDescription = getString(R.string.tunnel_order_handle, title)
            binding.dragHandle.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> touchHelper.startDrag(holder)
                    MotionEvent.ACTION_UP -> view.performClick()
                }
                false
            }
            ViewCompat.replaceAccessibilityAction(
                binding.dragHandle,
                AccessibilityActionCompat.ACTION_SCROLL_UP,
                getString(R.string.tunnel_order_move_up)
            ) { _, _ ->
                val from = holder.bindingAdapterPosition
                move(from, from - 1)
            }
            ViewCompat.replaceAccessibilityAction(
                binding.dragHandle,
                AccessibilityActionCompat.ACTION_SCROLL_DOWN,
                getString(R.string.tunnel_order_move_down)
            ) { _, _ ->
                val from = holder.bindingAdapterPosition
                move(from, from + 1)
            }
        }

        fun move(from: Int, to: Int): Boolean {
            if (from !in keys.indices || to !in keys.indices || from == to) return false
            keys.add(to, keys.removeAt(from))
            notifyItemMoved(from, to)
            return true
        }
    }

    companion object {
        private const val KEYS = "keys"
        private const val TITLES = "titles"
        private const val LEGACY_NAMES = "names"

        internal fun newInstance(entries: List<TunnelListEntry>) = TunnelOrderDialog().apply {
            arguments = Bundle().apply {
                putStringArrayList(KEYS, ArrayList(entries.map { it.key }))
                putStringArrayList(TITLES, ArrayList(entries.map { it.title }))
            }
        }
    }
}
