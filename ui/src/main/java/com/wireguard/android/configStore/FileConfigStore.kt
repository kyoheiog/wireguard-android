/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.configStore

import android.content.Context
import android.util.Log
import com.wireguard.android.R
import com.wireguard.android.model.TunnelNames
import com.wireguard.config.BadConfigException
import com.wireguard.config.Config
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Configuration store that uses a `wg-quick`-style file for each configured tunnel.
 */
class FileConfigStore(private val context: Context) : ConfigStore {
    @Throws(IOException::class)
    override fun create(name: String, config: Config): Config {
        Log.d(TAG, "Creating configuration for tunnel $name")
        val file = fileFor(name)
        if (!file.createNewFile())
            throw IOException(context.getString(R.string.config_file_exists_error, file.name))
        FileOutputStream(file, false).use { it.write(config.toWgQuickString().toByteArray(StandardCharsets.UTF_8)) }
        return config
    }

    @Throws(IOException::class)
    override fun delete(name: String) {
        Log.d(TAG, "Deleting configuration for tunnel $name")
        val file = fileFor(name)
        if (!file.delete())
            throw IOException(context.getString(R.string.config_delete_error, file.name))
    }

    override fun enumerate(): Set<String> {
        return context.fileList()
            .filter { it.endsWith(".conf") }
            .map { it.substring(0, it.length - ".conf".length) }
            .toSet()
    }

    private val groupsDirectory
        get() = File(context.filesDir, "tunnel-groups")

    override fun readGroups(): List<ConfigStore.StoredGroup> =
        groupsDirectory.listFiles().orEmpty().filter { it.isDirectory && GROUP_ID.matches(it.name) }.mapNotNull { directory ->
            try {
                val title = File(directory, GROUP_TITLE).readText()
                val profiles = directory.listFiles().orEmpty()
                    .filter { it.isFile && it.name.endsWith(".conf") }
                    .map { it.name.removeSuffix(".conf") }
                ConfigStore.StoredGroup(directory.name, title, profiles)
            } catch (e: IOException) {
                Log.e(TAG, "Could not read stored tunnel group", e)
                null
            }
        }

    override fun renameGroup(id: String, title: String) {
        check(GROUP_ID.matches(id))
        val directory = File(groupsDirectory, id)
        val pending = File(directory, "$GROUP_TITLE.tmp")
        try {
            pending.writeText(title)
            if (!pending.renameTo(File(directory, GROUP_TITLE)))
                throw IOException(context.getString(R.string.config_rename_error, title))
        } finally {
            pending.delete()
        }
    }

    override fun createGroup(id: String, title: String, profiles: Map<String, Config>) {
        check(GROUP_ID.matches(id))
        check(profiles.isNotEmpty() && profiles.keys.all(TunnelNames::isValid))
        val directory = File(groupsDirectory, id)
        val staging = File(groupsDirectory, ".$id")
        if (!staging.mkdirs())
            throw IOException(context.getString(R.string.create_output_dir_error))
        try {
            File(staging, GROUP_TITLE).writeText(title)
            for ((name, config) in profiles) {
                File(staging, "$name.conf").writeText(config.toWgQuickString())
            }
            if (!staging.renameTo(directory))
                throw IOException(context.getString(R.string.config_rename_error, title))
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun fileFor(name: String): File {
        if ('/' !in name) return File(context.filesDir, "$name.conf")
        val group = name.substringBefore('/')
        val profile = name.substringAfter('/')
        check(GROUP_ID.matches(group) && TunnelNames.isValid(profile))
        return File(groupsDirectory, "$group/$profile.conf")
    }

    @Throws(BadConfigException::class, IOException::class)
    override fun load(name: String): Config {
        FileInputStream(fileFor(name)).use { stream -> return Config.parse(stream) }
    }

    @Throws(IOException::class)
    override fun rename(name: String, replacement: String) {
        Log.d(TAG, "Renaming configuration for tunnel $name to $replacement")
        val file = fileFor(name)
        val replacementFile = fileFor(replacement)
        if (!replacementFile.createNewFile()) throw IOException(context.getString(R.string.config_exists_error, replacement))
        if (!file.renameTo(replacementFile)) {
            if (!replacementFile.delete()) Log.w(TAG, "Couldn't delete marker file for new name $replacement")
            throw IOException(context.getString(R.string.config_rename_error, file.name))
        }
    }

    @Throws(IOException::class)
    override fun save(name: String, config: Config): Config {
        Log.d(TAG, "Saving configuration for tunnel $name")
        val file = fileFor(name)
        if (!file.isFile)
            throw FileNotFoundException(context.getString(R.string.config_not_found_error, file.name))
        FileOutputStream(file, false).use { stream -> stream.write(config.toWgQuickString().toByteArray(StandardCharsets.UTF_8)) }
        return config
    }

    companion object {
        private const val GROUP_TITLE = "title.txt"
        private val GROUP_ID = Regex("[a-f0-9-]{36}")
        private const val TAG = "WireGuard/FileConfigStore"
    }
}
