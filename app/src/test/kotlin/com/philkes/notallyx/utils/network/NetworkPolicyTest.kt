package com.philkes.notallyx.utils.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {
    private val destination = "https://backup.example:8443/folder/".toHttpUrl()
    private val upload = BackupNetworkRequest(BackupNetworkPurpose.UPLOAD, destination)

    @Test
    fun requiresOptInAndABackupPurpose() {
        assertFalse(NetworkPolicy.allows(false, destination, upload))
        assertFalse(NetworkPolicy.allows(true, destination, null))
        for (purpose in BackupNetworkPurpose.entries) {
            assertTrue(NetworkPolicy.allows(true, destination, BackupNetworkRequest(purpose, destination)))
        }
    }

    @Test
    fun restrictsRequestsToTheBackupHttpsOrigin() {
        val backupFile = destination.newBuilder().addPathSegment("backup.zip").build()
        assertTrue(NetworkPolicy.allows(true, backupFile, upload))

        for (url in listOf(
            "http://backup.example:8443/folder/",
            "https://backup.example/folder/",
            "https://other.example:8443/folder/",
            "https://user:secret@backup.example:8443/folder/",
        )) {
            assertFalse(NetworkPolicy.allows(true, url.toHttpUrl(), upload))
        }
    }

    @Test
    fun interceptorRechecksConsentAndStopsDeniedCallsBeforeDownstreamInterceptors() {
        var enabled = false
        var proceeded = 0
        val attempts = mutableListOf<Pair<String, BackupNetworkPurpose>>()
        val client = NetworkPolicy(
            enabled = { enabled },
            recordAttempt = { url, purpose -> attempts.add(url.host to purpose) },
        ).createBackupClient()
            .newBuilder()
            .addInterceptor { chain ->
                proceeded++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        val untagged = Request.Builder().url(destination).build()
        val authorized = untagged.newBuilder().tag(BackupNetworkRequest::class.java, upload).build()

        assertThrows(NetworkDeniedException::class.java) { client.newCall(authorized).execute() }
        enabled = true
        assertThrows(NetworkDeniedException::class.java) { client.newCall(untagged).execute() }
        val wrongHost = authorized.newBuilder().url("https://other.example:8443/").build()
        assertThrows(NetworkDeniedException::class.java) { client.newCall(wrongHost).execute() }
        client.newCall(authorized).execute().use { assertEquals(200, it.code) }

        val queued = client.newCall(authorized)
        enabled = false
        assertThrows(NetworkDeniedException::class.java) { queued.execute() }
        assertEquals(1, proceeded)
        assertEquals(listOf(destination.host to BackupNetworkPurpose.UPLOAD), attempts)
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }
}
