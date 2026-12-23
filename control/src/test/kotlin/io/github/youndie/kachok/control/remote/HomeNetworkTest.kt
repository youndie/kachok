package io.github.youndie.kachok.control.remote

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeNetworkTest {
    private fun of(
        vararg addresses: String,
        isUp: Boolean = true,
        isLoopback: Boolean = false,
        isPointToPoint: Boolean = false,
    ) = HomeNetwork.Interface(isUp, isLoopback, isPointToPoint, addresses.map(InetAddress::getByName))

    @Test
    fun aComputerWithTwoNetworksOffersBothAddresses() {
        assertEquals(
            listOf("192.168.0.20", "10.1.2.3", "172.16.0.9"),
            HomeNetwork
                .addressesOf(listOf(of("192.168.0.20", "fe80::1"), of("10.1.2.3", "172.16.0.9", "192.168.0.20"))),
        )
    }

    /** As a Mac with a VPN lists them. The home's keep the order the system has them in. */
    @Test
    fun theAddressOfAVpnComesAfterTheHomes() =
        assertEquals(
            listOf("192.168.1.105", "10.0.0.7", "172.19.0.1"),
            HomeNetwork.addressesOf(
                listOf(of("172.19.0.1", isPointToPoint = true), of("192.168.1.105"), of("10.0.0.7")),
            ),
        )

    @Test
    fun whatAPhoneCannotReachIsNotOffered() {
        assertEquals(
            emptyList(),
            HomeNetwork.addressesOf(
                listOf(
                    of("192.168.0.20", isUp = false),
                    of("10.0.0.1", isLoopback = true),
                    of("8.8.8.8", "169.254.3.4", "fec0::1", "2001:db8::1"),
                    of(),
                ),
            ),
        )
        assertEquals(emptyList(), HomeNetwork.addressesOf(emptyList()))
    }

    @Test
    fun thisComputersAreTheOnesTheSystemHas() {
        val all =
            NetworkInterface
                .networkInterfaces()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses() }
                .toList()
        assertEquals(
            all
                .filterIsInstance<Inet4Address>()
                .filter { it.isSiteLocalAddress }
                .map { it.hostAddress }
                .toSet(),
            HomeNetwork.addresses().toSet(),
        )
    }

    @Test
    fun thisComputerHasAName() {
        assertEquals(InetAddress.getLocalHost().hostName, HomeNetwork.hostName())
    }

    @Test
    fun aComputerIsCalledByTheFirstLabelOfItsName() {
        assertEquals("study-pc", HomeNetwork.nameOf("study-pc.home.lan", "192.168.0.20"))
        assertEquals("study-pc", HomeNetwork.nameOf(" study-pc ", "192.168.0.20"))
        assertEquals("pc2", HomeNetwork.nameOf("pc2", "192.168.0.20"))
    }

    @Test
    fun aNameThatSaysNothingIsReplacedByTheAddress() {
        listOf(null, "", " ", "localhost", "LocalHost.localdomain", "192.168.0.20", "fe80::1", ".lan").forEach {
            assertEquals("kachok at 192.168.0.20", HomeNetwork.nameOf(it, "192.168.0.20"), "for $it")
        }
    }
}
