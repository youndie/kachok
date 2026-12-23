package io.github.youndie.kachok.wire

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Why a request was refused, for a program that has to choose what to do next: go back to pairing
 * for one of these and stay where it is for another.
 *
 * Not the sentence matched against a pattern, which would freeze its wording. A closed set, with
 * [OTHER] for what this side does not know: a newer backend's reason still arrives with its sentence.
 */
@Serializable(with = RefusalSerializer::class)
public enum class Refusal(
    internal val word: String,
) {
    /** The code was right and is too old. */
    CODE_EXPIRED("codeExpired"),

    /** The code was right and has already let somebody in. */
    CODE_USED("codeUsed"),

    /** Not the code on the screen. */
    CODE_WRONG("codeWrong"),

    /** The token opens nothing: the device was revoked, or never was. The one reason to forget a pairing. */
    NOT_PAIRED("notPaired"),

    /** One of the two sides has to be updated; the sentence says which. */
    VERSION("version"),

    /** A person at the computer may ask for this and a remote may not. */
    NOT_FOR_REMOTE("notForRemote"),

    /** Anything else, every refusal of before this field included. */
    OTHER("other"),
}

/** Reads a word it does not know as [Refusal.OTHER], where the generated one refuses the whole reply. */
internal object RefusalSerializer : KSerializer<Refusal> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("io.github.youndie.kachok.wire.Refusal", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: Refusal,
    ): Unit = encoder.encodeString(value.word)

    override fun deserialize(decoder: Decoder): Refusal {
        val word = decoder.decodeString()
        return Refusal.entries.firstOrNull { it.word == word } ?: Refusal.OTHER
    }
}
