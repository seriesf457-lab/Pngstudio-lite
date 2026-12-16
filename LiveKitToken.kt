package com.example.pngtuber

import android.util.Base64
import org.json.JSONObject
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Gera o token de acesso do LiveKit (JWT HS256) direto no celular,
 * para você não precisar de um servidor próprio.
 *
 * ATENÇÃO: isso exige que a API Secret fique no celular de cada pessoa.
 * Tudo bem para um grupo de amigos; para um app público, gere o token em um servidor.
 */
object LiveKitToken {

    fun create(apiKey: String, apiSecret: String, room: String, identity: String, name: String): String {
        val now = System.currentTimeMillis() / 1000
        val header = """{"alg":"HS256","typ":"JWT"}"""
        val grant = JSONObject()
            .put("room", room)
            .put("roomJoin", true)
            .put("canPublish", true)
            .put("canSubscribe", true)
            .put("canPublishData", true)
        val payload = JSONObject()
            .put("iss", apiKey)
            .put("sub", identity)
            .put("name", name)
            .put("nbf", now - 30)
            .put("exp", now + 6 * 3600)
            .put("video", grant)
            .toString()

        val input = b64(header.toByteArray()) + "." + b64(payload.toByteArray())
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(apiSecret.toByteArray(), "HmacSHA256"))
        return input + "." + b64(mac.doFinal(input.toByteArray()))
    }

    private fun b64(b: ByteArray): String =
        Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
