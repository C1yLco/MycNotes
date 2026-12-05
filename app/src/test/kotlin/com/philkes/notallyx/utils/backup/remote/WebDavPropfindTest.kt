package com.philkes.notallyx.utils.backup.remote

import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class WebDavPropfindTest {
    private val folder = "https://dav.example/remote.php/dav/files/user/My%20Backups/".toHttpUrl()
    private val name =
        "MycNotes-backup-20261205123456789_11111111-1111-1111-1111-111111111111_" +
            "22222222-2222-2222-2222-222222222222_${"a".repeat(64)}.zip"

    @Test
    fun acceptsEncodedAbsolutePathAndIgnoresFailedProperties() {
        assertEquals(
            listOf(RemoteBackup(name, 4294968000L)),
            parse(
                """<response><href>${folder.encodedPath}$name</href>
                    <propstat><prop><getcontentlength>10</getcontentlength></prop>
                        <status>HTTP/1.1 404 Not Found</status></propstat>
                    <propstat><prop><resourcetype/><getcontentlength>4294968000</getcontentlength></prop>
                        <status>HTTP/1.1 200 OK</status></propstat>
                </response>"""
            ),
        )
    }

    @Test
    fun acceptsAbsoluteAndRelativeHrefsForDirectChildren() {
        assertEquals(
            listOf(RemoteBackup(name, 12), RemoteBackup(name, 14)),
            parse(response("$folder$name", 12) + response(name, 14)),
        )
    }

    @Test
    fun ignoresCollectionsTemporaryFilesAndOtherLocations() {
        assertEquals(
            emptyList<RemoteBackup>(),
            parse(
                response(name, 12, "<collection/>") +
                    response("nested/$name", 12) +
                    response("../$name", 12) +
                    response("https://other.example${folder.encodedPath}$name", 12) +
                    response("MycNotes-upload-example.partial", 12) +
                    response(name, 0)
            ),
        )
    }

    @Test
    fun rejectsDoctype() {
        assertThrows(IOException::class.java) {
            XmlElement.parse(
                """<!DOCTYPE multistatus [<!ENTITY external SYSTEM "file:///unused">]>
                    <multistatus xmlns="DAV:">&external;</multistatus>""".byteInputStream()
            )
        }
    }

    private fun response(href: String, size: Long, type: String = "") =
        """<response><href>$href</href><propstat><prop>
                <resourcetype>$type</resourcetype><getcontentlength>$size</getcontentlength>
            </prop><status>HTTP/1.1 200 OK</status></propstat></response>"""

    private fun parse(entries: String) =
        parseWebDav(
            XmlElement.parse("""<multistatus xmlns="DAV:">$entries</multistatus>""".byteInputStream()),
            folder,
        )
}
