package com.philkes.notallyx.utils.backup.remote

import android.util.Xml
import java.io.IOException
import java.io.InputStream
import okhttp3.HttpUrl
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

internal class XmlElement(val name: String, val namespace: String) {
    val children = mutableListOf<XmlElement>()
    private val content = StringBuilder()
    val text: String get() = content.toString()
    fun child(name: String, namespace: String = this.namespace): XmlElement? =
        children.firstOrNull { it.name == name && it.namespace == namespace }

    companion object {
        fun parse(stream: InputStream): XmlElement {
            try {
                val parser = Xml.newPullParser().apply {
                    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                    setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
                    setInput(stream, null)
                }
                val stack = mutableListOf<XmlElement>()
                var root: XmlElement? = null
                while (true) {
                    when (parser.nextToken()) {
                        XmlPullParser.END_DOCUMENT ->
                            return root ?: throw IOException("Empty remote XML response")
                        XmlPullParser.DOCDECL -> throw IOException("Unexpected XML declaration")
                        XmlPullParser.START_TAG -> {
                            if (stack.size >= 32) throw IOException("Remote XML is too deeply nested")
                            val element = XmlElement(parser.name, parser.namespace.orEmpty())
                            stack.lastOrNull()?.children?.add(element)
                            if (stack.isEmpty()) root = element
                            stack.add(element)
                        }
                        XmlPullParser.END_TAG -> stack.removeAt(stack.lastIndex)
                        XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> {
                            val text = parser.text ?: throw IOException("Invalid XML entity")
                            stack.lastOrNull()?.content?.append(text)
                        }
                    }
                }
            } catch (e: XmlPullParserException) {
                throw IOException("Invalid remote XML response", e)
            }
        }
    }
}

internal fun parseWebDav(root: XmlElement, folder: HttpUrl): List<RemoteBackup> {
    if (root.name != "multistatus" || root.namespace != "DAV:") {
        throw IOException("Invalid WebDAV multistatus")
    }
    val parent = folder.pathSegments.dropLast(1)
    return root.children.mapNotNull { entry ->
        if (entry.name != "response" || entry.namespace != "DAV:") return@mapNotNull null
        val href = entry.child("href")?.text?.trim() ?: return@mapNotNull null
        val url = folder.resolve(href) ?: return@mapNotNull null
        if (url.scheme != folder.scheme || url.host != folder.host || url.port != folder.port ||
            url.query != null || url.fragment != null || url.pathSegments.dropLast(1) != parent
        ) return@mapNotNull null
        val name = url.pathSegments.last()
        if (!isRemoteBackupName(name)) return@mapNotNull null
        val properties = entry.children.filter { it.name == "propstat" && it.namespace == "DAV:" }
            .mapNotNull { propstat ->
                val status = propstat.child("status")?.text?.trim()?.split(Regex("\\s+"))
                    ?.getOrNull(1)?.toIntOrNull()
                if (status != null && status in 200..299) propstat.child("prop") else null
            }
        if (properties.any { it.child("resourcetype")?.child("collection") != null }) {
            return@mapNotNull null
        }
        val size = properties.firstNotNullOfOrNull {
            it.child("getcontentlength")?.text?.trim()?.toLongOrNull()
        } ?: return@mapNotNull null
        if (size > 0) RemoteBackup(name, size) else null
    }
}
