package io.github.youndie.kachok.control.remote

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Where a phone on the same network finds this computer, and what the computer is called
 * ([B-199](../../../../../../../../../../docs/backlog/B-199-the-listener-refuses-everything-unpaired.md)).
 */
public object HomeNetwork {
    /** What is asked of the system's interfaces, so that a test can answer for them. */
    internal class Interface(
        val isUp: Boolean,
        val isLoopback: Boolean,
        /** A tunnel, as a VPN's is. */
        val isPointToPoint: Boolean,
        val addresses: List<InetAddress>,
    )

    /**
     * The private IPv4 addresses of the interfaces that are up. Read when a code is shown and not
     * kept: a laptop changes networks. None means that no phone can reach this computer.
     *
     * A person who types one takes the first, so a tunnel's come last, wherever the system has them. They
     * are not left out: a phone may be in the same VPN.
     */
    public fun addresses(): List<String> = addressesOf(systemInterfaces())

    internal fun addressesOf(interfaces: List<Interface>): List<String> =
        interfaces
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { it.isPointToPoint }
            .flatMap { it.addresses }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct()

    private fun systemInterfaces(): List<Interface> =
        try {
            NetworkInterface.getNetworkInterfaces().toList().map {
                Interface(it.isUp, it.isLoopback, it.isPointToPoint, it.inetAddresses.toList())
            }
        } catch (gone: IOException) {
            // An interface that went away while it was being asked. The next code asks again.
            emptyList()
        }

    /**
     * The system's name for this computer, or null when it has none. It may ask the network, so not on
     * a drawing thread.
     */
    public fun hostName(): String? =
        try {
            InetAddress.getLocalHost().hostName
        } catch (nameless: IOException) {
            null
        }

    /**
     * What a phone shows for this computer: the first label of [hostName], or where it is when the
     * name says nothing about which computer it is.
     */
    public fun nameOf(
        hostName: String?,
        address: String,
    ): String {
        val label = hostName.orEmpty().trim().substringBefore('.')
        val saysNothing =
            label.isEmpty() || label.equals("localhost", ignoreCase = true) || label.all(Char::isDigit) || ':' in label
        return if (saysNothing) "kachok at $address" else label
    }
}
