/*
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.model

import com.wireguard.android.backend.Tunnel
import java.security.MessageDigest

internal object TunnelNames {
    private val forbidden = Regex("""[\p{Cc}\p{Cs}/\\:*?"<>|]""")

    fun isValid(name: String): Boolean =
        name.isNotBlank() && name == name.trim() && name != "." && name != ".." &&
            name.toByteArray(Charsets.UTF_8).size <= 120 && !forbidden.containsMatchIn(name)

    fun interfaceName(name: String): String {
        if (!Tunnel.isNameInvalid(name)) return name
        val digest = MessageDigest.getInstance("SHA-256").digest(name.toByteArray(Charsets.UTF_8))
        // Linux limits interface names to 15 bytes. Keep the mapping stable across restarts.
        return "wg-" + digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
