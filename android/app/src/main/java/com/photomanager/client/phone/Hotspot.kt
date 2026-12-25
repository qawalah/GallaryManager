package com.photomanager.client.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import java.net.Inet4Address
import java.net.NetworkInterface

/** A hotspot as Android says it is: whether this phone runs it, and the network card it is on. */
data class Group(val name: String, val password: String, val mine: Boolean, val card: String, val joined: Int = 0)

/** What the hotspot needs from Android. Answers come on the main thread. */
interface Radio {
    /** Why it cannot be started now, in words, or "". */
    fun problem(): String
    fun group(then: (Group?) -> Unit)
    /** The answer is "" or why not. */
    fun create(name: String, password: String, fast: Boolean, then: (String) -> Unit)
    fun remove()
    fun address(card: String): String
}

/**
 * A hotspot for the camera, always with the same name, password and address,
 * so that the camera is set up once.
 *
 * Not the phone's own hotspot. An app may not start that one, and Android picks
 * another address for it after a restart. This is Wi-Fi Direct with the phone
 * as the owner of the group: to a camera an ordinary network with a password.
 * Android starts its address at 192.168.49.1 (`PrivateAddressCoordinator`) and
 * leaves that only when the Wi-Fi the phone is on uses the same numbers, so what
 * is shown is read off the network card and never assumed.
 *
 * Used on the main thread only.
 */
class Hotspot(private val radio: Radio, private val name: String, private val password: String,
              private val fast: Boolean, private val tell: (Now) -> Unit) {
    data class Now(val name: String = "", val password: String = "", val address: String = "", val error: String = "", val joined: Int = 0)

    private var asked = false
    private var over = false

    /** Is it there? Started if not, so it comes back after Wi-Fi was off for a moment. */
    fun keep() {
        if (over || asked) return
        val why = radio.problem()
        if (why.isNotEmpty()) { tell(Now(error = why)); return }
        asked = true
        radio.group { g ->
            asked = false
            when {
                over -> if (g != null && ours(g)) radio.remove()
                g != null && ours(g) -> tell(Now(g.name, g.password, radio.address(g.card), joined = g.joined))
                // Somebody is casting to a television, or another app shares files.
                g != null -> tell(Now(error = "Another app is using Wi-Fi Direct. Stop casting or sharing, and the hotspot starts."))
                else -> {
                    asked = true
                    radio.create(name, password, fast) { no ->
                        asked = false
                        if (over) { if (no.isEmpty()) radio.remove() }
                        else if (no.isNotEmpty()) tell(Now(error = no))
                    }
                }
            }
        }
    }

    // Before Android 10 the name is Android's own, and the group is ours if this phone runs it.
    private fun ours(g: Group) = g.mine && (g.name == name || Build.VERSION.SDK_INT < 29)

    fun stop() {
        if (over) return
        over = true
        // One being made is removed as soon as it is there.
        if (!asked) radio.group { g -> if (g != null && ours(g)) radio.remove() }
    }

    companion object {
        /** Android insists on the beginning. */
        const val NAME = "DIRECT-GM-Camera"
        const val USUAL = "192.168.49.1"

        fun goodPassword(p: String) = p.length in 8..63 && p.all { it.code in 32..126 }

        val permission get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
                               else Manifest.permission.ACCESS_FINE_LOCATION
    }
}

@SuppressLint("MissingPermission")                  // `problem` is asked first, every time
class PhoneRadio(private val context: Context) : Radio {
    private val p2p = context.getSystemService(WifiP2pManager::class.java)
    private var line: WifiP2pManager.Channel? = null

    private fun line(): WifiP2pManager.Channel? = line ?: p2p?.initialize(context, Looper.getMainLooper()) { line = null }.also { line = it }

    override fun problem() = when {
        p2p == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT) ->
            "This phone has no Wi-Fi Direct, so the app cannot start a hotspot. Use the phone's own."
        !Storage.has(context, Hotspot.permission) ->
            if (Build.VERSION.SDK_INT >= 33) "Allow nearby devices for Gallery Manager in Android's settings, then start again."
            else "Allow location for Gallery Manager in Android's settings, then start again. Android asks it of every app with a hotspot."
        context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled != true ->
            "Turn on Wi-Fi. The hotspot needs it on, but not connected to anything."
        Build.VERSION.SDK_INT in 28..32 && context.getSystemService(LocationManager::class.java)?.isLocationEnabled != true ->
            "Turn on Location. This version of Android starts no hotspot for an app without it."
        else -> ""
    }

    override fun group(then: (Group?) -> Unit) {
        val l = line() ?: return then(null)
        p2p!!.requestGroupInfo(l) { g ->
            then(g?.let { Group(it.networkName.orEmpty(), it.passphrase.orEmpty(), it.isGroupOwner, it.`interface`.orEmpty(), it.clientList?.size ?: 0) }) }
    }

    override fun create(name: String, password: String, fast: Boolean, then: (String) -> Unit) {
        val l = line() ?: return then(FAILED)
        val heard = object : WifiP2pManager.ActionListener {
            override fun onSuccess() = then("")
            override fun onFailure(reason: Int) = then(if (fast && Build.VERSION.SDK_INT >= 29) "$FAILED Or choose 2.4 GHz." else FAILED)
        }
        if (Build.VERSION.SDK_INT >= 29) p2p!!.createGroup(l, WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(password)
            .setGroupOperatingBand(if (fast) WifiP2pConfig.GROUP_OWNER_BAND_5GHZ else WifiP2pConfig.GROUP_OWNER_BAND_2GHZ).build(), heard)
        // It chooses the name and password itself, and keeps them.
        else p2p!!.createGroup(l, heard)
    }

    override fun remove() { line()?.let { p2p?.removeGroup(it, null) } }

    override fun address(card: String): String = try {
        NetworkInterface.getByName(card)?.inetAddresses?.toList().orEmpty()
            .firstOrNull { it is Inet4Address }?.hostAddress.orEmpty()
    } catch (e: Exception) { "" }

    private companion object {
        const val FAILED = "Android did not start the hotspot. If the phone's own hotspot is on, turn it off."
    }
}
