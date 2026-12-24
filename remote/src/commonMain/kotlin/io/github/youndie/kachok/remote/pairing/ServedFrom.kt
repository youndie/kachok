package io.github.youndie.kachok.remote.pairing

import io.github.youndie.kachok.wire.PairingLink

/**
 * The computer that a page came from, which is the one it is a remote for
 * ([B-253](../../../../../../../../../../docs/backlog/B-253-the-remote-is-built-for-a-browser.md)). Such a remote asks for no
 * address and scans nothing.
 */
public class ServedFrom(
    public val host: String,
    public val port: Int,
    /** What the link had after its `#`; null when it was opened without a code. */
    internal val code: String?,
) {
    internal val address: Address get() = Address(host, port)

    public companion object {
        /** From the address a page was opened at, whole. */
        public fun of(
            address: String,
            host: String,
            port: Int,
        ): ServedFrom = ServedFrom(host, port, PairingLink.parse(address)?.code)
    }
}
