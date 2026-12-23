package io.github.youndie.kachok.wire

/**
 * The version of this contract, said by both sides before anything else is
 * ([B-197](../../../../../../../../../docs/backlog/B-197-wire-pair-hello-and-why-a-refusal.md)).
 *
 * It goes up when an older side can no longer be spoken to, and not when something is added: a new
 * field has a default and a new reason reads as [Refusal.OTHER], so those need no number.
 */
public object Version {
    /** What this side speaks. */
    public const val CURRENT: Int = 1

    /** The oldest it still understands. */
    public const val OLDEST: Int = 1

    /**
     * Whether a backend can speak to a remote of version [theirs]: null when it can, and otherwise the
     * refusal, whose sentence says which of the two has to be updated.
     */
    public fun refusal(
        request: String,
        theirs: Int,
        current: Int = CURRENT,
        oldest: Int = OLDEST,
    ): Reply.Refused? =
        when {
            theirs < oldest -> {
                Reply.Refused(
                    request,
                    "this app is older than the client on the computer can speak to; update the app",
                    Refusal.VERSION,
                )
            }

            theirs > current -> {
                Reply.Refused(
                    request,
                    "the client on the computer is older than this app can speak to; update the client",
                    Refusal.VERSION,
                )
            }

            else -> {
                null
            }
        }
}
