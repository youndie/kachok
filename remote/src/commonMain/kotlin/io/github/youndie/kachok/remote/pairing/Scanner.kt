package io.github.youndie.kachok.remote.pairing

/** The system's own scanner of QR codes, which draws itself over the app. */
public fun interface Scanner {
    public suspend fun scan(): Scan

    /** What came of it. */
    public sealed interface Scan {
        /** A code was read; whose it is, is not the scanner's to know. */
        public class Read(
            public val text: String,
        ) : Scan

        /** The person closed it. */
        public data object Cancelled : Scan

        public data object NoScanner : Scan

        /** There is one, and the phone is still fetching it. */
        public data object NotYet : Scan

        public data object NoCamera : Scan
    }
}
