package com.ludens.pulse.data

import android.util.Base64
import java.math.BigInteger
import java.security.MessageDigest

/// Verifies OndaPlayer Full codes offline with the seller public key.
/// Code format: "LS1|<base64 payload>|<base64 signature>",
/// payload: "OndaPlayer|FULL|<email>|<issued date>".
object FullLicence {
    private const val E_HEX = "10001"
    private const val N_HEX =
"9f2a28903a9f1d360a5abad2ddb1676fa9b48373171a8e188fdc149c3c66bcfa" +
        "807ddb9902c448a35909bb107cb3118342236deb6bd67a8d73a58e561cbbd2ec353b03" +
        "b8d1469ed243431949da5f1b4e7664e70598e121fb119a5abd7463babbd277a6a8f619" +
        "a5836cefe16270b79d4e741d55f02abe86f125de477d0862428d06e01d377fa297e935" +
        "a2671ffa0958ef8d7f18f1444a0f005b8144c5b8468c76d3f64a64049065941353daaf" +
        "096c5390ed659b70040abc79c69c568ce92ef1dba23acce03350f239ba2532a2a533854" +
        "16b5e2a7d14ae77bd29dc966fb483929d9f1849b30d7062f9e43d46dd9e31413c119f6" +
        "47bc68bb0f3c309cb99852021e5"

    fun isValid(code: String, email: String): Boolean {
        val parts = code.trim().split("|")
        if (parts.size != 3 || parts[0] != "LS1") return false

        val payloadBytes = decode(parts[1]) ?: return false
        val signature = decode(parts[2]) ?: return false
        if (signature.size != 256) return false

        val payload = String(payloadBytes, Charsets.UTF_8)
        if (!payload.startsWith("OndaPlayer|FULL|")) return false

        val fields = payload.split("|")
        if (fields.size < 4) return false
        if (!fields[2].equals(email.trim(), ignoreCase = true)) return false

        val digest = MessageDigest.getInstance("SHA-256").digest(payloadBytes)
        val block = ByteArray(256)
        block[0] = 0x01
        System.arraycopy(digest, 0, block, 1, 32)

        val signatureValue = BigInteger(1, signature.reversedArray())
        val plain = signatureValue.modPow(BigInteger(E_HEX, 16), BigInteger(N_HEX, 16))
        return littleEndian(plain, 256).contentEquals(block)
    }

    private fun decode(value: String): ByteArray? =
        runCatching { Base64.decode(value, Base64.DEFAULT) }.getOrNull()

    private fun littleEndian(value: BigInteger, size: Int): ByteArray {
        val bigEndian = value.toByteArray()
        val start = if (bigEndian.size > size) bigEndian.size - size else 0
        val out = ByteArray(size)
        for (i in start until bigEndian.size) {
            out[bigEndian.size - 1 - i] = bigEndian[i]
        }
        return out
    }
}
