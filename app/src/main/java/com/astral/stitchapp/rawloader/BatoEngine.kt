package com.astral.stitchapp.rawloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import com.astral.stitchapp.SmartStitcher
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class QueueItem(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String,
    val status: String = "pending",
    val progress: Double = 0.0,
    val addedAt: Long = System.currentTimeMillis(),
    val type: String = "ridi",
    val cookie: String = "",
    val preScrapedImages: List<String> = emptyList(),
    val retryCount: Int = 0
) {
    fun toJsonObject(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("url", url)
            put("title", title)
            put("status", status)
            put("progress", progress)
            put("added_at", addedAt)
            put("type", type)
            put("cookie", cookie)
            put("pre_scraped_images", JSONArray(preScrapedImages))
            put("retry_count", retryCount)
        }
    }

    companion object {
        fun fromJsonObject(json: JSONObject): QueueItem {
            val scraped = mutableListOf<String>()
            val arr = json.optJSONArray("pre_scraped_images")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    scraped.add(arr.getString(i))
                }
            }
            return QueueItem(
                id = json.optString("id", UUID.randomUUID().toString()),
                url = json.optString("url", ""),
                title = json.optString("title", ""),
                status = json.optString("status", "pending"),
                progress = json.optDouble("progress", 0.0),
                addedAt = json.optLong("added_at", System.currentTimeMillis()),
                type = json.optString("type", "ridi"),
                cookie = json.optString("cookie", ""),
                preScrapedImages = scraped,
                retryCount = json.optInt("retry_count", 0)
            )
        }
    }
}

object BatoEngine {
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"
    private val queueMutex = Mutex()

    private fun sanitizeFilename(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    }

    private fun getQueueFile(cacheDir: File): File {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val file = File(cacheDir, "queue.json")
        if (!file.exists()) {
            file.writeText("[]")
        }
        return file
    }

    private fun loadQueue(cacheDir: File): MutableList<QueueItem> {
        val file = getQueueFile(cacheDir)
        val list = mutableListOf<QueueItem>()
        try {
            val content = file.readText()
            val arr = JSONArray(content)
            for (i in 0 until arr.length()) {
                list.add(QueueItem.fromJsonObject(arr.getJSONObject(i)))
            }
        } catch (_: Exception) {}
        return list
    }

    private fun saveQueue(cacheDir: File, queue: List<QueueItem>) {
        val file = getQueueFile(cacheDir)
        val arr = JSONArray()
        queue.forEach { arr.put(it.toJsonObject()) }
        file.writeText(arr.toString(2))
    }

    suspend fun getQueueJson(cacheDir: File): String = queueMutex.withLock {
        val list = loadQueue(cacheDir)
        val arr = JSONArray()
        list.forEach { arr.put(it.toJsonObject()) }
        arr.toString()
    }

    suspend fun addUrl(cacheDir: File, url: String, sourceType: String = "ridi", cookie: String = ""): JSONObject = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        var added = 0

        try {
            if (sourceType == "ridi") {
                val bookId = getRidiBookId(url)
                if (bookId.isEmpty()) {
                    return JSONObject().apply { put("error", "Invalid Ridi URL (No Book ID found)") }
                }
                var title = "Ridi Book $bookId"
                try {
                    val html = fetchHtml(url, cookie)
                    val extracted = extractTitleFromHtml(html)
                    if (extracted.isNotBlank()) title = extracted
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                val existingRidi = queue.filter { it.url == url }
                existingRidi.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = title, type = "ridi", cookie = cookie))
                    added = 1
                }
            } else if (sourceType == "naver") {
                val info = getNaverChapterInfo(url)
                val title = info.optString("title", "Naver Chapter")
                val existingNaver = queue.filter { it.url == url }
                existingNaver.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = title, type = "naver"))
                    added = 1
                }
            } else if (sourceType == "webtoons") {
                val existingWebtoons = queue.filter { it.url == url }
                existingWebtoons.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = "Webtoons Chapter", type = "webtoons", cookie = cookie))
                    added = 1
                }
            } else if (sourceType == "kakaopage") {
                val existingKakao = queue.filter { it.url == url }
                existingKakao.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = "KakaoPage Chapter", type = "kakaopage", cookie = cookie))
                    added = 1
                }
            } else if (sourceType == "bilibili") {
                val existingBilibili = queue.filter { it.url == url }
                existingBilibili.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = "Bilibili Chapter", type = "bilibili", cookie = cookie))
                    added = 1
                }
            } else if (sourceType == "kuaikan") {
                val existingKuaikan = queue.filter { it.url == url }
                existingKuaikan.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = "KuaikanManhua Chapter", type = "kuaikan", cookie = cookie))
                    added = 1
                }
            } else if (sourceType == "tappytoon") {
                val existingTappy = queue.filter { it.url == url }
                existingTappy.forEach { oldItem ->
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.remove(oldItem)
                    }
                }
                if (queue.none { it.url == url }) {
                    queue.add(QueueItem(url = url, title = "TappyToon Chapter", type = "tappytoon", cookie = cookie))
                    added = 1
                }
            }

            if (added > 0) {
                saveQueue(cacheDir, queue)
            }
        } catch (e: Exception) {
            return JSONObject().apply { put("error", e.message ?: "Error adding URL") }
        }

        return JSONObject().apply { put("added", added) }
    }

    suspend fun addWebtoonsChapters(cacheDir: File, chapters: List<WebtoonsChapter>, seriesTitle: String, cookie: String = ""): Int = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        var addedCount = 0
        val sanitizedSeries = sanitizeFilename(seriesTitle)

        chapters.forEach { ch ->
            val chTitle = "$sanitizedSeries - Episode ${ch.number}"
            val urlWithFlag = if (ch.isAdRequired && !ch.isPurchased) "${ch.url}#ad_required=true" else ch.url

            val existing = queue.filter { it.url == urlWithFlag || (it.title == chTitle && it.type == "webtoons") }
            existing.forEach { oldItem ->
                if (oldItem.status == "done" || oldItem.status == "failed") {
                    val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                    if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                    queue.remove(oldItem)
                }
            }

            if (queue.none { it.url == urlWithFlag }) {
                queue.add(QueueItem(url = urlWithFlag, title = chTitle, type = "webtoons", cookie = cookie))
                addedCount++
            }
        }

        if (addedCount > 0) {
            saveQueue(cacheDir, queue)
        }
        return@withLock addedCount
    }

    suspend fun addBilibiliChapters(cacheDir: File, chapters: List<BilibiliChapter>, seriesTitle: String, cookie: String = ""): Int = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        var addedCount = 0
        val sanitizedSeries = sanitizeFilename(seriesTitle)

        chapters.forEach { ch ->
            val chNumStr = if (ch.number % 1.0f == 0.0f) ch.number.toInt().toString() else ch.number.toString()
            val chTitle = "$sanitizedSeries - Chapter $chNumStr${if (ch.title.isNotBlank()) " - ${ch.title}" else ""}"
            val chUrl = "https://manga.bilibili.com/detail/mc${ch.comicId}#ep_id=${ch.id}&comic_id=${ch.comicId}"

            val existing = queue.filter { it.url == chUrl || (it.title == chTitle && it.type == "bilibili") }
            existing.forEach { oldItem ->
                if (oldItem.status == "done" || oldItem.status == "failed") {
                    val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                    if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                    queue.remove(oldItem)
                }
            }

            if (queue.none { it.url == chUrl }) {
                queue.add(QueueItem(url = chUrl, title = chTitle, type = "bilibili", cookie = cookie))
                addedCount++
            }
        }

        if (addedCount > 0) {
            saveQueue(cacheDir, queue)
        }
        return@withLock addedCount
    }

    suspend fun addKuaikanChapters(cacheDir: File, chapters: List<KuaikanChapter>, seriesTitle: String, cookie: String = ""): Int = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        var addedCount = 0
        val sanitizedSeries = sanitizeFilename(seriesTitle)

        chapters.forEach { ch ->
            val chTitle = if (ch.title.isNotBlank()) {
                "$sanitizedSeries - ${sanitizeFilename(ch.title)}"
            } else {
                "$sanitizedSeries - ${ch.number}"
            }
            val chUrl = "https://www.kuaikanmanhua.com/web/comic/${ch.id}/#topic_id=${ch.topicId}&comic_id=${ch.id}"

            val existing = queue.filter { it.url == chUrl || (it.title == chTitle && it.type == "kuaikan") }
            existing.forEach { oldItem ->
                if (oldItem.status == "done" || oldItem.status == "failed") {
                    val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                    if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                    queue.remove(oldItem)
                }
            }

            if (queue.none { it.url == chUrl }) {
                queue.add(QueueItem(url = chUrl, title = chTitle, type = "kuaikan", cookie = cookie))
                addedCount++
            }
        }

        if (addedCount > 0) {
            saveQueue(cacheDir, queue)
        }
        return@withLock addedCount
    }

    suspend fun addDirectJob(cacheDir: File, title: String, images: List<String>, cookie: String = "", sourceType: String = "ridi"): JSONObject = queueMutex.withLock {
        val queue = loadQueue(cacheDir)

        val sanitizedTitle = sanitizeFilename(title)
        val existingIndices = queue.indices.filter {
            val qTitle = queue[it].title
            qTitle.equals(title, ignoreCase = true) || sanitizeFilename(qTitle).equals(sanitizedTitle, ignoreCase = true)
        }
        for (i in existingIndices.reversed()) {
            val oldItem = queue[i]
            if (oldItem.status == "done" || oldItem.status == "failed") {
                val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                queue.removeAt(i)
            }
        }

        val jobId = UUID.randomUUID().toString()
        val fakeUrl = "direct://${sanitizeFilename(title)}/${System.currentTimeMillis()}"

        val processedImages = mutableListOf<String>()
        val prescrapedDir = File(cacheDir, "prescraped_cache/$jobId")

        images.forEachIndexed { idx, img ->
            if (img.startsWith("data:")) {
                if (!prescrapedDir.exists()) prescrapedDir.mkdirs()
                val ext = when {
                    img.startsWith("data:image/png") -> ".png"
                    img.startsWith("data:image/webp") -> ".webp"
                    img.startsWith("data:image/jxl") -> ".jxl"
                    else -> ".jpg"
                }
                val filename = String.format(Locale.ROOT, "prescraped_%04d%s", idx + 1, ext)
                val targetFile = File(prescrapedDir, filename)
                try {
                    val base64Data = img.substringAfter("base64,")
                    val bytes = android.util.Base64.decode(base64Data, android.util.Base64.DEFAULT)
                    targetFile.writeBytes(bytes)
                    processedImages.add(targetFile.absolutePath)
                } catch (e: Exception) {
                    e.printStackTrace()
                    processedImages.add(img)
                }
            } else {
                processedImages.add(img)
            }
        }

        queue.add(
            QueueItem(
                id = jobId,
                url = fakeUrl,
                title = title,
                type = sourceType,
                cookie = cookie,
                preScrapedImages = processedImages
            )
        )
        saveQueue(cacheDir, queue)
        return JSONObject().apply { put("added", 1) }
    }

    suspend fun addArchiveChaptersToQueue(
        cacheDir: File,
        archiveFilename: String,
        archiveBytes: ByteArray,
        sourceType: String = "comix"
    ): Int = withContext(Dispatchers.IO) {
        val validImageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "jxl")
        val baseArchiveTitle = archiveFilename
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("\\.(zip|cbz|pdf)$", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { "Comix Chapter" }

        val chapterEntries = linkedMapOf<String, MutableList<Pair<String, ByteArray>>>()

        fun collectZipBytes(zipData: ByteArray, defaultChapterKey: String) {
            try {
                java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zipData)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val rawName = entry.name.replace('\\', '/').trimStart('/')
                            val fileNameOnly = rawName.substringAfterLast('/')
                            val ext = fileNameOnly.substringAfterLast('.', "").lowercase(Locale.ROOT)
                            if (ext == "cbz" || ext == "zip") {
                                val nestedBytes = zis.readBytes()
                                val nestedKey = fileNameOnly.substringBeforeLast('.')
                                collectZipBytes(nestedBytes, nestedKey)
                            } else if (ext in validImageExts && !fileNameOnly.startsWith("cover.", ignoreCase = true)) {
                                val parentPath = if (rawName.contains('/')) rawName.substringBeforeLast('/') else ""
                                val chapterKey = when {
                                    parentPath.isNotBlank() -> parentPath.substringAfterLast('/')
                                    else -> defaultChapterKey
                                }
                                val imgBytes = zis.readBytes()
                                if (imgBytes.isNotEmpty()) {
                                    chapterEntries.getOrPut(chapterKey) { mutableListOf() }
                                        .add(Pair(fileNameOnly, imgBytes))
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        collectZipBytes(archiveBytes, "")
        if (chapterEntries.isEmpty()) return@withContext 0

        val naturalComparator = Comparator<String> { a, b ->
            val chunksA = Regex("(\\d+|\\D+)").findAll(a).map { it.value }.toList()
            val chunksB = Regex("(\\d+|\\D+)").findAll(b).map { it.value }.toList()
            val minLen = minOf(chunksA.size, chunksB.size)
            for (i in 0 until minLen) {
                val ca = chunksA[i]
                val cb = chunksB[i]
                val na = ca.toBigIntegerOrNull()
                val nb = cb.toBigIntegerOrNull()
                val cmp = if (na != null && nb != null) {
                    na.compareTo(nb)
                } else {
                    ca.compareTo(cb, ignoreCase = true)
                }
                if (cmp != 0) return@Comparator cmp
            }
            chunksA.size.compareTo(chunksB.size)
        }

        val sortedChapterKeys = chapterEntries.keys.sortedWith(naturalComparator)
        var addedCount = 0

        queueMutex.withLock {
            val queue = loadQueue(cacheDir)

            for (chapterKey in sortedChapterKeys) {
                val pages = chapterEntries[chapterKey] ?: continue
                if (pages.isEmpty()) continue
                pages.sortWith { p1, p2 -> naturalComparator.compare(p1.first, p2.first) }

                val chapterTitle = if (chapterKey.isBlank() || chapterKey.equals(baseArchiveTitle, ignoreCase = true)) {
                    baseArchiveTitle
                } else if (chapterKey.startsWith(baseArchiveTitle, ignoreCase = true)) {
                    chapterKey
                } else {
                    "$baseArchiveTitle - $chapterKey"
                }

                val sanitizedTitle = sanitizeFilename(chapterTitle)
                val existingIndices = queue.indices.filter {
                    val qTitle = queue[it].title
                    qTitle.equals(chapterTitle, ignoreCase = true) ||
                        sanitizeFilename(qTitle).equals(sanitizedTitle, ignoreCase = true)
                }
                for (i in existingIndices.reversed()) {
                    val oldItem = queue[i]
                    if (oldItem.status == "done" || oldItem.status == "failed") {
                        val oldPrescrapedDir = File(cacheDir, "prescraped_cache/${oldItem.id}")
                        if (oldPrescrapedDir.exists()) oldPrescrapedDir.deleteRecursively()
                        queue.removeAt(i)
                    }
                }

                val jobId = UUID.randomUUID().toString()
                val prescrapedDir = File(cacheDir, "prescraped_cache/$jobId")
                if (!prescrapedDir.exists()) prescrapedDir.mkdirs()

                val savedPaths = mutableListOf<String>()
                pages.forEachIndexed { idx, (origName, bytes) ->
                    val ext = origName.substringAfterLast('.', "jpg").lowercase(Locale.ROOT)
                    val filename = String.format(Locale.ROOT, "prescraped_%04d.%s", idx + 1, ext)
                    val targetFile = File(prescrapedDir, filename)
                    targetFile.writeBytes(bytes)
                    savedPaths.add(targetFile.absolutePath)
                }

                if (savedPaths.isNotEmpty()) {
                    val fakeUrl = "direct://${sanitizedTitle}/${System.currentTimeMillis()}_$addedCount"
                    queue.add(
                        QueueItem(
                            id = jobId,
                            url = fakeUrl,
                            title = chapterTitle,
                            type = sourceType,
                            cookie = "",
                            preScrapedImages = savedPaths
                        )
                    )
                    addedCount++
                }
            }

            if (addedCount > 0) {
                saveQueue(cacheDir, queue)
            }
        }

        addedCount
    }

    suspend fun removeItem(cacheDir: File, itemId: String) = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        queue.removeAll { it.id == itemId }
        val prescrapedDir = File(cacheDir, "prescraped_cache/$itemId")
        if (prescrapedDir.exists()) prescrapedDir.deleteRecursively()
        saveQueue(cacheDir, queue)
    }

    suspend fun retryItem(cacheDir: File, itemId: String) = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        val idx = queue.indexOfFirst { it.id == itemId }
        if (idx != -1) {
            queue[idx] = queue[idx].copy(status = "pending", progress = 0.0)
            saveQueue(cacheDir, queue)
        }
    }

    suspend fun pauseItem(cacheDir: File, itemId: String) = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        val idx = queue.indexOfFirst { it.id == itemId }
        if (idx != -1) {
            queue[idx] = queue[idx].copy(status = "paused")
            saveQueue(cacheDir, queue)
        }
    }

    suspend fun clearCompleted(cacheDir: File) = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        val doneItems = queue.filter { it.status == "done" }
        doneItems.forEach { item ->
            val prescrapedDir = File(cacheDir, "prescraped_cache/${item.id}")
            if (prescrapedDir.exists()) prescrapedDir.deleteRecursively()
        }
        queue.removeAll { it.status == "done" }
        saveQueue(cacheDir, queue)
    }

    private suspend fun getAndLockNextPending(cacheDir: File): QueueItem? = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        val idx = queue.indexOfFirst { it.status == "pending" }
        if (idx != -1) {
            val locked = queue[idx].copy(status = "initializing")
            queue[idx] = locked
            saveQueue(cacheDir, queue)
            return locked
        }
        return null
    }

    private suspend fun updateStatus(cacheDir: File, itemId: String, status: String, progress: Double = 0.0) = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        val idx = queue.indexOfFirst { it.id == itemId }
        if (idx != -1) {
            if (queue[idx].status != "paused" || status == "paused") {
                var updatedItem = queue[idx].copy(status = status, progress = progress)
                if (status == "done" || status == "failed") {
                    updatedItem = updatedItem.copy(preScrapedImages = emptyList())
                    val prescrapedDir = File(cacheDir, "prescraped_cache/$itemId")
                    if (prescrapedDir.exists()) prescrapedDir.deleteRecursively()
                }
                queue[idx] = updatedItem
                saveQueue(cacheDir, queue)
            }
        }
    }

    private suspend fun checkAction(cacheDir: File, itemId: String): String = queueMutex.withLock {
        val queue = loadQueue(cacheDir)
        val item = queue.find { it.id == itemId } ?: return "removed"
        if (item.status == "paused") return "paused"
        return "ok"
    }

    private fun getRidiBookId(url: String): String {
        val matcher = Pattern.compile("/(?:books|webtoon)/(\\d{6,})").matcher(url)
        return if (matcher.find()) matcher.group(1) ?: "" else ""
    }

    private fun extractTitleFromHtml(html: String): String {
        val matcher = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
        if (matcher.find()) {
            var title = matcher.group(1) ?: ""
            title = title.replace(" - Read Free Manga Online", "")
                .replace("Read Free Manga Online", "")
                .replace(" - Ridibooks", "")
                .replace(Regex("\\[.*?\\]$"), "")
                .trim()
            return sanitizeFilename(title)
        }
        return ""
    }

    private fun fetchHtml(urlStr: String, cookie: String = ""): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 30000
            readTimeout = 30000
            setRequestProperty("User-Agent", USER_AGENT)
            if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    fun getNaverChapterInfo(urlStr: String): JSONObject {
        val urlsToTry = mutableListOf(urlStr)
        if (urlStr.contains("comic.naver.com") && !urlStr.contains("m.comic.naver.com")) {
            urlsToTry.add(urlStr.replace("https://comic.naver.com", "https://m.comic.naver.com"))
        } else if (urlStr.contains("m.comic.naver.com")) {
            urlsToTry.add(urlStr.replace("https://m.comic.naver.com", "https://comic.naver.com"))
        }

        for (u in urlsToTry) {
            try {
                val html = fetchHtml(u)
                if (html.isNotBlank()) {
                    var title = ""
                    val ogMatcher = Pattern.compile("<meta property=\"og:title\" content=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (ogMatcher.find()) {
                        title = ogMatcher.group(1) ?: ""
                    } else {
                        val titleMatcher = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
                        if (titleMatcher.find()) {
                            title = titleMatcher.group(1) ?: ""
                        }
                    }
                    if (title.isNotBlank()) {
                        title = title.replace(" - Naver Webtoon", "")
                            .replace(" - 네이버 웹툰", "")
                            .replace(" :: 네이버 웹툰", "")
                            .replace(" : 네이버 웹툰", "")
                            .trim()
                        return JSONObject().apply {
                            put("title", title)
                            put("url", urlStr)
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return JSONObject().apply {
            put("title", "Naver Webtoon Chapter")
            put("url", urlStr)
        }
    }

    fun fetchKakaopageImages(urlStr: String, cookie: String? = null): List<String> {
        val seriesSingleMatch = Pattern.compile("(?<=\\/viewer\\/|\\/content\\/)(\\d+)").matcher(urlStr)
        var productId: String? = null
        if (seriesSingleMatch.find()) {
            productId = seriesSingleMatch.group(1)
        }

        val apiUrl = "https://bff-page.kakao.com/api/gateway/api/v1/viewer/data"
        val conn = URL(apiUrl).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Referer", "https://page.kakao.com/")
        if (!cookie.isNullOrBlank()) {
            conn.setRequestProperty("Cookie", cookie)
        }
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 15000

        val payload = JSONObject().apply {
            if (!productId.isNullOrBlank()) {
                put("productId", productId)
            }
        }

        conn.outputStream.use { os ->
            os.write(payload.toString().toByteArray(Charsets.UTF_8))
        }

        val responseText = conn.inputStream.bufferedReader().use { it.readText() }
        val jsonObj = JSONObject(responseText)

        val viewerData = jsonObj.optJSONObject("dataData")
            ?: jsonObj.optJSONObject("downloadData")
            ?: jsonObj.optJSONObject("data")
            ?: jsonObj

        val itemsArr = viewerData.optJSONArray("files")
            ?: viewerData.optJSONArray("pages")
            ?: viewerData.optJSONArray("imageData")
            ?: jsonObj.optJSONArray("data")
            ?: JSONArray()

        val list = mutableListOf<Pair<Int, String>>()
        for (i in 0 until itemsArr.length()) {
            val itemObj = itemsArr.optJSONObject(i)
            if (itemObj != null) {
                var imgUrl = itemObj.optString("secureUrl", "")
                if (imgUrl.isBlank()) imgUrl = itemObj.optString("url", "")
                if (imgUrl.isBlank()) imgUrl = itemObj.optString("path", "")
                if (imgUrl.isNotBlank()) {
                    if (imgUrl.startsWith("//")) imgUrl = "https:$imgUrl"
                    val sortOrder = itemObj.optInt("sortOrder", itemObj.optInt("pageNo", i))
                    list.add(Pair(sortOrder, imgUrl))
                }
            } else {
                val strUrl = itemsArr.optString(i, "")
                if (strUrl.isNotBlank()) {
                    var finalUrl = strUrl
                    if (finalUrl.startsWith("//")) finalUrl = "https:$finalUrl"
                    list.add(Pair(i, finalUrl))
                }
            }
        }

        return list.sortedBy { it.first }.map { it.second }
    }

    fun getNaverImages(urlStr: String): List<String> {
        val urlsToTry = mutableListOf(urlStr)
        if (urlStr.contains("comic.naver.com") && !urlStr.contains("m.comic.naver.com")) {
            urlsToTry.add(urlStr.replace("https://comic.naver.com", "https://m.comic.naver.com"))
        } else if (urlStr.contains("m.comic.naver.com")) {
            urlsToTry.add(urlStr.replace("https://m.comic.naver.com", "https://comic.naver.com"))
        }

        val pattern = Pattern.compile("(https?://image-comic\\.pstatic\\.net/(?:mobilewebimg|webtoon)/[^\"'\\s]+\\.(?:jpg|png|jpeg))", Pattern.CASE_INSENSITIVE)
        val ignoreKeywords = listOf("thumbnail", "banner", "display_ad", "agerate", "logo", "titledescimage", "bg_")

        for (u in urlsToTry) {
            try {
                val html = fetchHtml(u)
                if (html.isBlank()) continue

                val matcher = pattern.matcher(html)
                val images = mutableListOf<String>()
                val seen = mutableSetOf<String>()

                while (matcher.find()) {
                    val imgUrl = matcher.group(1) ?: continue
                    if (imgUrl in seen) continue
                    if (ignoreKeywords.any { imgUrl.contains(it, ignoreCase = true) }) continue
                    seen.add(imgUrl)
                    images.add(imgUrl)
                }

                if (images.isNotEmpty()) {
                    return images
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        return emptyList()
    }

    private fun downloadImage(
        urlStr: String,
        destDir: File,
        idx: Int,
        cookie: String?,
        referer: String?,
        origin: String? = null,
        context: android.content.Context? = null
    ): File {
        if (File(urlStr).exists()) {
            val srcFile = File(urlStr)
            val ext = if (srcFile.extension.isNotBlank()) ".${srcFile.extension}" else ".jpg"
            val filename = String.format(Locale.ROOT, "img_%04d%s", idx, ext)
            val target = File(destDir, filename)
            if (srcFile.absolutePath != target.absolutePath) {
                srcFile.copyTo(target, overwrite = true)
            }
            return fixImageExtension(target)
        }

        if (urlStr.startsWith("data:")) {
            val ext = when {
                urlStr.startsWith("data:image/png") -> ".png"
                urlStr.startsWith("data:image/webp") -> ".webp"
                urlStr.startsWith("data:image/jxl") -> ".jxl"
                else -> ".jpg"
            }
            val filename = String.format(Locale.ROOT, "img_%04d%s", idx, ext)
            val target = File(destDir, filename)
            if (target.exists() && target.length() > 0) {
                return fixImageExtension(target)
            }
            val base64Data = urlStr.substringAfter("base64,")
            val bytes = android.util.Base64.decode(base64Data, android.util.Base64.DEFAULT)
            target.writeBytes(bytes)
            return fixImageExtension(target)
        }

        val uri = Uri.parse(urlStr)
        val rawCleanUrlStr = uri.buildUpon().fragment(null).build().toString()
        val hostPart = rawCleanUrlStr.substringAfter("://", "").substringBefore("/")
        val cleanUrlStr = if (hostPart.contains("_") && rawCleanUrlStr.startsWith("https://", ignoreCase = true)) {
            "http://" + rawCleanUrlStr.substring(8)
        } else {
            rawCleanUrlStr
        }
        val pathPart = uri.path ?: ""
        val validExts = setOf(".png", ".jpg", ".jpeg", ".jfif", ".webp", ".bmp", ".tiff", ".tif", ".tga", ".avif", ".jxl")
        var ext = if (pathPart.contains(".")) "." + pathPart.substringAfterLast('.').lowercase(Locale.ROOT) else ".jpg"
        if (ext !in validExts) ext = ".jpg"

        val filename = String.format(Locale.ROOT, "img_%04d%s", idx, ext)
        val target = File(destDir, filename)

        if (target.exists() && target.length() > 0) {
            return fixImageExtension(target)
        }

        var lastException: Exception? = null
        var downloadUrl = cleanUrlStr
        for (attempt in 0 until 3) {
            try {
                val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 30000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "image/webp,image/apng,image/*,*/*;q=0.8")
                    if (!referer.isNullOrBlank()) {
                        setRequestProperty("Referer", referer)
                    }
                    if (!origin.isNullOrBlank()) {
                        setRequestProperty("Origin", origin.trimEnd('/'))
                    }

                    if (!cookie.isNullOrBlank()) {
                        val cookieParts = cookie.split(";").map { it.trim() }
                        val normalCookies = mutableListOf<String>()
                        var bearerToken: String? = null
                        var devUuid: String? = null
                        var devSec: String? = null

                        for (part in cookieParts) {
                            when {
                                part.startsWith("Bearer=") || part.startsWith("Authorization=") -> {
                                    bearerToken = part.substringAfter("=")
                                }
                                part.startsWith("X-Device-Uuid=") -> {
                                    devUuid = part.substringAfter("=")
                                }
                                part.startsWith("X-Device-Id-With-Security=") -> {
                                    devSec = part.substringAfter("=")
                                }
                                else -> {
                                    if (part.isNotBlank()) normalCookies.add(part)
                                }
                            }
                        }

                        if (!bearerToken.isNullOrBlank()) {
                            setRequestProperty("Authorization", if (bearerToken.startsWith("Bearer ")) bearerToken else "Bearer $bearerToken")
                        }
                        if (!devUuid.isNullOrBlank()) setRequestProperty("X-Device-Uuid", devUuid)
                        if (!devSec.isNullOrBlank()) setRequestProperty("X-Device-Id-With-Security", devSec)

                        if (normalCookies.isNotEmpty()) {
                            setRequestProperty("Cookie", normalCookies.joinToString("; "))
                        }
                    }
                }

                val responseCode = conn.responseCode
                if (responseCode !in 200..299) {
                    // Kagane reader tokens are bound to one book and expire; renew once and retry.
                    if (origin != null && responseCode in setOf(401, 403, 507) && downloadUrl.contains("/books/page/")) {
                        val chapterId = KaganeSyncManager.parseChapterIdFromPageUrl(downloadUrl)
                        val refreshed = if (chapterId != null) {
                            KaganeSyncManager.refreshAccessToken(context, origin, chapterId, cookie)
                        } else null
                        if (refreshed != null) {
                            downloadUrl = KaganeSyncManager.replaceToken(downloadUrl, refreshed)
                            lastException = Exception("HTTP $responseCode for $downloadUrl (token refreshed)")
                            continue
                        }
                    }
                    throw Exception("HTTP $responseCode for $downloadUrl")
                }

                val rawBytes = conn.inputStream.use { it.readBytes() }
                if (rawBytes.isEmpty()) {
                    throw Exception("Empty image payload for $downloadUrl")
                }
                val kpKey = extractFragmentParam(uri.encodedFragment, "kpKey")
                val isKpEncrypted = extractFragmentParam(uri.encodedFragment, "kpEnc") == "1"
                val bytes = when {
                    cleanUrlStr.contains("cpx=") || urlStr.contains("cpx=") || BilibiliApi.isCpxPayload(rawBytes) -> {
                        BilibiliApi.decryptCpxImage(rawBytes, urlStr)
                    }
                    isKpEncrypted || !kpKey.isNullOrBlank() -> {
                        if (kpKey.isNullOrBlank()) {
                            throw Exception("Missing KakaoPage decryptKey for $downloadUrl")
                        }
                        decryptKakaopageImage(rawBytes, kpKey)
                    }
                    else -> rawBytes
                }
                target.writeBytes(bytes)
                return fixImageExtension(target)
            } catch (e: Exception) {
                lastException = e
            }
        }
        throw lastException ?: Exception("Failed to download image $urlStr")
    }

    private fun extractFragmentParam(fragment: String?, key: String): String? {
        if (fragment.isNullOrBlank()) return null
        for (part in fragment.split("&")) {
            if (part.contains("=")) {
                val k = part.substringBefore("=")
                if (k == key) {
                    val rawVal = part.substringAfter("=")
                    return try { URLDecoder.decode(rawVal, "UTF-8") } catch (_: Exception) { rawVal }
                }
            }
        }
        return null
    }

    private fun base64UrlToBytes(str: String): ByteArray {
        var b64 = str.trim().replace('-', '+').replace('_', '/')
        val pad = (4 - (b64.length % 4)) % 4
        if (pad > 0) b64 += "=".repeat(pad)
        return android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
    }

    private fun decryptKakaopageImage(rawBytes: ByteArray, decryptKey: String): ByteArray {
        if (rawBytes.size <= 28) {
            throw Exception("Encrypted KakaoPage payload too short (${rawBytes.size} bytes)")
        }
        val keyBytes = base64UrlToBytes(decryptKey)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val gcmSpec = GCMParameterSpec(128, rawBytes, 0, 12)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
        return cipher.doFinal(rawBytes, 12, rawBytes.size - 12)
    }

    private fun fixImageExtension(file: File): File {
        if (!file.exists()) return file
        val header = ByteArray(32)
        val read = try {
            file.inputStream().use { ins -> ins.read(header) }
        } catch (_: Exception) { return file }

        val headerStr = if (read >= 0) String(header, 0, read, Charsets.US_ASCII) else ""
        val isWebp = read >= 12 && headerStr.startsWith("RIFF") && headerStr.substring(8, 12) == "WEBP"
        val isPng = read >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        val isJpeg = read >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
        val isGif = read >= 3 && header[0] == 0x47.toByte() && header[1] == 0x49.toByte() && header[2] == 0x46.toByte()
        val isFakeJpg = headerStr.contains("Fake jpg")
        val isAvif = read >= 12 && (headerStr.substring(4, 12) == "ftypavif" || headerStr.substring(4, 12) == "ftypavis")
        val isJxl = (read >= 2 && header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) ||
                (read >= 12 && (headerStr.substring(4, 8) == "JXL " || headerStr.contains("ftypjxl")))
        val isBmp = read >= 2 && header[0] == 0x42.toByte() && header[1] == 0x4D.toByte()

        val ext = file.extension.lowercase(Locale.ROOT)
        val detectedExt = when {
            isJxl -> "jxl"
            isWebp || isFakeJpg -> "webp"
            isAvif -> "avif"
            isPng -> "png"
            isJpeg -> "jpg"
            isGif -> "gif"
            isBmp -> "bmp"
            else -> null
        }

        val isJpegPair = ext in setOf("jpg", "jpeg", "jfif") && detectedExt == "jpg"
        if (detectedExt != null && detectedExt != ext && !isJpegPair) {
            val newFile = File(file.parentFile, file.nameWithoutExtension + "." + detectedExt)
            if (file.renameTo(newFile)) {
                return newFile
            }
        }
        return file
    }

    private fun copyRectPixels(src: Bitmap, srcRect: Rect, dst: Bitmap, dstRect: Rect) {
        val safeSrcLeft = srcRect.left.coerceIn(0, src.width)
        val safeSrcTop = srcRect.top.coerceIn(0, src.height)
        val safeSrcRight = srcRect.right.coerceIn(safeSrcLeft, src.width)
        val safeSrcBottom = srcRect.bottom.coerceIn(safeSrcTop, src.height)

        val safeDstLeft = dstRect.left.coerceIn(0, dst.width)
        val safeDstTop = dstRect.top.coerceIn(0, dst.height)
        val safeDstRight = dstRect.right.coerceIn(safeDstLeft, dst.width)
        val safeDstBottom = dstRect.bottom.coerceIn(safeDstTop, dst.height)

        val srcW = safeSrcRight - safeSrcLeft
        val srcH = safeSrcBottom - safeSrcTop
        val dstW = safeDstRight - safeDstLeft
        val dstH = safeDstBottom - safeDstTop

        val w = minOf(srcW, dstW)
        val h = minOf(srcH, dstH)

        if (w <= 0 || h <= 0) return

        val buffer = IntArray(w * h)
        src.getPixels(buffer, 0, w, safeSrcLeft, safeSrcTop, w, h)
        dst.setPixels(buffer, 0, w, safeDstLeft, safeDstTop, w, h)
    }


    fun unscrambleLezhinImage(path: File, shuffleKey: String) {
        try {
            val bitmap = BitmapFactory.decodeFile(path.absolutePath) ?: return
            val w = bitmap.width
            val h = bitmap.height
            val G = 5
            val total = G * G
            var seed = shuffleKey.toLongOrNull() ?: 0L

            fun randVal(maxVal: Int): Int {
                seed = seed xor (seed ushr 12)
                seed = seed xor (seed shl 25)
                seed = seed xor (seed ushr 27)
                val res = (seed ushr 32) % maxVal
                return res.toInt()
            }

            val arr = IntArray(total) { it }
            for (i in 0 until total) {
                val r = randVal(total)
                val tmp = arr[i]
                arr[i] = arr[r]
                arr[r] = tmp
            }

            val tw = w / G
            val th = h / G

            fun getArea(idx: Int): Rect? {
                if (idx < total) return Rect((idx % G) * tw, (idx / G) * th, (idx % G) * tw + tw, (idx / G) * th + th)
                if (idx == total) {
                    if (w % G == 0) return null
                    return Rect(w - w % G, 0, w, h)
                }
                if (idx == total + 1) {
                    if (h % G == 0) return null
                    return Rect(0, h - h % G, w - w % G, h)
                }
                return null
            }

            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)

            for ((k, v) in arr.withIndex()) {
                val dstArea = getArea(k)
                val srcArea = getArea(v)
                if (dstArea != null && srcArea != null) {
                    copyRectPixels(bitmap, srcArea, result, dstArea)
                }
            }

            for (idx in listOf(total, total + 1)) {
                val area = getArea(idx)
                if (area != null) {
                    copyRectPixels(bitmap, area, result, area)
                }
            }

            path.outputStream().use { outs ->
                val ext = path.extension.lowercase(Locale.ROOT)
                if (ext == "png") {
                    result.compress(Bitmap.CompressFormat.PNG, 100, outs)
                } else {
                    result.compress(Bitmap.CompressFormat.JPEG, 100, outs)
                }
            }
            bitmap.recycle()
            result.recycle()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun unscrambleBomtoonImage(path: File, scrambleDataJson: String) {
        try {
            val json = JSONObject(scrambleDataJson)
            val scrambleIndex = json.optJSONArray("scrambleIndex") ?: return

            val mWidth = json.optInt("width", 0)
            val mHeight = json.optInt("height", 0)
            val mDefaultHeight = json.optInt("defaultHeight", 0)

            val bitmap = BitmapFactory.decodeFile(path.absolutePath) ?: return
            val width = if (mWidth > 0) mWidth else bitmap.width
            val height = if (mHeight > 0) mHeight else bitmap.height
            val defaultHeight = if (mDefaultHeight > 0) mDefaultHeight else bitmap.height

            val cols = 4
            val unitWidth = width / cols
            val unitHeight = defaultHeight / cols

            val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

            for (r in 0 until scrambleIndex.length()) {
                val i = scrambleIndex.getInt(r)
                val sx = (r % cols) * unitWidth
                val sy = (r / cols) * unitHeight
                val dx = (i % cols) * unitWidth
                val dy = (i / cols) * unitHeight

                val srcRect = Rect(sx, sy, sx + unitWidth, sy + unitHeight)
                val dstRect = Rect(dx, dy, dx + unitWidth, dy + unitHeight)
                copyRectPixels(bitmap, srcRect, result, dstRect)
            }

            path.outputStream().use { outs ->
                val ext = path.extension.lowercase(Locale.ROOT)
                if (ext == "png") {
                    result.compress(Bitmap.CompressFormat.PNG, 100, outs)
                } else {
                    result.compress(Bitmap.CompressFormat.JPEG, 100, outs)
                }
            }
            bitmap.recycle()
            result.recycle()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }


    suspend fun processNextItem(context: Context, stitchParamsJson: String): JSONObject = processNextItem(context.cacheDir, stitchParamsJson, context)

    suspend fun processNextItem(cacheDir: File, stitchParamsJson: String, context: Context? = null): JSONObject = withContext(Dispatchers.IO) {
        val item = getAndLockNextPending(cacheDir)
            ?: return@withContext JSONObject().apply { put("status", "empty") }

        val params = JSONObject(stitchParamsJson)
        val autoRetry = params.optBoolean("autoRetry", true)
        val skipStitching = params.optBoolean("skipStitching", false)
        val itemId = item.id
        val url = item.url
        val sourceType = item.type

        val dlDir = File(cacheDir, "temp_dl/$itemId")
        val outputParent = File(cacheDir, "temp_out/$itemId")
        val titleSafe = sanitizeFilename(item.title)
        val outputDir = File(outputParent, titleSafe)

        try {
            var images = mutableListOf<String>()
            var referer: String? = null

            if (sourceType == "naver") {
                images.addAll(getNaverImages(url))
                referer = "https://comic.naver.com/"
            } else if (sourceType == "webtoons") {
                val cleanUrl = url.substringBefore("#")
                val requiresAd = url.contains("ad_required=true") || item.title.contains("[Ad Watch]", ignoreCase = true)
                if (requiresAd) {
                    updateStatus(cacheDir, itemId, "Simulating Ad View", 0.0)
                    WebtoonsApi.simulateAdView(context, cleanUrl) { prog ->
                        updateStatus(cacheDir, itemId, "Simulating Ad View", prog)
                    }
                }
                images.addAll(WebtoonsApi.scrapeChapterImages(context, cleanUrl))
                referer = "https://www.webtoons.com/"
            } else if (sourceType == "bilibili") {
                images.addAll(BilibiliApi.scrapeChapterImages(context, url, item.cookie))
                referer = "https://manga.bilibili.com/"
            } else if (sourceType == "kuaikan") {
                images.addAll(KuaikanApi.scrapeChapterImages(context, cacheDir, url, item.cookie))
                referer = null
            } else {
                if (item.preScrapedImages.isNotEmpty()) {
                    images.addAll(item.preScrapedImages)
                } else {
                    throw Exception("Source $sourceType requires pre-scraped images (Scrape button)")
                }

                referer = when (sourceType) {
                    "ridi" -> "https://ridibooks.com/"
                    "bomtoon" -> "https://www.bomtoon.com/"
                    "lezhin" -> "https://www.lezhin.com/"
                    "mrblue" -> "https://www.mrblue.com/"
                    "kakaopage" -> "https://page.kakao.com/"
                    "tappytoon" -> "https://www.tappytoon.com/"
                    "mangago" -> "https://www.mangago.me/"
                    "kagane" -> {
                        if (context != null) KaganeSyncManager.setLastBaseUrl(context, item.url)
                        KaganeSyncManager.getLastBaseUrl(context) + "/"
                    }
                    "comix" -> null
                    else -> {
                        if (context != null) {
                            PatchManager.getPatch(context, sourceType)?.baseUrl.takeIf { !it.isNullOrBlank() }
                        } else null
                    }
                }
            }

            if (images.isEmpty()) {
                throw Exception("No images found")
            }

            if (dlDir.exists()) dlDir.deleteRecursively()
            dlDir.mkdirs()
            val total = images.size

            // 1. DOWNLOADING PHASE
            updateStatus(cacheDir, itemId, "downloading", 0.0)
            val localFiles = java.util.Collections.synchronizedList(mutableListOf<Pair<String, File>>())
            val skippedCount = AtomicInteger(0)
            val completedCount = AtomicInteger(0)
            val downloadSemaphore = Semaphore(6)

            coroutineScope {
                val jobs = images.mapIndexed { i, imgUrl ->
                    async(Dispatchers.IO) {
                        val action = checkAction(cacheDir, itemId)
                        if (action == "paused" || action == "removed") return@async action

                        val targetPath = downloadSemaphore.withPermit {
                            val cookieForImg = if (sourceType == "kuaikan") null else item.cookie
                            downloadImage(
                                imgUrl,
                                dlDir,
                                i + 1,
                                cookieForImg,
                                referer,
                                origin = if (sourceType == "kagane") referer else null,
                                context = context
                            )
                        }

                        if (sourceType == "naver") {
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(targetPath.absolutePath, opts)
                            if (opts.outWidth > 0 && opts.outWidth < 500) {
                                targetPath.delete()
                                skippedCount.incrementAndGet()
                                val done = completedCount.incrementAndGet()
                                if (done % 5 == 0 || done == total) {
                                    updateStatus(cacheDir, itemId, "downloading", done.toDouble() / total)
                                }
                                return@async "ok"
                            }
                        }

                        localFiles.add(Pair(imgUrl, targetPath))

                        val done = completedCount.incrementAndGet()
                        if (done % 5 == 0 || done == total) {
                            updateStatus(cacheDir, itemId, "downloading", done.toDouble() / total)
                        }
                        "ok"
                    }
                }

                val results = jobs.awaitAll()
                if (results.contains("paused")) return@coroutineScope JSONObject().apply { put("status", "paused") }
                if (results.contains("removed")) {
                    if (dlDir.exists()) dlDir.deleteRecursively()
                    return@coroutineScope JSONObject().apply { put("status", "removed") }
                }
                null
            }?.let { return@withContext it }

            localFiles.sortBy { it.second.name }

            // 2. UNSCRAMBLING PHASE
            val needsUnscramble = sourceType in listOf("bomtoon", "lezhin", "mangago") ||
                images.any {
                    val frag = Uri.parse(it).fragment
                    frag?.contains("scramble=") == true ||
                        frag?.contains("shuffleKey=") == true ||
                        frag?.contains("desckey=") == true
                }

            if (needsUnscramble) {
                updateStatus(cacheDir, itemId, "unscrambling", 0.0)
                val unscrambleCompleted = AtomicInteger(0)
                val unscrambleSemaphore = Semaphore(maxOf(2, Runtime.getRuntime().availableProcessors()))

                coroutineScope {
                    val jobs = localFiles.map { pair ->
                        async(Dispatchers.Default) {
                            val (imgUrl, targetPath) = pair
                            val action = checkAction(cacheDir, itemId)
                            if (action == "paused" || action == "removed") return@async action

                            val fragment = Uri.parse(imgUrl).fragment
                            if (!fragment.isNullOrBlank()) {
                                val paramsUnscram = mutableMapOf<String, String>()
                                fragment.split("&").forEach { itemUnscram ->
                                    if (itemUnscram.contains("=")) {
                                        val parts = itemUnscram.split("=", limit = 2)
                                        paramsUnscram[parts[0]] = parts[1]
                                    }
                                }

                                unscrambleSemaphore.withPermit {
                                    if (paramsUnscram.containsKey("desckey")) {
                                        val rawDesckey = paramsUnscram["desckey"] ?: ""
                                        val desckey = try { URLDecoder.decode(rawDesckey, "UTF-8") } catch (_: Exception) { rawDesckey }
                                        val cols = paramsUnscram["cols"]?.toIntOrNull() ?: 0
                                        if (desckey.isNotBlank()) {
                                            MangaGoSyncManager.unscrambleImage(targetPath, desckey, cols, context)
                                        }
                                    } else if (sourceType == "bomtoon" || paramsUnscram.containsKey("scramble")) {
                                        val scrambleData = paramsUnscram["scramble"]
                                        if (!scrambleData.isNullOrBlank()) {
                                            val decodedData = URLDecoder.decode(scrambleData, "UTF-8")
                                            unscrambleBomtoonImage(targetPath, decodedData)
                                        }
                                    } else if (sourceType == "lezhin" || paramsUnscram.containsKey("shuffleKey")) {
                                        val shuffleKey = paramsUnscram["shuffleKey"]
                                        if (!shuffleKey.isNullOrBlank()) {
                                            unscrambleLezhinImage(targetPath, shuffleKey)
                                        }
                                    }
                                }
                            }

                            val done = unscrambleCompleted.incrementAndGet()
                            if (done % 5 == 0 || done == localFiles.size) {
                                updateStatus(cacheDir, itemId, "unscrambling", done.toDouble() / localFiles.size)
                            }
                            "ok"
                        }
                    }

                    val results = jobs.awaitAll()
                    if (results.contains("paused")) return@coroutineScope JSONObject().apply { put("status", "paused") }
                    if (results.contains("removed")) {
                        if (dlDir.exists()) dlDir.deleteRecursively()
                        return@coroutineScope JSONObject().apply { put("status", "removed") }
                    }
                    null
                }?.let { return@withContext it }
            }

            // Verify integrity
            val finalFiles = dlDir.listFiles()?.filter { it.isFile } ?: emptyList()
            val expectedCount = images.size - skippedCount.get()
            if (finalFiles.size < expectedCount) {
                throw Exception("Incomplete download: Expected $expectedCount, got ${finalFiles.size}")
            }

            // 3. STITCHING PHASE
            updateStatus(cacheDir, itemId, "stitching", 0.0)
            if (outputParent.exists()) outputParent.deleteRecursively()
            outputDir.mkdirs()

            val finalPath = SmartStitcher.runAsync(
                inputFolder = dlDir.absolutePath,
                splitHeight = params.optInt("splitHeight", 5000),
                outputFilesType = params.optString("outputType", ".png"),
                batchMode = false,
                widthEnforceType = params.optInt("widthEnforce", 2),
                customWidth = params.optInt("customWidth", 720),
                sensitivity = params.optInt("sensitivity", 90),
                ignorablePixels = params.optInt("ignorable", 0),
                scanLineStep = params.optInt("scanStep", 5),
                lowRam = params.optBoolean("lowRam", false),
                unitImages = 20,
                outputFolder = outputDir.absolutePath,
                filenameTemplate = null,
                zipOutput = params.optString("packaging") == "ZIP",
                pdfOutput = params.optString("packaging") == "PDF",
                pdfPassword = params.optString("pdfPassword", "").takeIf { it.isNotBlank() },
                zipPassword = params.optString("zipPassword", "").takeIf { it.isNotBlank() },
                markDone = false,
                splitMode = params.optInt("splitMode", 2),
                quality = params.optInt("quality", 100),
                skipStitching = skipStitching
            )

            dlDir.deleteRecursively()
            updateStatus(cacheDir, itemId, "done", 1.0)

            return@withContext JSONObject().apply {
                put("status", "success")
                put("path", finalPath)
                put("title", item.title)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            var newStatus = "failed"
            if (autoRetry) {
                queueMutex.withLock {
                    val queue = loadQueue(cacheDir)
                    val idx = queue.indexOfFirst { it.id == itemId }
                    if (idx != -1) {
                        val qItem = queue[idx]
                        if (qItem.retryCount < 3) {
                            queue[idx] = qItem.copy(retryCount = qItem.retryCount + 1, status = "pending")
                            newStatus = "pending"
                        } else {
                            val prescrapedDir = File(cacheDir, "prescraped_cache/$itemId")
                            if (prescrapedDir.exists()) prescrapedDir.deleteRecursively()
                            queue[idx] = qItem.copy(status = "failed", preScrapedImages = emptyList())
                        }
                        saveQueue(cacheDir, queue)
                    }
                }
            } else {
                updateStatus(cacheDir, itemId, "failed", 0.0)
            }

            return@withContext JSONObject().apply {
                put("error", e.message ?: "Processing error")
                put("status", newStatus)
            }
        }
    }
}
