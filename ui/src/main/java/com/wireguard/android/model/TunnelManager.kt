/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.model

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.databinding.BaseObservable
import androidx.databinding.Bindable
import com.wireguard.android.Application.Companion.get
import com.wireguard.android.Application.Companion.getBackend
import com.wireguard.android.Application.Companion.getTunnelManager
import com.wireguard.android.BR
import com.wireguard.android.R
import com.wireguard.android.backend.Statistics
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.configStore.ConfigStore
import com.wireguard.android.databinding.ObservableSortedKeyedArrayList
import com.wireguard.android.databinding.ObservableKeyedArrayList
import com.wireguard.android.util.ErrorMessages
import com.wireguard.android.util.UserKnobs
import com.wireguard.android.util.applicationScope
import com.wireguard.config.Config
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Maintains and mediates changes to the set of available WireGuard tunnels,
 */
class TunnelManager(private val configStore: ConfigStore) : BaseObservable() {
    private val tunnels = CompletableDeferred<ObservableSortedKeyedArrayList<String, ObservableTunnel>>()
    private val context: Context = get()
    private var order = emptyMap<String, Int>()
    private val mutationMutex = Mutex()
    private val tunnelMap = ObservableSortedKeyedArrayList<String, ObservableTunnel> { a, b ->
        val byOrder = (order[a] ?: Int.MAX_VALUE).compareTo(order[b] ?: Int.MAX_VALUE)
        if (byOrder != 0) byOrder else TunnelComparator.compare(a, b)
    }
    private val standalone = ObservableKeyedArrayList<String, ObservableTunnel>()
    private val groupTitles = linkedMapOf<String, String>()
    private val groupLastUsed = mutableMapOf<String, String>()
    private var groupEntries = emptyList<TunnelListEntry.Group>()
    private val mutableListEntries = MutableStateFlow<List<TunnelListEntry>>(emptyList())
    internal val listEntries = mutableListEntries.asStateFlow()
    private var haveLoaded = false

    private fun refreshStandalone() {
        val visible = tunnelMap.filter { it.groupId == null }
        if (standalone != visible) {
            standalone.clear()
            standalone.addAll(visible)
        }
        refreshListEntries()
    }

    private fun refreshListEntries() {
        mutableListEntries.value = (standalone.map { TunnelListEntry.Single(it) } + groupEntries)
            .sortedWith { a, b ->
                val byPosition = (order[a.key] ?: Int.MAX_VALUE).compareTo(order[b.key] ?: Int.MAX_VALUE)
                if (byPosition != 0) byPosition
                else TunnelComparator.compare(a.title, b.title).takeIf { it != 0 } ?: a.key.compareTo(b.key)
            }
    }

    private fun refreshGroups() {
        val profiles = tunnelMap.groupBy { it.groupId }
        groupEntries = groupTitles.mapNotNull { (id, title) ->
            val members = profiles[id] ?: return@mapNotNull null
            val activeKeys = members.filter { it.state == Tunnel.State.UP }.map { it.name }.toSet()
            TunnelListEntry.Group(TunnelGroup(id, title, members, groupLastUsed[id], activeKeys))
        }
        refreshListEntries()
    }

    internal fun onTunnelStateChanged(tunnel: ObservableTunnel) {
        if (tunnel.groupId != null)
            applicationScope.launch { refreshGroups() }
    }

    suspend fun getStandaloneTunnels(): ObservableKeyedArrayList<String, ObservableTunnel> {
        getTunnels()
        return standalone
    }

    suspend fun renameGroup(id: String, title: String) = withContext(Dispatchers.Main.immediate) {
        getTunnels()
        mutationMutex.withLock {
            val current = groupTitles.getValue(id)
            if (current == title) return@withLock
            require(TunnelNames.isValid(title)) { context.getString(R.string.tunnel_error_invalid_name) }
            require(title !in groupTitles.values) { context.getString(R.string.tunnel_group_duplicate) }
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { configStore.renameGroup(id, title) }
                groupTitles[id] = title
                refreshGroups()
            }
        }
    }

    suspend fun createGroup(title: String, profiles: Map<String, Config>) = withContext(Dispatchers.Main.immediate) {
        getTunnels()
        mutationMutex.withLock {
            val id = UUID.randomUUID().toString()
            profiles.keys.forEach { validateName(it, id) }
            var uniqueTitle = title
            var suffix = 2
            while (uniqueTitle in groupTitles.values) uniqueTitle = "$title (${suffix++})"
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { configStore.createGroup(id, uniqueTitle, profiles) }
                groupTitles[id] = uniqueTitle
                profiles.forEach { (name, config) -> addToList("$id/$name", config, Tunnel.State.DOWN) }
                refreshGroups()
            }
            uniqueTitle
        }
    }

    private fun addToList(name: String, config: Config?, state: Tunnel.State): ObservableTunnel {
        val tunnel = ObservableTunnel(this, name, config, state)
        tunnelMap.add(tunnel)
        return tunnel
    }

    suspend fun getTunnels(): ObservableSortedKeyedArrayList<String, ObservableTunnel> = tunnels.await()

    suspend fun create(name: String, config: Config?): ObservableTunnel = withContext(Dispatchers.Main.immediate) {
        getTunnels()
        mutationMutex.withLock {
            validateName(name)
            withContext(NonCancellable) {
                addToList(name, withContext(Dispatchers.IO) { configStore.create(name, config!!) }, Tunnel.State.DOWN)
                    .also { refreshStandalone() }
            }
        }
    }

    private fun validateName(name: String, groupId: String? = null): String {
        require(TunnelNames.isValid(name)) { context.getString(R.string.tunnel_error_invalid_name) }
        val key = if (groupId == null) name else "$groupId/$name"
        val interfaceName = TunnelNames.interfaceName(key)
        require(tunnelMap.none { it.name == key || it.interfaceName == interfaceName }) {
            context.getString(R.string.tunnel_error_already_exists, name)
        }
        return key
    }

    suspend fun setTunnelOrder(keys: List<String>) = withContext(Dispatchers.Main.immediate) {
        getTunnels()
        mutationMutex.withLock {
            val existing = tunnelMap.toList()
            val knownKeys = mutableListEntries.value.map { it.key }.toSet()
            val newOrder = keys.distinct().filter { it in knownKeys }
            withContext(NonCancellable) {
                UserKnobs.setTunnelOrder(newOrder)
                tunnelMap.clear()
                order = newOrder.withIndex().associate { it.value to it.index }
                tunnelMap.addAll(existing)
                refreshStandalone()
            }
        }
    }

    private suspend fun persistOrder() =
        UserKnobs.setTunnelOrder(order.entries.sortedBy { it.value }.map { it.key })

    suspend fun delete(tunnel: ObservableTunnel) = withContext(Dispatchers.Main.immediate) {
        mutationMutex.withLock {
            withContext(NonCancellable) {
                val originalState = tunnel.state
                val wasLastUsed = tunnel == lastUsedTunnel
                // Make sure nothing touches the tunnel.
                if (wasLastUsed)
                    lastUsedTunnel = null
                tunnelMap.remove(tunnel)
                try {
                    if (originalState == Tunnel.State.UP)
                        withContext(Dispatchers.IO) { getBackend().setState(tunnel, Tunnel.State.DOWN, null) }
                    try {
                        withContext(Dispatchers.IO) { configStore.delete(tunnel.name) }
                    } catch (e: Throwable) {
                        if (originalState == Tunnel.State.UP)
                            withContext(Dispatchers.IO) { getBackend().setState(tunnel, Tunnel.State.UP, tunnel.config) }
                        throw e
                    }
                } catch (e: Throwable) {
                    // Failure, put the tunnel back.
                    tunnelMap.add(tunnel)
                    if (wasLastUsed)
                        lastUsedTunnel = tunnel
                    throw e
                }
                if (tunnel.groupId == null)
                    refreshStandalone()
                else
                    refreshGroups()
                if (tunnel.name in order) {
                    order = order - tunnel.name
                    persistOrder()
                }
            }
        }
    }

    @get:Bindable
    var lastUsedTunnel: ObservableTunnel? = null
        private set(value) {
            if (value == field) return
            field = value
            notifyPropertyChanged(BR.lastUsedTunnel)
            applicationScope.launch { UserKnobs.setLastUsedTunnel(value?.name) }
        }

    suspend fun getTunnelConfig(tunnel: ObservableTunnel): Config = withContext(Dispatchers.Main.immediate) {
        tunnel.onConfigChanged(withContext(Dispatchers.IO) { configStore.load(tunnel.name) })!!
    }

    fun onCreate() {
        applicationScope.launch {
            try {
                order = UserKnobs.tunnelOrder.first().withIndex().associate { it.value to it.index }
                val storedGroups = withContext(Dispatchers.IO) { configStore.readGroups() }
                val present = withContext(Dispatchers.IO) { configStore.enumerate() }.toMutableList()
                for ((id, title, names) in storedGroups) {
                    groupTitles[id] = title
                    present.addAll(names.map { "$id/$it" })
                    UserKnobs.groupLastUsed(id).first()?.let { groupLastUsed[id] = it }
                }
                onTunnelsLoaded(present, withContext(Dispatchers.IO) { getBackend().runningTunnelNames })
            } catch (e: Throwable) {
                Log.e(TAG, Log.getStackTraceString(e))
            }
        }
    }

    private fun onTunnelsLoaded(present: Iterable<String>, running: Collection<String>) {
        for (name in present)
            addToList(name, null, Tunnel.State.of(TunnelNames.interfaceName(name) in running))
        applicationScope.launch {
            val lastUsedName = UserKnobs.lastUsedTunnel.first()
            if (lastUsedName != null)
                lastUsedTunnel = tunnelMap[lastUsedName]
            refreshStandalone()
            refreshGroups()
            haveLoaded = true
            restoreState(true)
            tunnels.complete(tunnelMap)
        }
    }

    private fun refreshTunnelStates() {
        applicationScope.launch {
            try {
                val running = withContext(Dispatchers.IO) { getBackend().runningTunnelNames }
                for (tunnel in tunnelMap)
                    tunnel.onStateChanged(Tunnel.State.of(tunnel.interfaceName in running))
            } catch (e: Throwable) {
                Log.e(TAG, Log.getStackTraceString(e))
            }
        }
    }

    suspend fun restoreState(force: Boolean) {
        if (!haveLoaded || (!force && !UserKnobs.restoreOnBoot.first()))
            return
        val previouslyRunning = UserKnobs.runningTunnels.first()
        if (previouslyRunning.isEmpty()) return
        withContext(Dispatchers.IO) {
            try {
                tunnelMap.filter { previouslyRunning.contains(it.name) }.map { async(Dispatchers.IO + SupervisorJob()) { setTunnelState(it, Tunnel.State.UP) } }
                    .awaitAll()
            } catch (e: Throwable) {
                Log.e(TAG, Log.getStackTraceString(e))
            }
        }
    }

    suspend fun saveState() {
        UserKnobs.setRunningTunnels(tunnelMap.filter { it.state == Tunnel.State.UP }.map { it.name }.toSet())
    }

    suspend fun setTunnelConfig(tunnel: ObservableTunnel, config: Config): Config = withContext(Dispatchers.Main.immediate) {
        mutationMutex.withLock {
            tunnel.onConfigChanged(withContext(Dispatchers.IO) {
                getBackend().setState(tunnel, tunnel.state, config)
                configStore.save(tunnel.name, config)
            })!!
        }
    }

    suspend fun setTunnelName(tunnel: ObservableTunnel, name: String): String = withContext(Dispatchers.Main.immediate) {
        mutationMutex.withLock {
            val newKey = validateName(name, tunnel.groupId)
            val oldName = tunnel.name
            val originalState = tunnel.state
            val config = if (originalState == Tunnel.State.UP) tunnel.getConfigAsync() else null
            withContext(NonCancellable) {
                val wasLastUsed = tunnel == lastUsedTunnel
                if (wasLastUsed)
                    lastUsedTunnel = null
                tunnelMap.remove(tunnel)
                try {
                    if (config != null)
                        withContext(Dispatchers.IO) { getBackend().setState(tunnel, Tunnel.State.DOWN, null) }
                    try {
                        withContext(Dispatchers.IO) { configStore.rename(oldName, newKey) }
                    } catch (e: Exception) {
                        if (config != null)
                            withContext(Dispatchers.IO) { getBackend().setState(tunnel, Tunnel.State.UP, config) }
                        throw e
                    }
                    tunnel.onNameChanged(newKey)
                    if (config != null)
                        withContext(Dispatchers.IO) { getBackend().setState(tunnel, Tunnel.State.UP, config) }
                } catch (e: Exception) {
                    getTunnelState(tunnel)
                    throw e
                } finally {
                    val rank = order[oldName]
                    val orderChanged = if (rank != null && tunnel.name != oldName) {
                        order = (order - oldName) + (tunnel.name to rank)
                        true
                    } else {
                        false
                    }
                    tunnelMap.add(tunnel)
                    if (wasLastUsed)
                        lastUsedTunnel = tunnel
                    if (tunnel.groupId == null) {
                        // The same tunnel object can have a new key and list position.
                        standalone.clear()
                        refreshStandalone()
                    } else {
                        val groupId = tunnel.groupId!!
                        if (groupLastUsed[groupId] == oldName && oldName != tunnel.name)
                            rememberGroupTunnel(tunnel)
                        refreshGroups()
                    }
                    if (orderChanged)
                        persistOrder()
                    if (originalState == Tunnel.State.UP)
                        saveState()
                }
                tunnel.displayName
            }
        }
    }

    private suspend fun rememberGroupTunnel(tunnel: ObservableTunnel) {
        val groupId = tunnel.groupId ?: return
        groupLastUsed[groupId] = tunnel.name
        UserKnobs.setGroupLastUsed(groupId, tunnel.name)
    }

    suspend fun setTunnelState(tunnel: ObservableTunnel, state: Tunnel.State): Tunnel.State = withContext(Dispatchers.Main.immediate) {
        mutationMutex.withLock {
            var newState = tunnel.state
            var throwable: Throwable? = null
            try {
                newState = withContext(Dispatchers.IO) { getBackend().setState(tunnel, state, tunnel.getConfigAsync()) }
                if (newState == Tunnel.State.UP) {
                    lastUsedTunnel = tunnel
                    rememberGroupTunnel(tunnel)
                    val groupId = tunnel.groupId
                    if (groupId != null) {
                        // The kernel backend can run several tunnels at once. Keep one active per group.
                        val otherActive = tunnelMap.filter { it !== tunnel && it.groupId == groupId && it.state == Tunnel.State.UP }
                        for (other in otherActive) {
                            val down = withContext(Dispatchers.IO) { getBackend().setState(other, Tunnel.State.DOWN, null) }
                            other.onStateChanged(down)
                        }
                    }
                }
            } catch (e: Throwable) {
                throwable = e
            }
            tunnel.onStateChanged(newState)
            if (tunnel.groupId != null) refreshGroups()
            saveState()
            if (throwable != null)
                throw throwable
            newState
        }
    }

    class IntentReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            applicationScope.launch {
                val manager = getTunnelManager()
                if (intent == null) return@launch
                val action = intent.action ?: return@launch
                if ("com.wireguard.android.action.REFRESH_TUNNEL_STATES" == action) {
                    manager.refreshTunnelStates()
                    return@launch
                }
                if (!UserKnobs.allowRemoteControlIntents.first())
                    return@launch
                val state = when (action) {
                    "com.wireguard.android.action.SET_TUNNEL_UP" -> Tunnel.State.UP
                    "com.wireguard.android.action.SET_TUNNEL_DOWN" -> Tunnel.State.DOWN
                    else -> return@launch
                }
                val tunnelName = intent.getStringExtra("tunnel") ?: return@launch
                val tunnels = manager.getTunnels()
                val tunnel = tunnels[tunnelName] ?: return@launch
                try {
                    manager.setTunnelState(tunnel, state)
                } catch (e: Throwable) {
                    Toast.makeText(context, ErrorMessages[e], Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    suspend fun getTunnelState(tunnel: ObservableTunnel): Tunnel.State = withContext(Dispatchers.Main.immediate) {
        tunnel.onStateChanged(withContext(Dispatchers.IO) { getBackend().getState(tunnel) })
    }

    suspend fun getTunnelStatistics(tunnel: ObservableTunnel): Statistics = withContext(Dispatchers.Main.immediate) {
        tunnel.onStatisticsChanged(withContext(Dispatchers.IO) { getBackend().getStatistics(tunnel) })!!
    }

    companion object {
        private const val TAG = "WireGuard/TunnelManager"
    }
}
