package com.philkes.notallyx.utils.backup.remote

import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(Locale.ROOT, it) }

internal object S3Signature {
    val emptyHash = sha256("")

    // Encode UTF-8 bytes using AWS's unreserved set, including in query names and values.
    fun encode(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val unsigned = byte.toInt() and 0xff
            val character = unsigned.toChar()
            if (character in 'A'..'Z' || character in 'a'..'z' ||
                character in '0'..'9' || character in "-_.~"
            ) {
                append(character)
            } else {
                append('%')
                append("0123456789ABCDEF"[unsigned shr 4])
                append("0123456789ABCDEF"[unsigned and 15])
            }
        }
    }

    fun host(url: HttpUrl): String {
        val host = if (':' in url.host) "[${url.host}]" else url.host
        return if (url.port == 443) host else "$host:${url.port}"
    }

    fun authorization(
        method: String,
        url: HttpUrl,
        headers: Map<String, String>,
        region: String,
        accessKey: String,
        secret: String,
    ): String {
        val canonicalHeaders = headers.mapKeys { it.key.lowercase(Locale.ROOT) }.toSortedMap()
        val timestamp = canonicalHeaders.getValue("x-amz-date")
        val date = timestamp.take(8)
        val query = (0 until url.querySize)
            .map { encode(url.queryParameterName(it)) to encode(url.queryParameterValue(it).orEmpty()) }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { (name, value) -> "$name=$value" }
        val signedHeaders = canonicalHeaders.keys.joinToString(";")
        val normalizedHeaders = canonicalHeaders.entries.joinToString("") { (name, value) ->
            "$name:${value.trim().replace(Regex("[ \\t]+"), " ")}\n"
        }
        val path = url.pathSegments.joinToString("/", prefix = "/", transform = ::encode)
        val canonicalRequest = listOf(
            method, path, query, normalizedHeaders, signedHeaders,
            canonicalHeaders.getValue("x-amz-content-sha256"),
        ).joinToString("\n")
        val scope = "$date/$region/s3/aws4_request"
        val algorithm = "AWS4-HMAC-SHA256"
        val stringToSign = "$algorithm\n$timestamp\n$scope\n${sha256(canonicalRequest)}"
        val signingKey = listOf(date, region, "s3", "aws4_request")
            .fold("AWS4$secret".toByteArray(Charsets.UTF_8), ::hmac)
        val signature = hmac(signingKey, stringToSign).hex()
        return "$algorithm Credential=$accessKey/$scope,SignedHeaders=$signedHeaders,Signature=$signature"
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).hex()

    private fun hmac(key: ByteArray, value: String): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, algorithm))
            doFinal(value.toByteArray(Charsets.UTF_8))
        }
}
