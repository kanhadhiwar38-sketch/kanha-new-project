/*
 * Zangetsu
 * Copyright (C) 2026 Krishna Vishwakarma (https://github.com/Spyou)
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License version 3.0 (GPL-3.0) as published
 * by the Free Software Foundation. See the LICENSE file for the full text.
 *
 * Migrated 1:1 from: lib/core/export/epub_writer.dart
 * Source repo: https://github.com/animemovie781-cloud/Zangetsu.git
 * Source commit: 05e4d466feaeaca80f1d2865228585c256d6f1b2
 */
package com.example.core.export

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.truncate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One chapter to place in the EPUB, in reading order. */
data class EpubChapter(
    val title: String,
    val html: String,
    /** Absolute paths of images this chapter references, by the `src` used. */
    val images: Map<String, String> = emptyMap(),
)

/**
 * Packs downloaded novel chapters into a standard EPUB3 + EPUB2 (`toc.ncx`)
 * archive with valid XHTML chapters and uncompressed leading `mimetype`.
 */
object EpubWriter {
    private const val MIMETYPE = "application/epub+zip"

    private val CONTAINER_XML = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles>
            <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
          </rootfiles>
        </container>
    """.trimIndent()

    private val VOID_ELEMENTS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr",
    )

    private val BLOCK_OR_VOID_TAG_REGEX = Regex(
        """<!--[\s\S]*?-->|<([!/]?[A-Za-z][A-Za-z0-9:-]*)((?:\s+[^\s=/>]+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+))?)*)\s*(/?)>""",
    )

    private val ATTR_REGEX = Regex(
        """([^\s=/>]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?""",
    )

    private val ENTITY_REGEX = Regex("""&(#x?[0-9a-fA-F]+|[a-zA-Z]+);""")

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to "\u00A0",
        "mdash" to "\u2014",
        "ndash" to "\u2013",
        "hellip" to "\u2026",
        "lsquo" to "\u2018",
        "rsquo" to "\u2019",
        "ldquo" to "\u201C",
        "rdquo" to "\u201D",
    )

    /**
     * Title to display for a chapter given [includeNumber]. Only prepends
     * `Chapter N:` when the title isn't already numbered.
     */
    fun chapterTitle(title: String, number: Double?, includeNumber: Boolean): String {
        if (!includeNumber || number == null) return title
        val n = if (truncate(number) == number) number.toInt().toString() else number.toString()
        val already = Regex(
            """^(chapter|chap|ch|episode|ep|#)?[\s.:#\-]*${Regex.escape(n)}(\D|$)""",
            RegexOption.IGNORE_CASE,
        )
        if (already.containsMatchIn(title.trimStart())) return title
        return "Chapter $n: $title"
    }

    /** Writes an EPUB archive to [outPath] and returns the created [File]. */
    suspend fun write(
        outPath: String,
        title: String,
        author: String? = null,
        coverPath: String? = null,
        chapters: List<EpubChapter>,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): File = withContext(Dispatchers.IO) {
        val built = ArrayList<ChapterBuild>(chapters.size)
        for (i in chapters.indices) {
            built.add(buildChapter(chapters[i], i))
            onProgress?.invoke(i + 1, chapters.size)
        }
        val cover = buildCover(coverPath)
        val uuid = uuidV4()
        val modified = isoNow()

        val outFile = File(outPath)
        outFile.parentFile?.mkdirs()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zip ->
            // `mimetype` MUST be the first entry, uncompressed (`STORED`).
            val mimeBytes = MIMETYPE.toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimeBytes) }
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                this.crc = crc.value
            }
            zip.putNextEntry(mimeEntry)
            zip.write(mimeBytes)
            zip.closeEntry()

            writeTextEntry(zip, "META-INF/container.xml", CONTAINER_XML)
            writeTextEntry(
                zip,
                "OEBPS/content.opf",
                buildOpf(uuid, title, author, modified, built, cover),
            )
            writeTextEntry(zip, "OEBPS/nav.xhtml", buildNav(title, built))
            writeTextEntry(zip, "OEBPS/toc.ncx", buildNcx(uuid, title, built))

            for (c in built) {
                writeTextEntry(zip, "OEBPS/${c.href}", c.xhtml)
            }
            for (c in built) {
                for (img in c.images) {
                    writeBytesEntry(zip, "OEBPS/${img.href}", img.bytes)
                }
            }
            if (cover != null) {
                writeBytesEntry(zip, "OEBPS/${cover.href}", cover.bytes)
            }
        }
        outFile
    }

    private fun writeTextEntry(zip: ZipOutputStream, name: String, content: String) {
        writeBytesEntry(zip, name, content.toByteArray(Charsets.UTF_8))
    }

    private fun writeBytesEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun buildChapter(chapter: EpubChapter, index: Int): ChapterBuild {
        val id = "ch${(index + 1).toString().padStart(3, '0')}"
        val hrefBySrc = LinkedHashMap<String, String>()
        val images = ArrayList<ImageFile>()
        var n = 0
        for ((src, path) in chapter.images) {
            val file = File(path)
            if (!file.exists()) continue
            val ext = extOf(path)
            val href = "images/${id}_$n$ext"
            hrefBySrc[src] = href
            images.add(
                ImageFile(
                    id = "${id}_img$n",
                    href = href,
                    bytes = file.readBytes(),
                    mediaType = imageMediaType(ext),
                ),
            )
            n++
        }

        val sanitizedBody = htmlToXhtmlBody(chapter.html, hrefBySrc)
        val xhtml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("<!DOCTYPE html>")
            append("""<html xmlns="http://www.w3.org/1999/xhtml"><head><meta charset="utf-8"/>""")
            append("<title>").append(escapeText(chapter.title)).append("</title>")
            append("</head><body>").append(sanitizedBody).append("</body></html>")
        }
        return ChapterBuild(
            id = id,
            href = "$id.xhtml",
            title = chapter.title,
            xhtml = xhtml,
            images = images,
        )
    }

    private fun buildCover(coverPath: String?): ImageFile? {
        if (coverPath == null) return null
        val file = File(coverPath)
        if (!file.exists()) return null
        val ext = extOf(coverPath)
        return ImageFile(
            id = "cover-img",
            href = "images/cover$ext",
            bytes = file.readBytes(),
            mediaType = imageMediaType(ext),
        )
    }

    /**
     * Lenient HTML-to-XHTML serializer matching upstream DOM sanitization:
     * drops `<script>`/`<style>` blocks and comments, removes `on*` attrs,
     * drops `<img>` without resolved [hrefBySrc], self-closes void tags, and
     * balances unclosed tags so strict EPUB readers never reject malformed HTML.
     */
    internal fun htmlToXhtmlBody(html: String, hrefBySrc: Map<String, String>): String {
        val out = StringBuilder()
        val openStack = ArrayDeque<String>()
        var cursor = 0
        var skippingTag: String? = null

        for (match in BLOCK_OR_VOID_TAG_REGEX.findAll(html)) {
            if (skippingTag == null && match.range.first > cursor) {
                val rawText = html.substring(cursor, match.range.first)
                out.append(escapeText(decodeHtmlEntities(rawText)))
            }
            cursor = match.range.last + 1

            val rawToken = match.value
            if (rawToken.startsWith("<!--")) continue
            val tagToken = match.groupValues[1]
            if (tagToken.startsWith("!")) continue

            val isClosing = tagToken.startsWith("/")
            val tagName = (if (isClosing) tagToken.substring(1) else tagToken).lowercase(Locale.US)

            if (skippingTag != null) {
                if (isClosing && tagName == skippingTag) {
                    skippingTag = null
                }
                continue
            }

            if (tagName == "html" || tagName == "head" || tagName == "body") continue

            if (!isClosing && (tagName == "script" || tagName == "style")) {
                if (match.groupValues[3] != "/") {
                    skippingTag = tagName
                }
                continue
            }

            if (isClosing) {
                if (tagName in VOID_ELEMENTS) continue
                val idx = openStack.indexOfLast { it == tagName }
                if (idx >= 0) {
                    while (openStack.size > idx) {
                        val closed = openStack.removeLast()
                        out.append("</").append(closed).append('>')
                    }
                }
                continue
            }

            val attrsRaw = match.groupValues[2]
            val attrs = parseAttributes(attrsRaw)

            if (tagName == "img") {
                val src = attrs["src"] ?: continue
                val href = hrefBySrc[src] ?: continue
                out.append("<img")
                writeAttrs(out, attrs, skip = setOf("src"))
                out.append(""" src="${escapeAttr(href)}"/>""")
                continue
            }

            out.append('<').append(tagName)
            writeAttrs(out, attrs)
            if (tagName in VOID_ELEMENTS || match.groupValues[3] == "/") {
                out.append("/>")
            } else {
                out.append('>')
                openStack.addLast(tagName)
            }
        }

        if (skippingTag == null && cursor < html.length) {
            out.append(escapeText(decodeHtmlEntities(html.substring(cursor))))
        }
        while (openStack.isNotEmpty()) {
            out.append("</").append(openStack.removeLast()).append('>')
        }
        return out.toString()
    }

    private fun parseAttributes(raw: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        if (raw.isBlank()) return map
        for (m in ATTR_REGEX.findAll(raw)) {
            val name = m.groupValues[1].lowercase(Locale.US)
            if (name.startsWith("on")) continue
            val value = m.groupValues[2].ifEmpty {
                m.groupValues[3].ifEmpty { m.groupValues[4] }
            }
            map[name] = decodeHtmlEntities(value)
        }
        return map
    }

    private fun writeAttrs(
        out: StringBuilder,
        attrs: Map<String, String>,
        skip: Set<String> = emptySet(),
    ) {
        for ((name, value) in attrs) {
            if (name.startsWith("on") || name in skip) continue
            out.append(' ').append(name).append("=\"").append(escapeAttr(value)).append('"')
        }
    }

    private fun decodeHtmlEntities(text: String): String {
        if ('&' !in text) return text
        return ENTITY_REGEX.replace(text) { m ->
            val entity = m.groupValues[1]
            if (entity.startsWith("#x", ignoreCase = true)) {
                val cp = entity.substring(2).toIntOrNull(16)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp))
                else m.value
            } else if (entity.startsWith("#")) {
                val cp = entity.substring(1).toIntOrNull()
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp))
                else m.value
            } else {
                NAMED_ENTITIES[entity.lowercase(Locale.US)] ?: m.value
            }
        }
    }

    private fun escapeText(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun escapeAttr(s: String): String =
        escapeText(s).replace("\"", "&quot;")

    private fun buildOpf(
        uuid: String,
        title: String,
        author: String?,
        modified: String,
        chapters: List<ChapterBuild>,
        cover: ImageFile?,
    ): String {
        val manifest = StringBuilder()
            .appendLine(
                """    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""",
            )
            .appendLine(
                """    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""",
            )
        for (c in chapters) {
            manifest.appendLine(
                """    <item id="${c.id}" href="${c.href}" media-type="application/xhtml+xml"/>""",
            )
        }
        for (c in chapters) {
            for (img in c.images) {
                manifest.appendLine(
                    """    <item id="${img.id}" href="${img.href}" media-type="${img.mediaType}"/>""",
                )
            }
        }
        if (cover != null) {
            manifest.appendLine(
                """    <item id="${cover.id}" href="${cover.href}" media-type="${cover.mediaType}" properties="cover-image"/>""",
            )
        }

        val spine = StringBuilder()
        for (c in chapters) {
            spine.appendLine("""    <itemref idref="${c.id}"/>""")
        }

        val creatorLine = if (author != null) {
            "    <dc:creator>${escapeText(author)}</dc:creator>\n"
        } else {
            ""
        }
        val coverMeta = if (cover != null) {
            """    <meta name="cover" content="${cover.id}"/>""" + "\n"
        } else {
            ""
        }

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="BookId">""")
            appendLine("""  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">""")
            appendLine("""    <dc:identifier id="BookId">urn:uuid:$uuid</dc:identifier>""")
            appendLine("""    <dc:title>${escapeText(title)}</dc:title>""")
            appendLine("""    <dc:language>en</dc:language>""")
            if (creatorLine.isNotEmpty()) append(creatorLine)
            appendLine("""    <meta property="dcterms:modified">$modified</meta>""")
            if (coverMeta.isNotEmpty()) append(coverMeta)
            appendLine("""  </metadata>""")
            appendLine("""  <manifest>""")
            append(manifest)
            appendLine("""  </manifest>""")
            appendLine("""  <spine toc="ncx">""")
            append(spine)
            appendLine("""  </spine>""")
            append("""</package>""")
        }
    }

    private fun buildNav(title: String, chapters: List<ChapterBuild>): String {
        val items = StringBuilder()
        for (c in chapters) {
            items.appendLine("""      <li><a href="${c.href}">${escapeText(c.title)}</a></li>""")
        }
        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<!DOCTYPE html>""")
            appendLine("""<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">""")
            appendLine("""<head><meta charset="utf-8"/><title>${escapeText(title)}</title></head>""")
            appendLine("""<body>""")
            appendLine("""  <nav epub:type="toc" id="toc">""")
            appendLine("""    <h1>${escapeText(title)}</h1>""")
            appendLine("""    <ol>""")
            append(items)
            appendLine("""    </ol>""")
            appendLine("""  </nav>""")
            appendLine("""</body>""")
            append("""</html>""")
        }
    }

    private fun buildNcx(uuid: String, title: String, chapters: List<ChapterBuild>): String {
        val navPoints = StringBuilder()
        for (i in chapters.indices) {
            val c = chapters[i]
            navPoints.appendLine("""    <navPoint id="navPoint-${i + 1}" playOrder="${i + 1}">""")
            navPoints.appendLine("""      <navLabel><text>${escapeText(c.title)}</text></navLabel>""")
            navPoints.appendLine("""      <content src="${c.href}"/>""")
            navPoints.appendLine("""    </navPoint>""")
        }
        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<ncx xmlns="http://www.daisy.org/2005/ncx/" version="2005-1">""")
            appendLine("""  <head>""")
            appendLine("""    <meta name="dtb:uid" content="urn:uuid:$uuid"/>""")
            appendLine("""    <meta name="dtb:depth" content="1"/>""")
            appendLine("""    <meta name="dtb:totalPageCount" content="0"/>""")
            appendLine("""    <meta name="dtb:maxPageNumber" content="0"/>""")
            appendLine("""  </head>""")
            appendLine("""  <docTitle><text>${escapeText(title)}</text></docTitle>""")
            appendLine("""  <navMap>""")
            append(navPoints)
            appendLine("""  </navMap>""")
            append("""</ncx>""")
        }
    }

    private fun extOf(path: String): String {
        val dot = path.lastIndexOf('.')
        val slash = path.lastIndexOf('/')
        return if (dot > slash) path.substring(dot).lowercase(Locale.US) else ".jpg"
    }

    private fun imageMediaType(ext: String): String = when (ext) {
        ".png" -> "image/png"
        ".gif" -> "image/gif"
        ".webp" -> "image/webp"
        ".svg" -> "image/svg+xml"
        ".bmp" -> "image/bmp"
        else -> "image/jpeg"
    }

    private fun isoNow(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun uuidV4(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20, 32)}"
    }

    private class ChapterBuild(
        val id: String,
        val href: String,
        val title: String,
        val xhtml: String,
        val images: List<ImageFile>,
    )

    private class ImageFile(
        val id: String,
        val href: String,
        val bytes: ByteArray,
        val mediaType: String,
    )
}
