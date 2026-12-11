/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.net.Uri
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wireguard.android.R

class ZipImportDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?) =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.tunnel_group_import_title)
            .setMessage(requireArguments().getString(FILE))
            .setPositiveButton(R.string.tunnel_group_import_together) { _, _ -> finish(true) }
            .setNeutralButton(R.string.tunnel_group_import_separately) { _, _ -> finish(false) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()

    private fun finish(group: Boolean) {
        parentFragmentManager.setFragmentResult(
            REQUEST, bundleOf(URI to requireArguments().getString(URI), AS_GROUP to group)
        )
    }

    companion object {
        const val REQUEST = "zip_import"
        const val URI = "uri"
        const val AS_GROUP = "as_group"
        private const val FILE = "file"

        fun newInstance(uri: Uri, fileName: String) = ZipImportDialog().apply {
            arguments = bundleOf(URI to uri.toString(), FILE to fileName)
        }
    }
}
