/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.model

import com.wireguard.android.backend.Tunnel
import java.util.Locale

data class TunnelGroup(
    val id: String,
    val title: String,
    val tunnels: List<ObservableTunnel>,
    val lastUsedKey: String?,
    val activeKeys: Set<String>
) {
    val lastUsedTunnel: ObservableTunnel?
        get() = tunnels.find { it.name == lastUsedKey }

    fun activeTunnels() = tunnels.filter { it.state == Tunnel.State.UP }

    companion object {
        private val countryCodes = Locale.getISOCountries().toSet()
        private val countryPrefix = Regex("^([A-Za-z]{2})(?:[-_ .]|$)")

        fun countryCode(name: String): String? {
            val prefix = countryPrefix.find(name)?.groupValues?.get(1)?.uppercase(Locale.ROOT)
            return when (prefix) {
                "UK" -> "GB"
                "XK" -> "XK"
                else -> prefix?.takeIf(countryCodes::contains)
            }
        }

        fun countryName(code: String, locale: Locale): String =
            Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
    }
}
