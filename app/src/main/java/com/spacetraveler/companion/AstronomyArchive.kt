package com.spacetraveler.companion

import java.io.File
import java.net.URL
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Read only the publisher's public page metadata. Never run HTML or follow off-site links. */
class AstronomyArchive(private val folder: File, private val fetch: (String) -> String = ::download) {
    data class Entry(val time: Long, val description: String, val source: String)

    private fun file(card: AstronomyCard): File {
        val key = MessageDigest.getInstance("SHA-256").digest((card.url + "|" + card.domestic + "|" + card.keyword).toByteArray())
        return File(folder, key.joinToString("") { "%02x".format(it) } + ".txt")
    }

    fun cached(card: AstronomyCard): Entry? = runCatching {
        val lines = file(card).readLines()
        require(lines.size == 3 && lines[1] in listOf(card.url, card.domestic) && lines[2].isNotBlank())
        Entry(lines[0].toLong(), lines[2], lines[1])
    }.getOrNull()

    fun update(card: AstronomyCard): Entry {
        val entry = try {
            val text = extract(fetch(card.url))
            Entry(System.currentTimeMillis(), text, card.url)
        } catch (primary: Exception) {
            if (primary is java.util.concurrent.CancellationException) throw primary
            try {
                val text = extractChinese(fetch(card.domestic), card.keyword)
                Entry(System.currentTimeMillis(), text, card.domestic)
            } catch (secondary: Exception) {
                secondary.addSuppressed(primary)
                throw secondary
            }
        }
        folder.mkdirs()
        val tmp = File.createTempFile("astro", ".tmp", folder)
        try {
            tmp.writeText("${entry.time}\n${entry.source}\n${entry.description}")
            Files.move(tmp.toPath(), file(card).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
        return entry
    }

    companion object {
        private fun download(source: String): String {
            var url = URL(source)
            val host = url.host
            require(host in setOf("science.nasa.gov", "www.bjp.org.cn", "nao.cas.cn"))
            repeat(4) {
                require(url.protocol == "https" && url.host == host && url.port == -1 && url.userInfo == null)
                val http = url.openConnection() as HttpURLConnection
                try {
                    http.instanceFollowRedirects = false
                    http.connectTimeout = 5000
                    http.readTimeout = 7000
                    http.setRequestProperty("Accept", "text/html")
                    when (http.responseCode) {
                        301, 302, 303, 307, 308 -> url = URL(url, checkNotNull(http.getHeaderField("Location")))
                        200 -> {
                            require(http.contentType.orEmpty().startsWith("text/html"))
                            return http.inputStream.bufferedReader().use { reader ->
                                val result = StringBuilder()
                                val buf = CharArray(4096)
                                while (result.length < 196608) {
                                    val n = reader.read(buf)
                                    if (n < 0) break
                                    result.append(buf, 0, n)
                                    if (host == "science.nasa.gov" && result.contains("</head>", true)) break
                                }
                                result.toString()
                            }
                        }
                        else -> error("NASA HTTP ${http.responseCode}")
                    }
                } finally {
                    http.disconnect()
                }
            }
            error("Too many redirects")
        }

        private val paragraph = Regex("""(?is)<p\b[^>]*>(.*?)</p>""")
        private val markup = Regex("""<[^>]*>|&nbsp;|\s+""")

        fun extractChinese(html: String, keyword: String): String {
            val candidates = paragraph.findAll(html)
                .map { markup.replace(it.groupValues[1], "") }
                .flatMap { it.splitToSequence('。', '！', '？') }
                .filter { it.length >= 12 && keyword in it }
            val line = candidates.minByOrNull { it.indexOf(keyword) + it.length / 8 }
                ?: error("未匹配到国内主题资料")
            val start = (line.indexOf(keyword) - 28).coerceAtLeast(0)
            val end = minOf(line.length, start + 90)
            return (if (start > 0) "…" else "") + line.substring(start, end) +
                (if (end == line.length) "。" else "…")
        }

        private val tags = Regex("""<meta\s[^>]{1,4096}>""", RegexOption.IGNORE_CASE)
        private val attrs = Regex("""(name|property|content)\s*=\s*(["'])(.*?)\2""", RegexOption.IGNORE_CASE)
        fun extract(html: String): String {
            for (tag in tags.findAll(html)) {
                val fields = attrs.findAll(tag.value).associate { it.groupValues[1].lowercase() to it.groupValues[3] }
                if (fields["name"] != "description" && fields["property"] != "og:description") continue
                val text = fields["content"]?.replace(Regex("""\s+"""), " ")?.trim() ?: continue
                if (text.length in 32..1600 && !text.contains('<')) return text
            }
            error("Missing NASA summary")
        }
    }
}
