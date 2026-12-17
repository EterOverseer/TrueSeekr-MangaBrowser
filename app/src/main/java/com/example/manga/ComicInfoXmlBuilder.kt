package com.example.manga

import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

data class ComicInfoMetadata(
    val series: String,
    val number: String,
    val title: String = "",
    val tags: String = "",
    val genre: String = "",
    val seriesGroup: String = "",
    val rightToLeft: Boolean = true,
    val languageIso: String = "th",
    val web: String = "",
    val volume: String = "",
    val writer: String = "",
    val summary: String = "",
    val pageCount: Int = 0,
)

object ComicInfoXmlBuilder {

    fun buildXml(meta: ComicInfoMetadata): String {
        val docFactory = DocumentBuilderFactory.newInstance()
        val docBuilder = docFactory.newDocumentBuilder()
        val doc = docBuilder.newDocument()

        val root = doc.createElement("ComicInfo")
        doc.appendChild(root)

        fun appendIfNotBlank(tagName: String, value: String) {
            val trimmed = value.trim()
            if (trimmed.isNotEmpty()) {
                val el = doc.createElement(tagName)
                el.appendChild(doc.createTextNode(trimmed))
                root.appendChild(el)
            }
        }

        appendIfNotBlank("Title", meta.title)
        appendIfNotBlank("Series", meta.series)
        appendIfNotBlank("Number", meta.number)
        appendIfNotBlank("Volume", meta.volume)
        appendIfNotBlank("Summary", meta.summary)
        appendIfNotBlank("Writer", meta.writer)
        appendIfNotBlank("Genre", MangaMetadataUtils.normalizeCommaSeparated(meta.genre))
        appendIfNotBlank("Tags", MangaMetadataUtils.normalizeCommaSeparated(meta.tags))
        appendIfNotBlank(
            "SeriesGroup",
            MangaMetadataUtils.normalizeCommaSeparated(meta.seriesGroup),
        )
        appendIfNotBlank("Web", meta.web)
        appendIfNotBlank("LanguageISO", meta.languageIso)
        if (meta.pageCount > 0) {
            appendIfNotBlank("PageCount", meta.pageCount.toString())
        }
        appendIfNotBlank(
            "Manga",
            if (meta.rightToLeft) "YesAndRightToLeft" else "Yes",
        )

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    fun buildQuickConverterXml(
        series: String,
        number: String?,
        pageCount: Int,
        title: String? = null,
    ): String {
        val docFactory = DocumentBuilderFactory.newInstance()
        val docBuilder = docFactory.newDocumentBuilder()
        val doc = docBuilder.newDocument()

        val root = doc.createElement("ComicInfo")
        doc.appendChild(root)

        fun appendIfNotBlank(tagName: String, value: String?) {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isNotEmpty()) {
                val el = doc.createElement(tagName)
                el.appendChild(doc.createTextNode(trimmed))
                root.appendChild(el)
            }
        }

        appendIfNotBlank("Title", title)
        appendIfNotBlank("Series", series)
        appendIfNotBlank("Number", number)
        if (pageCount > 0) {
            appendIfNotBlank("PageCount", pageCount.toString())
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val writer = StringWriter()
        transformer.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    fun parseXml(xmlBytes: ByteArray): ComicInfoMetadata? {
        if (xmlBytes.isEmpty()) return null
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                trySetFeature("http://xml.org/sax/features/external-general-entities", false)
                trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
                isExpandEntityReferences = false
            }
            val doc = factory.newDocumentBuilder().parse(xmlBytes.inputStream())
            val root = doc.documentElement ?: return null
            if (!root.nodeName.equals("ComicInfo", ignoreCase = true)) return null

            fun childText(tagName: String): String {
                val nodes = root.getElementsByTagName(tagName)
                if (nodes.length <= 0) return ""
                return nodes.item(0)?.textContent?.trim().orEmpty()
            }

            val mangaTag = childText("Manga")
            val rtl = when {
                mangaTag.equals("YesAndRightToLeft", ignoreCase = true) -> true
                mangaTag.equals("Yes", ignoreCase = true) -> false
                mangaTag.equals("No", ignoreCase = true) -> false
                else -> true
            }

            ComicInfoMetadata(
                series = childText("Series"),
                number = childText("Number"),
                title = childText("Title"),
                tags = childText("Tags"),
                genre = childText("Genre"),
                seriesGroup = childText("SeriesGroup"),
                rightToLeft = rtl,
                languageIso = childText("LanguageISO").ifBlank { "th" },
                web = childText("Web"),
                volume = childText("Volume"),
                writer = childText("Writer"),
                summary = childText("Summary"),
                pageCount = childText("PageCount").toIntOrNull() ?: 0,
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun DocumentBuilderFactory.trySetFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Some Android XML parsers don't implement every Xerces feature
        }
    }
}
