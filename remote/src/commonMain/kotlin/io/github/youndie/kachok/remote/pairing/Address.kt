package io.github.youndie.kachok.remote.pairing

import io.github.youndie.kachok.wire.PairingLink

/** Where a person says the computer is: `192.168.0.20`, or `192.168.0.20:6890`. */
internal class Address(
    val host: String,
    val port: Int,
) {
    override fun toString(): String = "$host:$port"

    companion object {
        /** Null for what cannot be an address: nothing at all, a port that is none, a colon too many. */
        fun parse(typed: String): Address? {
            val said = typed.filterNot { it.isWhitespace() }.split(':')
            val host = said.first()
            val port = if (said.size == 1) PairingLink.USUAL_PORT else said[1].toIntOrNull()
            if (host.isEmpty() || said.size > 2 || port == null || port !in PairingLink.PORTS) return null
            return Address(host, port)
        }
    }
}
