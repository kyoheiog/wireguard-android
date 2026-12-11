/*
 * Copyright © 2017-2025 WireGuard LLC. All Rights Reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.wireguard.android.fragment

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.MenuProvider
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.wireguard.android.Application
import com.wireguard.android.R
import com.wireguard.android.backend.Tunnel
import com.wireguard.android.databinding.TunnelDetailFragmentBinding
import com.wireguard.android.databinding.TunnelDetailPeerBinding
import com.wireguard.android.model.ObservableTunnel
import com.wireguard.android.util.AdminKnobs
import com.wireguard.android.util.BiometricAuthenticator
import com.wireguard.android.util.ErrorMessages
import com.wireguard.android.util.QuantityFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Fragment that shows details about a specific tunnel.
 */
class TunnelDetailFragment : BaseFragment(), MenuProvider {
    private var binding: TunnelDetailFragmentBinding? = null
    private var lastState = Tunnel.State.TOGGLE
    private var timerActive = true

    private var pendingExportName: String? = null
    private var qrDialog: AlertDialog? = null
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val name = pendingExportName
        pendingExportName = null
        if (uri == null || name == null || AdminKnobs.disableConfigExport) return@registerForActivityResult
        val resolver = requireContext().contentResolver
        lifecycleScope.launch {
            try {
                val tunnel = Application.getTunnelManager().getTunnels()[name]
                    ?: throw IOException(getString(R.string.config_not_found_error, "$name.conf"))
                val config = tunnel.getConfigAsync().toWgQuickString()
                withContext(Dispatchers.IO) {
                    val output = resolver.openOutputStream(uri, "wt")
                        ?: throw IOException(getString(R.string.create_output_dir_error))
                    output.use { it.write(config.toByteArray(Charsets.UTF_8)) }
                }
                showMessage(getString(R.string.tunnel_conf_saved))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage(getString(R.string.tunnel_conf_error, ErrorMessages[e]))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingExportName = savedInstanceState?.getString(EXPORT_NAME)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXPORT_NAME, pendingExportName)
    }

    override fun onPrepareMenu(menu: Menu) {
        val allowExport = selectedTunnel != null && !AdminKnobs.disableConfigExport
        menu.findItem(R.id.menu_tunnel_qr)?.isVisible = allowExport
        menu.findItem(R.id.menu_tunnel_conf)?.isVisible = allowExport
    }

    override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
        val showQr = when (menuItem.itemId) {
            R.id.menu_tunnel_qr -> true
            R.id.menu_tunnel_conf -> false
            else -> return false
        }
        val tunnel = selectedTunnel ?: return true
        if (AdminKnobs.disableConfigExport) return true
        val prompt = if (showQr) R.string.biometric_prompt_tunnel_qr else R.string.biometric_prompt_zip_exporter_title
        BiometricAuthenticator.authenticate(prompt, this) {
            when (it) {
                is BiometricAuthenticator.Result.Success, BiometricAuthenticator.Result.HardwareUnavailableOrDisabled -> {
                    if (view == null || selectedTunnel != tunnel || AdminKnobs.disableConfigExport) return@authenticate
                    if (showQr) {
                        showQr(tunnel)
                    } else {
                        pendingExportName = tunnel.name
                        exportLauncher.launch("${tunnel.name}.conf")
                    }
                }
                is BiometricAuthenticator.Result.Failure -> showMessage(it.message)
                BiometricAuthenticator.Result.Cancelled -> Unit
            }
        }
        return true
    }

    private fun showQr(tunnel: ObservableTunnel) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val config = tunnel.getConfigAsync().toWgQuickString()
                val bitmap = withContext(Dispatchers.Default) {
                    BarcodeEncoder().encodeBitmap(
                        config, BarcodeFormat.QR_CODE, 768, 768,
                        mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
                    )
                }
                if (selectedTunnel != tunnel || !isResumed || AdminKnobs.disableConfigExport) return@launch
                val dm = resources.displayMetrics
                val size = minOf((dm.widthPixels * 0.7).toInt(), (dm.heightPixels * 0.44).toInt())
                val dialogBuilder = MaterialAlertDialogBuilder(requireContext())
                val image = ImageView(dialogBuilder.context).apply {
                    contentDescription = getString(R.string.tunnel_qr)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageBitmap(bitmap)
                }
                val container = FrameLayout(dialogBuilder.context).apply {
                    addView(image, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                }
                qrDialog?.dismiss()
                qrDialog = dialogBuilder
                    .setTitle(tunnel.name)
                    .setMessage(R.string.tunnel_qr_description)
                    .setView(container)
                    .setPositiveButton(R.string.tunnel_qr_close, null)
                    .create().also { dialog ->
                        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        dialog.setOnDismissListener { qrDialog = null }
                        dialog.show()
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: WriterException) {
                showMessage(getString(R.string.tunnel_qr_too_large))
            } catch (e: Exception) {
                showMessage(getString(R.string.tunnel_qr_error, ErrorMessages[e]))
            }
        }
    }

    private fun showMessage(message: CharSequence) {
        view?.let { Snackbar.make(it, message, Snackbar.LENGTH_LONG).show() }
    }

    override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
        menuInflater.inflate(R.menu.tunnel_detail, menu)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        super.onCreateView(inflater, container, savedInstanceState)
        binding = TunnelDetailFragmentBinding.inflate(inflater, container, false)
        binding?.executePendingBindings()
        return binding?.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().addMenuProvider(this, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    override fun onDestroyView() {
        qrDialog?.dismiss()
        binding = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        timerActive = true
        lifecycleScope.launch {
            while (timerActive) {
                updateStats()
                delay(1000)
            }
        }
    }

    override fun onSelectedTunnelChanged(oldTunnel: ObservableTunnel?, newTunnel: ObservableTunnel?) {
        val binding = binding ?: return
        activity?.invalidateOptionsMenu()
        qrDialog?.dismiss()
        binding.tunnel = newTunnel
        if (newTunnel == null) {
            binding.config = null
        } else {
            lifecycleScope.launch {
                try {
                    binding.config = newTunnel.getConfigAsync()
                } catch (_: Throwable) {
                    binding.config = null
                }
            }
        }
        lastState = Tunnel.State.TOGGLE
        lifecycleScope.launch { updateStats() }
    }

    override fun onStop() {
        timerActive = false
        super.onStop()
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        binding ?: return
        binding!!.fragment = this
        onSelectedTunnelChanged(null, selectedTunnel)
        super.onViewStateRestored(savedInstanceState)
    }

    private suspend fun updateStats() {
        val binding = binding ?: return
        val tunnel = binding.tunnel ?: return
        if (!isResumed) return
        val state = tunnel.state
        if (state != Tunnel.State.UP && lastState == state) return
        lastState = state
        try {
            val statistics = tunnel.getStatisticsAsync()
            for (i in 0 until binding.peersLayout.childCount) {
                val peer: TunnelDetailPeerBinding = DataBindingUtil.getBinding(binding.peersLayout.getChildAt(i))
                    ?: continue
                val publicKey = peer.item!!.publicKey
                val peerStats = statistics.peer(publicKey)
                if (peerStats == null || (peerStats.rxBytes == 0L && peerStats.txBytes == 0L)) {
                    peer.transferLabel.visibility = View.GONE
                    peer.transferText.visibility = View.GONE
                } else {
                    peer.transferText.text = getString(
                        R.string.transfer_rx_tx,
                        QuantityFormatter.formatBytes(peerStats.rxBytes),
                        QuantityFormatter.formatBytes(peerStats.txBytes)
                    )
                    peer.transferLabel.visibility = View.VISIBLE
                    peer.transferText.visibility = View.VISIBLE
                }
                if (peerStats == null || peerStats.latestHandshakeEpochMillis == 0L) {
                    peer.latestHandshakeLabel.visibility = View.GONE
                    peer.latestHandshakeText.visibility = View.GONE
                } else {
                    peer.latestHandshakeText.text = QuantityFormatter.formatEpochAgo(peerStats.latestHandshakeEpochMillis)
                    peer.latestHandshakeLabel.visibility = View.VISIBLE
                    peer.latestHandshakeText.visibility = View.VISIBLE
                }
            }
        } catch (e: Throwable) {
            for (i in 0 until binding.peersLayout.childCount) {
                val peer: TunnelDetailPeerBinding = DataBindingUtil.getBinding(binding.peersLayout.getChildAt(i))
                    ?: continue
                peer.transferLabel.visibility = View.GONE
                peer.transferText.visibility = View.GONE
                peer.latestHandshakeLabel.visibility = View.GONE
                peer.latestHandshakeText.visibility = View.GONE
            }
        }
    }
    companion object {
        private const val EXPORT_NAME = "export_name"
    }
}
