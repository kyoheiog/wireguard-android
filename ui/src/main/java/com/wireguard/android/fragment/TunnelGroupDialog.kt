/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wireguard.android.R
import com.wireguard.android.model.TunnelGroup
import com.wireguard.android.util.AdminKnobs
import java.text.Collator
import java.util.Locale

class TunnelGroupDialog : DialogFragment() {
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
        return when (screen()) {
            SERVERS -> {
                val country = args.getString(COUNTRY)
                val members = ordered.filter { it.country == country }
                val highlight = members.indexOfFirst { it.key == last }.coerceAtLeast(0)
                var chosen = savedInstanceState?.getInt(SELECTED, highlight) ?: highlight
                builder.setTitle(if (skipCountryList) title else country ?: getString(R.string.tunnel_group_other))
                    .setSingleChoiceItems(members.map {
                        if (it.key == last) getString(R.string.tunnel_group_recent, it.name) else it.name
                    }.toTypedArray(), chosen) { _, which -> chosen = which }
                    .setPositiveButton(R.string.tunnel_group_connect) { _, _ ->
                        members.getOrNull(chosen)?.let { send(CONNECT, listOf(it.key)) }
                    }
                    .setNeutralButton(R.string.tunnel_group_details) { _, _ ->
                        members.getOrNull(chosen)?.let { send(DETAILS, listOf(it.key)) }
                    }
                when {
                    !skipCountryList -> builder.setNegativeButton(R.string.tunnel_group_countries) { _, _ -> open(COUNTRIES) }
                    !AdminKnobs.disableConfigExport -> builder.setNegativeButton(R.string.tunnel_group_export_select) { _, _ -> open(EXPORT) }
                    else -> builder.setNegativeButton(android.R.string.cancel, null)
                }
                builder.create()
            }
            EXPORT -> {
                val checked = savedInstanceState?.getBooleanArray(CHECKED)?.takeIf { it.size == ordered.size }
                    ?: BooleanArray(ordered.size)
                builder.setTitle(R.string.tunnel_group_export_title)
                    .setMultiChoiceItems(ordered.map {
                        if (skipCountryList) it.name
                        else getString(R.string.tunnel_group_export_row, it.country ?: getString(R.string.tunnel_group_other), it.name)
                    }.toTypedArray(), checked) { dialog, which, checkedNow ->
                        checked[which] = checkedNow
                        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = checked.any { it }
                    }
                    .setPositiveButton(R.string.tunnel_group_export) { _, _ ->
                        if (!AdminKnobs.disableConfigExport)
                            send(EXPORT, ordered.filterIndexed { index, _ -> checked[index] }.map { it.key })
                    }
                    .setNegativeButton(if (skipCountryList) R.string.tunnel_group_back else R.string.tunnel_group_countries) { _, _ ->
                        open(COUNTRIES)
                    }
                    .create().also { dialog ->
                        dialog.setOnShowListener {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = checked.any { it }
                        }
                    }
            }
            else -> {
                val countries = ordered.map { it.country }.distinct()
                    .sortedWith(nullsLast(collator))
                builder.setTitle(title)
                    .setItems(countries.map { it ?: getString(R.string.tunnel_group_other) }.toTypedArray()) { _, which ->
                        open(SERVERS, countries[which])
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                if (!AdminKnobs.disableConfigExport)
                    builder.setNeutralButton(R.string.tunnel_group_export_select) { _, _ -> open(EXPORT) }
                builder.create()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val list = (dialog as? AlertDialog)?.listView
        when (screen()) {
            SERVERS -> if (list != null) outState.putInt(SELECTED, list.checkedItemPosition)
            EXPORT -> if (list != null) outState.putBooleanArray(CHECKED, BooleanArray(list.count) { list.isItemChecked(it) })
        }
        super.onSaveInstanceState(outState)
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
    }

    private fun send(action: String, keys: List<String>) {
        parentFragmentManager.setFragmentResult(
            REQUEST, bundleOf(
                ACTION to action,
                KEYS to ArrayList(keys),
                TITLE to requireArguments().getString(TITLE)
            )
        )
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
        private const val PROFILES = "profiles"
        private const val LAST = "last"
        private const val COUNTRY = "country"
        private const val COUNTRIES = "group_countries"
        private const val SERVERS = "group_servers"
        private const val SCREEN = "screen"
        private const val SELECTED = "selected"
        private const val CHECKED = "checked"

        fun newInstance(group: TunnelGroup) = TunnelGroupDialog().apply {
            arguments = bundleOf(
                TITLE to group.title,
                PROFILES to ArrayList(group.tunnels.map { it.name }),
                LAST to group.lastUsedKey,
                SCREEN to COUNTRIES
            )
        }
    }
}
