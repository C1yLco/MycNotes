package com.philkes.notallyx.utils.backup.remote

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class S3SignatureTest {
    // Published AWS S3 SigV4 examples (public example credentials).
    // https://docs.aws.amazon.com/AmazonS3/latest/developerguide/sig-v4-header-based-auth.html
    @Test
    fun signsGetObjectWithRange() {
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request," +
                "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date," +
                "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41",
            sign("GET", "/test.txt", mapOf("Range" to "bytes=0-9")),
        )
    }

    @Test
    fun signsPutObjectWithEscapedPathAndPayload() {
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request," +
                "SignedHeaders=date;host;x-amz-content-sha256;x-amz-date;x-amz-storage-class," +
                "Signature=98ad721746da40c64f1a55b78f14c238d841ea1380cd77a1b5971af0ece108bd",
            sign(
                "PUT",
                "/test%24file.text",
                mapOf(
                    "Date" to "Fri, 24 May 2013 00:00:00 GMT",
                    "X-Amz-Storage-Class" to "REDUCED_REDUNDANCY",
                    "X-Amz-Content-Sha256" to
                        "44ce7dd67c959e0d3524ffac1771dfbba87d2b6b4b4e99e42034a8b803f8b072",
                ),
            ),
        )
    }

    @Test
    fun sortsQueryParameters() {
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request," +
                "SignedHeaders=host;x-amz-content-sha256;x-amz-date," +
                "Signature=34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7",
            sign("GET", "/?prefix=J&max-keys=2"),
        )
    }

    @Test
    fun preservesEmptyQueryValue() {
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request," +
                "SignedHeaders=host;x-amz-content-sha256;x-amz-date," +
                "Signature=fea454ca298b7da1c68078a5d1bdbfbbe0d65c699e0f91ac7a200a0136783543",
            sign("GET", "/?lifecycle"),
        )
    }

    private fun sign(method: String, path: String, headers: Map<String, String> = emptyMap()): String {
        val url = "https://examplebucket.s3.amazonaws.com$path".toHttpUrl()
        return S3Signature.authorization(
            method,
            url,
            mapOf(
                "Host" to S3Signature.host(url),
                "X-Amz-Date" to "20130524T000000Z",
                "X-Amz-Content-Sha256" to S3Signature.emptyHash,
            ) + headers,
            "us-east-1",
            "AKIAIOSFODNN7EXAMPLE",
            "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
        )
    }
}
