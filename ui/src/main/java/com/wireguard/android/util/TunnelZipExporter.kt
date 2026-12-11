/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.util

import com.wireguard.android.model.ObservableTunnel
import com.wireguard.config.Config
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object TunnelZipExporter {
    suspend fun configurations(tunnels: List<ObservableTunnel>): List<Pair<String, Config>> =
        tunnels.map { it.displayName to it.getConfigAsync() }

    fun write(output: OutputStream, configurations: List<Pair<String, Config>>) {
        ZipOutputStream(output).use { zip ->
            for ((name, config) in configurations) {
                zip.putNextEntry(ZipEntry("$name.conf"))
                zip.write(config.toWgQuickString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }
}
