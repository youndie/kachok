package io.github.youndie.kachok.remote.pairing

import io.github.youndie.kachok.remote.net.Pairing

/** Where the phone keeps the one pairing it has, across its own restarts. Not a thread that draws calls these. */
public interface PairingStore {
    /** Null when there is none, and when what is there cannot be read any more. */
    public suspend fun read(): Pairing?

    public suspend fun write(pairing: Pairing)

    /** Nothing of it is left on the phone when this returns. */
    public suspend fun forget()

    /** Until the app is closed: on a desk, and in tests. */
    public class InMemory(
        private var pairing: Pairing? = null,
    ) : PairingStore {
        override suspend fun read(): Pairing? = pairing

        override suspend fun write(pairing: Pairing) {
            this.pairing = pairing
        }

        override suspend fun forget() {
            pairing = null
        }
    }
}
