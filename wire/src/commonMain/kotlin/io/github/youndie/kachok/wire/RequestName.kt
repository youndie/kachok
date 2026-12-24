package io.github.youndie.kachok.wire

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The request's name in the contract, which is what [Reply.Refused.request] says. A refusal carries nothing else
 * that tells a client which of its requests it is about.
 */
public val Request.wireName: String
    get() =
        Json
            .encodeToJsonElement<Request>(this)
            .jsonObject
            .getValue("type")
            .jsonPrimitive
            .content
