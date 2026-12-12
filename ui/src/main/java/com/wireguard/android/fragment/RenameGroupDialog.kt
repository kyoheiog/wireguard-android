/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.app.Dialog
import android.os.Bundle
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.wireguard.android.Application
import com.wireguard.android.R
import java.io.IOException
import kotlinx.coroutines.launch

class RenameGroupDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val args = requireArguments()
        val id = requireNotNull(args.getString(ID))
        val input = TextInputEditText(builder.context).apply {
            setId(android.R.id.edit)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
            setText(args.getString(TITLE))
            selectAll()
        }
        val inset = (24 * resources.displayMetrics.density).toInt()
        val dialog = builder.setTitle(R.string.tunnel_group_rename)
            .setView(input, inset, 0, inset, 0)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .create()
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            save.setOnClickListener {
                val name = input.text.toString().trim()
                save.isEnabled = false
                lifecycleScope.launch {
                    try {
                        Application.getTunnelManager().renameGroup(id, name)
                        dismissAllowingStateLoss()
                    } catch (e: IllegalArgumentException) {
                        input.error = e.message
                    } catch (_: IOException) {
                        input.error = getString(R.string.tunnel_group_rename_error)
                    } finally {
                        save.isEnabled = true
                    }
                }
            }
            input.setOnEditorActionListener { _, action, _ ->
                action == EditorInfo.IME_ACTION_DONE && save.isEnabled && save.performClick()
            }
            input.requestFocus()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        return dialog
    }

    companion object {
        private const val ID = "id"
        private const val TITLE = "title"

        fun newInstance(id: String, title: String) = RenameGroupDialog().apply {
            arguments = bundleOf(ID to id, TITLE to title)
        }
    }
}
