/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.model

internal sealed interface TunnelListEntry {
    val key: String
    val title: String

    data class Single(val tunnel: ObservableTunnel, override val key: String = tunnel.name) : TunnelListEntry {
        override val title get() = key
    }

    data class Group(val group: TunnelGroup) : TunnelListEntry {
        // Standalone tunnel names cannot contain slashes.
        override val key get() = "/${group.id}"
        override val title get() = group.title
    }
}
