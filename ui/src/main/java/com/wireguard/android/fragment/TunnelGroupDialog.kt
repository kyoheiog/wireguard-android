/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.ListView
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.databinding.TunnelGroupDialogBinding
import com.wireguard.android.model.TunnelGroup
import com.wireguard.android.model.TunnelListEntry
import com.wireguard.android.util.AdminKnobs
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class TunnelGroupDialog : DialogFragment() {
    private var binding: TunnelGroupDialogBinding? = null
    private val locale: Locale
        get() = resources.configuration.locales[0]

    private val profileKeys: List<String>
        get() = requireArguments().getStringArrayList(PROFILES).orEmpty()

    private val skipCountryList: Boolean
        get() = profileKeys.isNotEmpty() && profileKeys.all { TunnelGroup.countryCode(it.substringAfterLast('/')) == null }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val args = requireArguments()
        val title = args.getString(TITLE).orEmpty()
        val profiles = profileKeys.map { key ->
            val name = key.substringAfterLast('/')
            val country = TunnelGroup.countryCode(name)?.let { TunnelGroup.countryName(it, locale) }
            Profile(key, name, country)
        }
        val collator = Collator.getInstance(locale)
        val ordered = profiles.sortedWith(compareBy(collator) { it.country ?: getString(R.string.tunnel_group_other) })
        val last = args.getString(LAST)
        val builder = MaterialAlertDialogBuilder(requireContext())
        val views = TunnelGroupDialogBinding.inflate(LayoutInflater.from(builder.context))
        binding = views
        val list = views.groupDialogList
        val mode = screen()
        val hasBackStep = mode == EXPORT || (mode == SERVERS && !skipCountryList)
        views.groupDialogNavigation.apply {
            setImageResource(if (hasBackStep) R.drawable.ic_arrow_back else R.drawable.ic_dialog_close)
            setContentDescription(getString(if (hasBackStep) R.string.tunnel_group_back else R.string.tunnel_qr_close))
            setOnClickListener { if (hasBackStep) open(COUNTRIES) else dismiss() }
        }
        ViewCompat.setAccessibilityHeading(views.groupDialogTitle, true)
        val id = args.getString(GROUP_ID)
        views.groupDialogRename.isVisible = !hasBackStep && id != null
        if (!hasBackStep && id != null) {
            views.groupDialogRename.setOnClickListener {
                RenameGroupDialog.newInstance(id, views.groupDialogTitle.text.toString())
                    .show(childFragmentManager, GROUP_ID)
            }
            lifecycleScope.launch {
                Application.getTunnelManager().listEntries.collect { entries ->
                    val group = entries.filterIsInstance<TunnelListEntry.Group>().find { it.group.id == id }
                    if (group != null) {
                        args.putString(TITLE, group.title)
                        binding?.groupDialogTitle?.text = group.title
                    }
                }
            }
        }
        views.groupDialogExport.isVisible = mode != EXPORT && !AdminKnobs.disableConfigExport
        views.groupDialogExport.setOnClickListener { open(EXPORT) }
        views.groupDialogFooter.isVisible = mode != COUNTRIES
        views.groupDialogFooterDivider.isVisible = views.groupDialogFooter.isVisible

        var initialPosition = 0
        when (mode) {
            SERVERS -> {
                val country = args.getString(COUNTRY)
                val members = ordered.filter { it.country == country }
                views.groupDialogTitle.text = if (skipCountryList) title else country ?: getString(R.string.tunnel_group_other)
                val preferred = members.indexOfFirst { it.key == last }.coerceAtLeast(0)
                val selected = savedInstanceState?.getInt(SELECTED, preferred) ?: preferred
                list.setRows(android.R.layout.simple_list_item_single_choice, ListView.CHOICE_MODE_SINGLE, members.map {
                    if (it.key == last) getString(R.string.tunnel_group_recent, it.name) else it.name
                })
                if (selected in members.indices) list.setItemChecked(selected, true)
                initialPosition = selected.coerceAtLeast(0)
                views.groupDialogPrimary.setText(R.string.tunnel_group_connect)
                views.groupDialogDetails.isVisible = true
                views.groupDialogDetails.setOnClickListener {
                    members.getOrNull(list.checkedItemPosition)?.let { send(DETAILS, listOf(it.key)) }
                }
                views.groupDialogPrimary.setOnClickListener {
                    members.getOrNull(list.checkedItemPosition)?.let { send(CONNECT, listOf(it.key)) }
                }
            }
            EXPORT -> {
                views.groupDialogTitle.setText(R.string.tunnel_group_export_title)
                list.setRows(android.R.layout.simple_list_item_multiple_choice, ListView.CHOICE_MODE_MULTIPLE, ordered.map {
                    if (skipCountryList) it.name
                    else getString(R.string.tunnel_group_export_row, it.country ?: getString(R.string.tunnel_group_other), it.name)
                })
                savedInstanceState?.getBooleanArray(CHECKED)?.forEachIndexed { index, checked ->
                    if (index < list.count) list.setItemChecked(index, checked)
                }
                views.groupDialogPrimary.setText(R.string.tunnel_group_export)
                views.groupDialogPrimary.isEnabled = list.checkedItemCount > 0
                list.setOnItemClickListener { _, _, _, _ ->
                    views.groupDialogPrimary.isEnabled = list.checkedItemCount > 0
                }
                views.groupDialogPrimary.setOnClickListener {
                    if (!AdminKnobs.disableConfigExport) {
                        val keys = ordered.filterIndexed { index, _ -> list.isItemChecked(index) }.map { it.key }
                        if (keys.isNotEmpty()) send(EXPORT, keys)
                    }
                }
            }
            else -> {
                views.groupDialogTitle.text = title
                val countries = ordered.map { it.country }.distinct().sortedWith(nullsLast(collator))
                list.setRows(android.R.layout.simple_list_item_1, ListView.CHOICE_MODE_NONE,
                    countries.map { it ?: getString(R.string.tunnel_group_other) })
                list.setOnItemClickListener { _, _, position, _ -> open(SERVERS, countries[position]) }
            }
        }
        val scrollPosition = savedInstanceState?.getInt(FIRST_VISIBLE, initialPosition) ?: initialPosition
        val scrollOffset = savedInstanceState?.getInt(SCROLL_OFFSET) ?: 0
        if (scrollPosition > 0 || scrollOffset != 0) list.setSelectionFromTop(scrollPosition, scrollOffset)
        return builder.setView(views.root).create()
    }

    override fun onStart() {
        super.onStart()
        val views = binding ?: return
        val window = dialog?.window ?: return
        val dm = resources.displayMetrics
        val hostHeight = requireActivity().window.decorView.height.takeIf { it > 0 } ?: dm.heightPixels
        // The header and footer are measured before the weighted list, so only the list shrinks.
        val chrome = if (views.groupDialogFooter.isVisible) 180 else 112
        val desiredHeight = ((chrome + views.groupDialogList.count.coerceAtMost(12) * 52) * dm.density).roundToInt()
        window.setLayout(window.attributes.width, minOf(desiredHeight, (hostHeight * 0.90f).roundToInt()))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        binding?.groupDialogList?.let { list ->
            when (screen()) {
                SERVERS -> outState.putInt(SELECTED, list.checkedItemPosition)
                EXPORT -> outState.putBooleanArray(CHECKED, BooleanArray(list.count) { list.isItemChecked(it) })
            }
            outState.putInt(FIRST_VISIBLE, list.firstVisiblePosition)
            outState.putInt(SCROLL_OFFSET, list.getChildAt(0)?.top ?: 0)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    private fun ListView.setRows(layout: Int, choice: Int, labels: List<String>) {
        choiceMode = choice
        adapter = ArrayAdapter(context, layout, labels)
    }

    private fun screen(): String? =
        requireArguments().getString(SCREEN).let { if (it == COUNTRIES && skipCountryList) SERVERS else it }

    private fun open(screen: String, country: String? = null) {
        if (parentFragmentManager.isStateSaved) return
        TunnelGroupDialog().apply {
            arguments = Bundle(this@TunnelGroupDialog.requireArguments()).apply {
                putString(SCREEN, screen)
                putString(COUNTRY, country)
            }
        }.show(parentFragmentManager, screen)
        dismiss()
    }

    private fun send(action: String, keys: List<String>) {
        parentFragmentManager.setFragmentResult(
            REQUEST, bundleOf(
                ACTION to action,
                KEYS to ArrayList(keys),
                TITLE to requireArguments().getString(TITLE)
            )
        )
        dismiss()
    }

    private data class Profile(val key: String, val name: String, val country: String?)

    companion object {
        const val REQUEST = "tunnel_group"
        const val ACTION = "action"
        const val TITLE = "title"
        const val KEYS = "keys"
        const val CONNECT = "group_connect"
        const val DETAILS = "group_details"
        const val EXPORT = "group_export"
        private const val GROUP_ID = "group_id"
        private const val PROFILES = "profiles"
        private const val LAST = "last"
        private const val COUNTRY = "country"
        private const val COUNTRIES = "group_countries"
        private const val SERVERS = "group_servers"
        private const val SCREEN = "screen"
        private const val SELECTED = "selected"
        private const val CHECKED = "checked"
        private const val FIRST_VISIBLE = "first_visible"
        private const val SCROLL_OFFSET = "scroll_offset"

        fun newInstance(group: TunnelGroup) = TunnelGroupDialog().apply {
            arguments = bundleOf(
                GROUP_ID to group.id,
                TITLE to group.title,
                PROFILES to ArrayList(group.tunnels.map { it.name }),
                LAST to group.lastUsedKey,
                SCREEN to COUNTRIES
            )
        }
    }
}
