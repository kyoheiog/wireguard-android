/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */

package com.wireguard.android.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.fragment.app.FragmentManager
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.fragment.ConfigNamingDialogFragment
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.android.model.TunnelNames
import com.wireguard.config.Config
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

object TunnelImporter {
    suspend fun fileName(contentResolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
        val display = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        (display ?: Uri.decode(uri.lastPathSegment).orEmpty()).substringAfterLast('/')
    }

    suspend fun importTunnel(
        contentResolver: ContentResolver,
        uri: Uri,
        asGroup: Boolean = false,
        messageCallback: (CharSequence) -> Unit
    ) = withContext(Dispatchers.IO) {
        val context = Application.get()
        val imported = ArrayList<ObservableTunnel>()
        val errors = ArrayList<Throwable>()
        val manager = Application.getTunnelManager()
        var groupMessage: String? = null
        try {
            val file = fileName(contentResolver, uri)
            val extension = file.substringAfterLast('.', "").lowercase()
            val name = file.substringBeforeLast('.')
            require(extension == "conf" || extension == "zip") { context.getString(R.string.bad_extension_error) }
            val stream = contentResolver.openInputStream(uri) ?: throw IOException(context.getString(R.string.no_configs_error))
            if (extension == "conf") {
                imported.add(manager.create(name, stream.use { Config.parse(it) }))
            } else {
                val profiles = linkedMapOf<String, Config>()
                ZipInputStream(stream).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val basename = entry.name.substringAfterLast('/')
                        if (entry.isDirectory || !basename.endsWith(".conf", ignoreCase = true)) continue
                        val profile = basename.dropLast(5)
                        try {
                            val config = Config.parse(BufferedReader(InputStreamReader(zip, StandardCharsets.UTF_8)))
                            if (asGroup) {
                                require(TunnelNames.isValid(profile)) { context.getString(R.string.tunnel_error_invalid_name) }
                                require(profile !in profiles) { context.getString(R.string.tunnel_error_already_exists, profile) }
                                profiles[profile] = config
                            } else {
                                imported.add(manager.create(profile, config))
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errors.add(e)
                        }
                    }
                }
                if (asGroup && profiles.isNotEmpty()) {
                    val title = manager.createGroup(name.ifBlank { context.getString(R.string.tunnel_group_default_title) }, profiles)
                    groupMessage = if (errors.isEmpty()) {
                        context.getString(R.string.tunnel_group_imported, title, profiles.size)
                    } else {
                        context.getString(R.string.tunnel_group_partial_import, title, profiles.size, errors.size)
                    }
                }
                require(imported.isNotEmpty() || profiles.isNotEmpty() || errors.isNotEmpty()) {
                    context.getString(R.string.no_configs_error)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errors.add(e)
        }
        withContext(Dispatchers.Main.immediate) {
            val message = groupMessage
            if (message != null) {
                errors.forEach { Log.e(TAG, "Could not import a group profile", it) }
                messageCallback(message)
            } else {
                onTunnelImportFinished(imported, errors, messageCallback)
            }
        }
    }

    fun importTunnel(parentFragmentManager: FragmentManager, configText: String, messageCallback: (CharSequence) -> Unit) {
        try {
            // Ensure the config text is parseable before proceeding…
            Config.parse(ByteArrayInputStream(configText.toByteArray(StandardCharsets.UTF_8)))

            // Config text is valid, now create the tunnel…
            ConfigNamingDialogFragment.newInstance(configText).show(parentFragmentManager, null)
        } catch (e: Throwable) {
            onTunnelImportFinished(emptyList(), listOf<Throwable>(e), messageCallback)
        }
    }

    private fun onTunnelImportFinished(tunnels: List<ObservableTunnel>, throwables: Collection<Throwable>, messageCallback: (CharSequence) -> Unit) {
        val context = Application.get().applicationContext
        var message = ""
        for (throwable in throwables) {
            val error = ErrorMessages[throwable]
            message = context.getString(R.string.import_error, error)
            Log.e(TAG, message, throwable)
        }
        if (tunnels.size == 1 && throwables.isEmpty())
            message = context.getString(R.string.import_success, tunnels[0].name)
        else if (tunnels.isEmpty() && throwables.size == 1)
        else if (throwables.isEmpty())
            message = context.resources.getQuantityString(
                R.plurals.import_total_success,
                tunnels.size, tunnels.size
            )
        else if (!throwables.isEmpty())
            message = context.resources.getQuantityString(
                R.plurals.import_partial_success,
                tunnels.size + throwables.size,
                tunnels.size, tunnels.size + throwables.size
            )

        messageCallback(message)
    }

    private const val TAG = "WireGuard/TunnelImporter"
}