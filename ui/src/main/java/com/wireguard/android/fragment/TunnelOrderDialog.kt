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
import com.wireguard.android.util.ErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class TunnelOrderDialog : DialogFragment() {
    private lateinit var names: ArrayList<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        names = savedInstanceState?.getStringArrayList(NAMES)
            ?: requireArguments().getStringArrayList(NAMES)!!
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(NAMES, ArrayList(names))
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
        val height = minOf((names.size * 56 * dm.density).roundToInt(), (dm.heightPixels * 0.45f).roundToInt())
        return builder
            .setTitle(R.string.tunnel_order)
            .setMessage(R.string.tunnel_order_help)
            .setView(list)
            .setNeutralButton(R.string.tunnel_order_by_name) { _, _ -> save(emptyList()) }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tunnel_order_save) { _, _ -> save(names.toList()) }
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

        override fun getItemCount() = names.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(TunnelOrderItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val binding = holder.binding
            binding.tunnelName.text = names[position]
            binding.dragHandle.contentDescription = getString(R.string.tunnel_order_handle, names[position])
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
            if (from !in names.indices || to !in names.indices || from == to) return false
            names.add(to, names.removeAt(from))
            notifyItemMoved(from, to)
            return true
        }
    }

    companion object {
        private const val NAMES = "names"

        fun newInstance(names: List<String>) = TunnelOrderDialog().apply {
            arguments = Bundle().apply { putStringArrayList(NAMES, ArrayList(names)) }
        }
    }
}
