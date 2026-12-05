package com.astral.stitchapp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NaturalOrderComparator : Comparator<File> {
    override fun compare(f1: File, f2: File): Int {
        val s1 = f1.name
        val s2 = f2.name
        var i1 = 0
        var i2 = 0
        while (i1 < s1.length && i2 < s2.length) {
            val c1 = s1[i1]
            val c2 = s2[i2]
            if (c1.isDigit() && c2.isDigit()) {
                var n1 = 0L
                var overflow1 = false
                while (i1 < s1.length && s1[i1].isDigit()) {
                    val d = s1[i1] - '0'
                    if (!overflow1) {
                        if (n1 > (Long.MAX_VALUE - d) / 10L) {
                            overflow1 = true
                            n1 = Long.MAX_VALUE
                        } else {
                            n1 = n1 * 10L + d
                        }
                    }
                    i1++
                }
                var n2 = 0L
                var overflow2 = false
                while (i2 < s2.length && s2[i2].isDigit()) {
                    val d = s2[i2] - '0'
                    if (!overflow2) {
                        if (n2 > (Long.MAX_VALUE - d) / 10L) {
                            overflow2 = true
                            n2 = Long.MAX_VALUE
                        } else {
                            n2 = n2 * 10L + d
                        }
                    }
                    i2++
                }
                if (n1 != n2) {
                    return n1.compareTo(n2)
                }
            } else {
                val cmp = c1.lowercaseChar().compareTo(c2.lowercaseChar())
                if (cmp != 0) return cmp
                i1++
                i2++
            }
        }
        return s1.length.compareTo(s2.length)
    }
}

class ProgressWriter(
    private val progressPath: String?,
    offset: Int = 0,
    private val onProgress: ((processed: Int, total: Int) -> Unit)? = null
) {
    private var processed = offset
    private var total = maxOf(offset + 1, 1)

    init {
        write()
    }

    @Synchronized
    fun ensureTotal(desiredTotal: Int) {
        if (desiredTotal > total) {
            total = desiredTotal
            write()
        }
    }

    @Synchronized
    fun addTotal(delta: Int) {
        ensureTotal(total + delta)
    }

    @Synchronized
    fun step(inc: Int = 1) {
        processed += inc
        if (processed > total) {
            total = processed
        }
        write()
    }

    @Synchronized
    fun finish(markDone: Boolean = true) {
        processed = maxOf(processed, total)
        write(done = markDone)
    }

    private fun write(done: Boolean = false) {
        onProgress?.invoke(processed, total)
        if (progressPath.isNullOrBlank()) return
        try {
            val file = File(progressPath)
            val json = JSONObject().apply {
                put("processed", processed)
                put("total", total)
                if (done) put("done", true)
            }
            file.writeText(json.toString())
        } catch (_: Exception) {}
    }
}

object SmartStitcher {

    private val SUPPORTED_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl"
    )

    @JvmStatic
    @JvmOverloads
    fun run(
        inputFolder: String,
        splitHeight: Int = 5000,
        outputFilesType: String = ".png",
        batchMode: Boolean = false,
        widthEnforceType: Int = 2,
        customWidth: Int = 720,
        sensitivity: Int = 90,
        ignorablePixels: Int = 0,
        scanLineStep: Int = 5,
        lowRam: Boolean = false,
        unitImages: Int = 20,
        outputFolder: String? = null,
        filenameTemplate: String? = null,
        zipOutput: Boolean = false,
        pdfOutput: Boolean = false,
        pdfPassword: String? = null,
        zipPassword: String? = null,
        progressPath: String? = null,
        progressOffset: Int = 0,
        markDone: Boolean = true,
        splitMode: Int = 2,
        quality: Int = 100,
        skipStitching: Boolean = false,
        onProgress: ((processed: Int, total: Int) -> Unit)? = null
    ): String = runBlocking {
        runAsync(
            inputFolder = inputFolder,
            splitHeight = splitHeight,
            outputFilesType = outputFilesType,
            batchMode = batchMode,
            widthEnforceType = widthEnforceType,
            customWidth = customWidth,
            sensitivity = sensitivity,
            ignorablePixels = ignorablePixels,
            scanLineStep = scanLineStep,
            lowRam = lowRam,
            unitImages = unitImages,
            outputFolder = outputFolder,
            filenameTemplate = filenameTemplate,
            zipOutput = zipOutput,
            pdfOutput = pdfOutput,
            pdfPassword = pdfPassword,
            zipPassword = zipPassword,
            progressPath = progressPath,
            progressOffset = progressOffset,
            markDone = markDone,
            splitMode = splitMode,
            quality = quality,
            skipStitching = skipStitching,
            onProgress = onProgress
        )
    }

    suspend fun runAsync(
        inputFolder: String,
        splitHeight: Int = 5000,
        outputFilesType: String = ".png",
        batchMode: Boolean = false,
        widthEnforceType: Int = 2,
        customWidth: Int = 720,
        sensitivity: Int = 90,
        ignorablePixels: Int = 0,
        scanLineStep: Int = 5,
        lowRam: Boolean = false,
        unitImages: Int = 20,
        outputFolder: String? = null,
        filenameTemplate: String? = null,
        zipOutput: Boolean = false,
        pdfOutput: Boolean = false,
        pdfPassword: String? = null,
        zipPassword: String? = null,
        progressPath: String? = null,
        progressOffset: Int = 0,
        markDone: Boolean = true,
        splitMode: Int = 2,
        quality: Int = 100,
        skipStitching: Boolean = false,
        onProgress: ((processed: Int, total: Int) -> Unit)? = null
    ): String {
        val finalOutType = outputFilesType
        val finalZip = zipOutput
        val finalPdf = pdfOutput

        val resolvedOutputFolder = resolveOutputFolder(inputFolder, outputFolder)
        val progressFile = if (onProgress != null && progressPath == null) {
            null
        } else {
            progressPath ?: File(resolvedOutputFolder, "progress.json").absolutePath
        }
        val writer = ProgressWriter(progressFile, progressOffset, onProgress)

        val folderPaths = getFolderPaths(batchMode, inputFolder, resolvedOutputFolder)
        if (folderPaths.isEmpty()) {
            writer.finish(markDone)
            return resolvedOutputFolder
        }

        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val workerCount = if (lowRam) 2 else minOf(4, cpuCores)
        val channelCapacity = if (lowRam) 1 else 2
        val lowerOut = finalOutType.lowercase(Locale.ROOT)
        val bitmapConfig = if (lowerOut == ".jpg" || lowerOut == ".jpeg" || (lowerOut == ".webp" && quality < 100)) {
            Bitmap.Config.RGB_565
        } else {
            Bitmap.Config.ARGB_8888
        }

        for ((inDirStr, outDirStr) in folderPaths) {
            val inDir = File(inDirStr)
            val outDir = File(outDirStr)
            if (!outDir.exists()) outDir.mkdirs()

            val parentFolderName = inDir.name.ifBlank { inDir.parentFile?.name ?: "Stitched" }
            val metas = scanImageMetas(inDir, widthEnforceType, customWidth, workerCount)
            if (metas.isEmpty()) continue

            val ext = finalOutType.removePrefix(".")
            val dateStr = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
            val timeStr = SimpleDateFormat("HHmmss", Locale.ROOT).format(Date())

            if (skipStitching) {
                writer.addTotal(metas.size)
                processSkipStitchingStreaming(
                    metas = metas,
                    outputFolder = outDir,
                    outputType = finalOutType,
                    ext = ext,
                    filenameTemplate = filenameTemplate,
                    parentName = parentFolderName,
                    dateStr = dateStr,
                    timeStr = timeStr,
                    quality = quality,
                    workerCount = workerCount,
                    bitmapConfig = bitmapConfig,
                    progressWriter = writer
                )
            } else {
                processStitchingStreaming(
                    metas = metas,
                    outputFolder = outDir,
                    outputType = finalOutType,
                    ext = ext,
                    filenameTemplate = filenameTemplate,
                    parentName = parentFolderName,
                    dateStr = dateStr,
                    timeStr = timeStr,
                    splitHeight = splitHeight,
                    sensitivity = sensitivity,
                    ignorablePixels = ignorablePixels,
                    scanStep = scanLineStep,
                    splitMode = splitMode,
                    quality = quality,
                    workerCount = workerCount,
                    channelCapacity = channelCapacity,
                    bitmapConfig = bitmapConfig,
                    progressWriter = writer
                )
            }
        }

        writer.finish(markDone)

        val progFileInOut = File(resolvedOutputFolder, "progress.json")
        if (progFileInOut.exists()) {
            try { progFileInOut.delete() } catch (_: Exception) {}
        }

        if (finalZip) {
            return packZip(File(resolvedOutputFolder), zipPassword).absolutePath
        }
        if (finalPdf) {
            return packPdf(File(resolvedOutputFolder), pdfPassword, quality).absolutePath
        }

        return resolvedOutputFolder
    }

    @JvmStatic
    fun packArchive(sourcePath: String, fmtName: String, pdfPassword: String? = null, zipPassword: String? = null, quality: Int = 100): String {
        val file = File(sourcePath)
        if (!file.exists()) return sourcePath
        return when (fmtName.uppercase(Locale.ROOT)) {
            "ZIP" -> packZip(file, zipPassword).absolutePath
            "PDF" -> packPdf(file, pdfPassword, quality).absolutePath
            else -> sourcePath
        }
    }

    interface PixelCanvas {
        val width: Int
        val height: Int
        fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int)
        fun extractSlice(x: Int, y: Int, width: Int, height: Int): Bitmap
        fun recycle()
    }

    private data class StitchedImageMeta(
        val file: File,
        val origWidth: Int,
        val origHeight: Int,
        val scaledWidth: Int,
        val scaledHeight: Int,
        val startY: Int,
        val endY: Int
    )

    private data class SliceJob(
        val index: Int,
        val bitmap: Bitmap
    )

    class VirtualCanvas(val images: List<Bitmap>) : PixelCanvas {
        override val width: Int = if (images.isEmpty()) 0 else images.maxOf { it.width }
        override val height: Int = images.sumOf { it.height }
        private val startYs = IntArray(images.size)

        init {
            var currY = 0
            for (i in images.indices) {
                startYs[i] = currY
                currY += images[i].height
            }
        }

        private fun findImageIndex(virtualY: Int): Int {
            var low = 0
            var high = startYs.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val startY = startYs[mid]
                val endY = startY + images[mid].height
                if (virtualY in startY until endY) {
                    return mid
                } else if (virtualY < startY) {
                    high = mid - 1
                } else {
                    low = mid + 1
                }
            }
            return -1
        }

        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            var rowsLeft = height
            var currVirtualY = y
            var destOffset = offset

            while (rowsLeft > 0) {
                val imgIdx = findImageIndex(currVirtualY)
                if (imgIdx < 0 || imgIdx >= images.size) break
                val bmp = images[imgIdx]
                val bmpStartY = startYs[imgIdx]
                val localY = currVirtualY - bmpStartY
                val safeLocalY = localY.coerceIn(0, maxOf(0, bmp.height - 1))
                val rowsAvailable = minOf(rowsLeft, maxOf(0, bmp.height - safeLocalY))

                val bmpW = bmp.width
                val safeX = x.coerceIn(0, maxOf(0, bmpW - 1))
                val copyW = minOf(width, maxOf(0, bmpW - safeX))

                if (copyW > 0 && rowsAvailable > 0) {
                    if (bmpW < width + x) {
                        for (r in 0 until rowsAvailable) {
                            val rowStart = destOffset + r * stride
                            val fillEnd = minOf(pixels.size, rowStart + width)
                            if (rowStart < fillEnd) {
                                pixels.fill(Color.WHITE, rowStart, fillEnd)
                            }
                        }
                    }
                    if (safeX + copyW <= bmp.width && safeLocalY + rowsAvailable <= bmp.height) {
                        bmp.getPixels(pixels, destOffset, stride, safeX, safeLocalY, copyW, rowsAvailable)
                    }
                } else if (rowsAvailable > 0) {
                    for (r in 0 until rowsAvailable) {
                        val rowStart = destOffset + r * stride
                        val fillEnd = minOf(pixels.size, rowStart + width)
                        if (rowStart < fillEnd) {
                            pixels.fill(Color.WHITE, rowStart, fillEnd)
                        }
                    }
                }

                currVirtualY += rowsAvailable
                destOffset += rowsAvailable * stride
                rowsLeft -= rowsAvailable
            }
        }

        override fun extractSlice(x: Int, y: Int, width: Int, height: Int): Bitmap {
            val slice = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val drawCanvas = Canvas(slice)
            val srcRect = Rect()
            val dstRect = Rect()

            // Fill white only if any overlapping image does not span the full slice width
            var needsWhiteBg = false
            var checkY = y
            var checkLeft = height
            while (checkLeft > 0) {
                val imgIdx = findImageIndex(checkY)
                if (imgIdx < 0 || imgIdx >= images.size) {
                    needsWhiteBg = true
                    break
                }
                val bmp = images[imgIdx]
                if (bmp.width < width + x) {
                    needsWhiteBg = true
                    break
                }
                val localY = (checkY - startYs[imgIdx]).coerceIn(0, maxOf(0, bmp.height - 1))
                val rowsAvail = minOf(checkLeft, maxOf(1, bmp.height - localY))
                checkY += rowsAvail
                checkLeft -= rowsAvail
            }
            if (needsWhiteBg) {
                drawCanvas.drawColor(Color.WHITE)
            }

            var rowsLeft = height
            var currVirtualY = y
            var dstY = 0
            while (rowsLeft > 0) {
                val imgIdx = findImageIndex(currVirtualY)
                if (imgIdx < 0 || imgIdx >= images.size) break
                val bmp = images[imgIdx]
                val localY = (currVirtualY - startYs[imgIdx]).coerceIn(0, maxOf(0, bmp.height - 1))
                val rowsAvailable = minOf(rowsLeft, maxOf(0, bmp.height - localY))
                val safeX = x.coerceIn(0, maxOf(0, bmp.width - 1))
                val copyW = minOf(width, maxOf(0, bmp.width - safeX))

                if (copyW > 0 && rowsAvailable > 0) {
                    srcRect.set(safeX, localY, safeX + copyW, localY + rowsAvailable)
                    dstRect.set(0, dstY, copyW, dstY + rowsAvailable)
                    drawCanvas.drawBitmap(bmp, srcRect, dstRect, null)
                }

                currVirtualY += rowsAvailable
                dstY += rowsAvailable
                rowsLeft -= rowsAvailable
                if (rowsAvailable == 0) break
            }
            return slice
        }

        override fun recycle() {
            for (img in images) {
                if (!img.isRecycled) {
                    img.recycle()
                }
            }
        }
    }

    private class StreamingVirtualCanvas(
        val metas: List<StitchedImageMeta>,
        private val decodeConcurrency: Int,
        private val bitmapConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
    ) : PixelCanvas {
        override val width: Int = if (metas.isEmpty()) 0 else metas.maxOf { it.scaledWidth }
        override val height: Int = if (metas.isEmpty()) 0 else metas.last().endY

        private val loadedBitmaps = arrayOfNulls<Bitmap>(metas.size)
        private val locks = Array(metas.size) { Any() }

        private fun findImageIndex(virtualY: Int): Int {
            var low = 0
            var high = metas.size - 1
            while (low <= high) {
                val mid = (low + high) ushr 1
                val meta = metas[mid]
                if (virtualY in meta.startY until meta.endY) {
                    return mid
                } else if (virtualY < meta.startY) {
                    high = mid - 1
                } else {
                    low = mid + 1
                }
            }
            return -1
        }

        fun ensureLoaded(index: Int): Bitmap? {
            if (index !in metas.indices) return null
            val existing = loadedBitmaps[index]
            if (existing != null && !existing.isRecycled) return existing

            synchronized(locks[index]) {
                val again = loadedBitmaps[index]
                if (again != null && !again.isRecycled) return again

                val meta = metas[index]
                val decoded = decodeImageFile(meta.file, bitmapConfig) ?: return null
                val resized = resizeSingleBitmap(decoded, meta.scaledWidth, meta.scaledHeight, bitmapConfig)
                loadedBitmaps[index] = resized
                return resized
            }
        }

        suspend fun prefetchRange(startY: Int, endY: Int) = coroutineScope {
            val clampedStart = startY.coerceIn(0, maxOf(0, height - 1))
            val clampedEnd = endY.coerceIn(clampedStart, height)
            if (clampedEnd <= clampedStart || metas.isEmpty()) return@coroutineScope

            val firstIdx = findImageIndex(clampedStart).takeIf { it >= 0 } ?: 0
            val toLoad = mutableListOf<Int>()
            for (i in firstIdx until metas.size) {
                if (metas[i].startY >= clampedEnd) break
                val cur = loadedBitmaps[i]
                if (cur == null || cur.isRecycled) {
                    toLoad.add(i)
                }
            }
            if (toLoad.isEmpty()) return@coroutineScope

            val sem = Semaphore(decodeConcurrency)
            toLoad.map { idx ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        ensureLoaded(idx)
                    }
                }
            }.awaitAll()
        }

        fun releaseBefore(virtualY: Int) {
            for (i in metas.indices) {
                if (metas[i].endY <= virtualY) {
                    if (loadedBitmaps[i] != null) {
                        synchronized(locks[i]) {
                            val bmp = loadedBitmaps[i]
                            if (bmp != null) {
                                if (!bmp.isRecycled) bmp.recycle()
                                loadedBitmaps[i] = null
                            }
                        }
                    }
                } else {
                    break
                }
            }
        }

        override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
            var rowsLeft = height
            var currVirtualY = y
            var destOffset = offset

            while (rowsLeft > 0) {
                val imgIdx = findImageIndex(currVirtualY)
                if (imgIdx < 0 || imgIdx >= metas.size) break
                val meta = metas[imgIdx]
                val bmp = ensureLoaded(imgIdx)
                val localY = currVirtualY - meta.startY

                if (bmp == null || bmp.isRecycled) {
                    val rowsAvailable = minOf(rowsLeft, maxOf(1, meta.scaledHeight - localY))
                    for (r in 0 until rowsAvailable) {
                        val rowStart = destOffset + r * stride
                        val fillEnd = minOf(pixels.size, rowStart + width)
                        if (rowStart < fillEnd) {
                            pixels.fill(Color.WHITE, rowStart, fillEnd)
                        }
                    }
                    currVirtualY += rowsAvailable
                    destOffset += rowsAvailable * stride
                    rowsLeft -= rowsAvailable
                    continue
                }

                val safeLocalY = localY.coerceIn(0, maxOf(0, bmp.height - 1))
                val rowsAvailable = minOf(rowsLeft, maxOf(0, bmp.height - safeLocalY))

                val bmpW = bmp.width
                val safeX = x.coerceIn(0, maxOf(0, bmpW - 1))
                val copyW = minOf(width, maxOf(0, bmpW - safeX))

                if (copyW > 0 && rowsAvailable > 0) {
                    if (bmpW < width + x) {
                        for (r in 0 until rowsAvailable) {
                            val rowStart = destOffset + r * stride
                            val fillEnd = minOf(pixels.size, rowStart + width)
                            if (rowStart < fillEnd) {
                                pixels.fill(Color.WHITE, rowStart, fillEnd)
                            }
                        }
                    }
                    if (safeX + copyW <= bmp.width && safeLocalY + rowsAvailable <= bmp.height) {
                        bmp.getPixels(pixels, destOffset, stride, safeX, safeLocalY, copyW, rowsAvailable)
                    }
                } else if (rowsAvailable > 0) {
                    for (r in 0 until rowsAvailable) {
                        val rowStart = destOffset + r * stride
                        val fillEnd = minOf(pixels.size, rowStart + width)
                        if (rowStart < fillEnd) {
                            pixels.fill(Color.WHITE, rowStart, fillEnd)
                        }
                    }
                }

                currVirtualY += rowsAvailable
                destOffset += rowsAvailable * stride
                rowsLeft -= rowsAvailable
                if (rowsAvailable == 0) break
            }
        }

        override fun extractSlice(x: Int, y: Int, width: Int, height: Int): Bitmap {
            val slice = Bitmap.createBitmap(width, height, bitmapConfig)
            val drawCanvas = Canvas(slice)
            val srcRect = Rect()
            val dstRect = Rect()

            var needsWhiteBg = false
            var checkY = y
            var checkLeft = height
            while (checkLeft > 0) {
                val imgIdx = findImageIndex(checkY)
                if (imgIdx < 0 || imgIdx >= metas.size) {
                    needsWhiteBg = true
                    break
                }
                val meta = metas[imgIdx]
                if (meta.scaledWidth < width + x) {
                    needsWhiteBg = true
                    break
                }
                val localY = (checkY - meta.startY).coerceIn(0, maxOf(0, meta.scaledHeight - 1))
                val rowsAvail = minOf(checkLeft, maxOf(1, meta.scaledHeight - localY))
                checkY += rowsAvail
                checkLeft -= rowsAvail
            }
            if (needsWhiteBg) {
                drawCanvas.drawColor(Color.WHITE)
            }

            var rowsLeft = height
            var currVirtualY = y
            var dstY = 0
            while (rowsLeft > 0) {
                val imgIdx = findImageIndex(currVirtualY)
                if (imgIdx < 0 || imgIdx >= metas.size) break
                val meta = metas[imgIdx]
                val bmp = ensureLoaded(imgIdx)
                val localY = currVirtualY - meta.startY

                if (bmp == null || bmp.isRecycled) {
                    val rowsAvailable = minOf(rowsLeft, maxOf(1, meta.scaledHeight - localY))
                    currVirtualY += rowsAvailable
                    dstY += rowsAvailable
                    rowsLeft -= rowsAvailable
                    continue
                }

                val safeLocalY = localY.coerceIn(0, maxOf(0, bmp.height - 1))
                val rowsAvailable = minOf(rowsLeft, maxOf(0, bmp.height - safeLocalY))
                val safeX = x.coerceIn(0, maxOf(0, bmp.width - 1))
                val copyW = minOf(width, maxOf(0, bmp.width - safeX))

                if (copyW > 0 && rowsAvailable > 0) {
                    srcRect.set(safeX, safeLocalY, safeX + copyW, safeLocalY + rowsAvailable)
                    dstRect.set(0, dstY, copyW, dstY + rowsAvailable)
                    drawCanvas.drawBitmap(bmp, srcRect, dstRect, null)
                }

                currVirtualY += rowsAvailable
                dstY += rowsAvailable
                rowsLeft -= rowsAvailable
                if (rowsAvailable == 0) break
            }
            return slice
        }

        override fun recycle() {
            for (i in loadedBitmaps.indices) {
                synchronized(locks[i]) {
                    val bmp = loadedBitmaps[i]
                    if (bmp != null) {
                        if (!bmp.isRecycled) bmp.recycle()
                        loadedBitmaps[i] = null
                    }
                }
            }
        }
    }

    private suspend fun scanImageMetas(
        folder: File,
        widthEnforceType: Int,
        customWidth: Int,
        workerCount: Int
    ): List<StitchedImageMeta> = coroutineScope {
        val files = folder.listFiles()?.filter { file ->
            file.isFile && file.extension.lowercase(Locale.ROOT) in SUPPORTED_EXTENSIONS
        }?.sortedWith(NaturalOrderComparator()) ?: return@coroutineScope emptyList()

        if (files.isEmpty()) return@coroutineScope emptyList()

        val sem = Semaphore(workerCount)
        val rawDims = files.map { file ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    readImageDimensions(file)?.let { (w, h) -> Triple(file, w, h) }
                }
            }
        }.awaitAll().filterNotNull()

        if (rawDims.isEmpty()) return@coroutineScope emptyList()

        val targetWidth: Int? = when (widthEnforceType) {
            1 -> rawDims.minOf { it.second }
            2 -> customWidth
            else -> null
        }

        val metas = ArrayList<StitchedImageMeta>(rawDims.size)
        var currY = 0
        for ((file, origW, origH) in rawDims) {
            val scaledW: Int
            val scaledH: Int
            if (targetWidth != null && origW != targetWidth) {
                val ratio = origH.toDouble() / origW.toDouble()
                val tH = (ratio * targetWidth).toInt()
                if (tH > 0) {
                    scaledW = targetWidth
                    scaledH = tH
                } else {
                    scaledW = origW
                    scaledH = origH
                }
            } else {
                scaledW = origW
                scaledH = origH
            }
            metas.add(StitchedImageMeta(file, origW, origH, scaledW, scaledH, currY, currY + scaledH))
            currY += scaledH
        }
        metas
    }

    private fun isJxlFile(file: File): Boolean {
        if (file.extension.equals("jxl", ignoreCase = true)) return true
        return try {
            val header = ByteArray(12)
            val read = file.inputStream().use { it.read(header) }
            if (read >= 2 && header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) return true
            if (read >= 12) {
                val s = String(header, 0, read, Charsets.US_ASCII)
                if (s.substring(4, 8) == "JXL " || s.contains("ftypjxl")) return true
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun readImageDimensions(file: File): Pair<Int, Int>? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                return Pair(options.outWidth, options.outHeight)
            }
            if (isJxlFile(file)) {
                val bmp = com.awxkee.jxlcoder.JxlCoder.decode(file.readBytes())
                val dims = Pair(bmp.width, bmp.height)
                bmp.recycle()
                if (dims.first > 0 && dims.second > 0) return dims
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private suspend fun processSkipStitchingStreaming(
        metas: List<StitchedImageMeta>,
        outputFolder: File,
        outputType: String,
        ext: String,
        filenameTemplate: String?,
        parentName: String,
        dateStr: String,
        timeStr: String,
        quality: Int,
        workerCount: Int,
        bitmapConfig: Bitmap.Config,
        progressWriter: ProgressWriter
    ) = coroutineScope {
        val sem = Semaphore(workerCount)
        metas.mapIndexed { idx, meta ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val decoded = decodeImageFile(meta.file, bitmapConfig) ?: return@withPermit
                    val finalBmp = resizeSingleBitmap(decoded, meta.scaledWidth, meta.scaledHeight, bitmapConfig)
                    try {
                        val filename = buildFilename(idx + 1, ext, filenameTemplate, parentName, dateStr, timeStr)
                        val outFile = File(outputFolder, filename)
                        saveSingleBitmap(finalBmp, outFile, outputType, quality)
                    } finally {
                        if (!finalBmp.isRecycled) finalBmp.recycle()
                    }
                    progressWriter.step()
                }
            }
        }.awaitAll()

        applySequentialTimestamps(outputFolder, metas.size, ext, filenameTemplate, parentName, dateStr, timeStr)
    }

    private suspend fun processStitchingStreaming(
        metas: List<StitchedImageMeta>,
        outputFolder: File,
        outputType: String,
        ext: String,
        filenameTemplate: String?,
        parentName: String,
        dateStr: String,
        timeStr: String,
        splitHeight: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanStep: Int,
        splitMode: Int,
        quality: Int,
        workerCount: Int,
        channelCapacity: Int,
        bitmapConfig: Bitmap.Config,
        progressWriter: ProgressWriter
    ) = coroutineScope {
        val canvas = StreamingVirtualCanvas(metas, decodeConcurrency = workerCount, bitmapConfig = bitmapConfig)
        val maxHeight = canvas.height
        val maxWidth = canvas.width
        if (maxHeight <= 0 || maxWidth <= 0) {
            canvas.recycle()
            return@coroutineScope
        }

        val isWebp = outputType.equals(".webp", ignoreCase = true)
        val webpMaxDim = 16383
        val effectiveSplitHeight = if (isWebp) minOf(splitHeight, webpMaxDim) else splitHeight
        val maxSliceHeightLimit = if (isWebp) webpMaxDim else Int.MAX_VALUE
        val encodeWorkers = if (isWebp) minOf(2, workerCount) else workerCount

        val estimatedSlices = maxOf(1, (maxHeight + effectiveSplitHeight - 1) / effectiveSplitHeight)
        progressWriter.ensureTotal(estimatedSlices)

        val channel = Channel<SliceJob>(capacity = channelCapacity)
        val savedCount = AtomicInteger(0)

        val workers = List(encodeWorkers) {
            launch(Dispatchers.IO) {
                for (job in channel) {
                    try {
                        val filename = buildFilename(job.index + 1, ext, filenameTemplate, parentName, dateStr, timeStr)
                        val outFile = File(outputFolder, filename)
                        saveSingleBitmap(job.bitmap, outFile, outputType, quality)
                        savedCount.incrementAndGet()
                    } finally {
                        if (!job.bitmap.isRecycled) job.bitmap.recycle()
                    }
                    progressWriter.step()
                }
            }
        }

        var totalProduced = 0
        try {
            if (splitMode == 3) {
                var splitOffset = 0
                var i = 0
                while (i < metas.size) {
                    var chunkH = 0
                    val startI = i
                    while (i < metas.size) {
                        val imgH = metas[i].scaledHeight
                        if (chunkH + imgH <= effectiveSplitHeight) {
                            chunkH += imgH
                            i++
                        } else {
                            if (i == startI) {
                                chunkH = imgH
                                i++
                            }
                            break
                        }
                    }
                    if (chunkH > 0) {
                        canvas.prefetchRange(splitOffset, splitOffset + chunkH)
                        val slice = canvas.extractSlice(0, splitOffset, maxWidth, chunkH)
                        val idx = totalProduced++
                        progressWriter.ensureTotal(totalProduced)
                        channel.send(SliceJob(idx, slice))
                        splitOffset += chunkH
                        canvas.releaseBefore(splitOffset)
                    }
                }
            } else {
                var splitOffset = 0
                val lookahead = minOf(maxSliceHeightLimit, (1.3 * effectiveSplitHeight).toInt()) + 24

                while (splitOffset + effectiveSplitHeight < maxHeight) {
                    canvas.prefetchRange(splitOffset, minOf(maxHeight, splitOffset + lookahead))

                    val rawSplitHeight = when (splitMode) {
                        1 -> effectiveSplitHeight
                        2 -> adjustSplitLocation2D(
                            canvas = canvas,
                            splitHeight = effectiveSplitHeight,
                            splitOffset = splitOffset,
                            sensitivity = sensitivity,
                            ignorablePixels = ignorablePixels,
                            scanStep = scanStep,
                            maxAllowedHeight = maxSliceHeightLimit
                        )
                        else -> adjustSplitLocation(
                            canvas = canvas,
                            splitHeight = effectiveSplitHeight,
                            splitOffset = splitOffset,
                            sensitivity = sensitivity,
                            ignorablePixels = ignorablePixels,
                            scanStep = scanStep,
                            maxAllowedHeight = maxSliceHeightLimit
                        )
                    }
                    val newSplitHeight = rawSplitHeight.coerceIn(1, minOf(maxSliceHeightLimit, maxHeight - splitOffset))

                    val slice = canvas.extractSlice(0, splitOffset, maxWidth, newSplitHeight)
                    val idx = totalProduced++
                    progressWriter.ensureTotal(totalProduced)
                    channel.send(SliceJob(idx, slice))
                    splitOffset += newSplitHeight
                    // Keep a 16px margin before splitOffset for next split window safety
                    canvas.releaseBefore((splitOffset - 16).coerceAtLeast(0))
                }

                val remainingRows = maxHeight - splitOffset
                if (remainingRows > 0) {
                    canvas.prefetchRange(splitOffset, maxHeight)
                    val slice = canvas.extractSlice(0, splitOffset, maxWidth, remainingRows)
                    val idx = totalProduced++
                    progressWriter.ensureTotal(totalProduced)
                    channel.send(SliceJob(idx, slice))
                }
            }
        } finally {
            channel.close()
            workers.joinAll()
            canvas.recycle()
        }

        if (totalProduced > 0) {
            applySequentialTimestamps(outputFolder, totalProduced, ext, filenameTemplate, parentName, dateStr, timeStr)
        }
    }

    private fun applySequentialTimestamps(
        outputFolder: File,
        count: Int,
        ext: String,
        filenameTemplate: String?,
        parentName: String,
        dateStr: String,
        timeStr: String
    ) {
        val baseTime = System.currentTimeMillis() - (count * 1000L)
        for (idx in 0 until count) {
            val filename = buildFilename(idx + 1, ext, filenameTemplate, parentName, dateStr, timeStr)
            val outFile = File(outputFolder, filename)
            if (outFile.exists()) {
                outFile.setLastModified(baseTime + (idx * 1000L))
            }
        }
    }

    private fun resolveOutputFolder(inputFolder: String, outputFolder: String?): String {
        val inputAbs = File(inputFolder).absoluteFile
        if (!outputFolder.isNullOrBlank()) {
            return File(outputFolder).absolutePath
        }
        val parentDir = inputAbs.parentFile
        val folderName = inputAbs.name.ifBlank { parentDir?.name ?: "Folder" }
        return File(parentDir, "$folderName [Stitched]").absolutePath
    }

    private fun getFolderPaths(batchMode: Boolean, inputFolder: String, outputFolder: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        val inAbs = File(inputFolder).absoluteFile
        val outAbs = File(outputFolder).absoluteFile

        if (!batchMode) {
            result.add(Pair(inAbs.absolutePath, outAbs.absolutePath))
        } else {
            val children = inAbs.listFiles() ?: arrayOf()
            for (child in children) {
                if (child.isDirectory) {
                    val outChild = File(outAbs, "${child.name} [Stitched]")
                    result.add(Pair(child.absolutePath, outChild.absolutePath))
                }
            }
        }
        return result
    }

    private fun decodeImageFile(file: File, bitmapConfig: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = bitmapConfig
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, options)
            if (bmp != null) return bmp

            if (isJxlFile(file)) {
                return com.awxkee.jxlcoder.JxlCoder.decode(file.readBytes())
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun resizeSingleBitmap(
        img: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        bitmapConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
    ): Bitmap {
        if (img.width == targetWidth && img.height == targetHeight) return img
        if (targetWidth <= 0 || targetHeight <= 0) return img

        return if (img.height <= 30000) {
            val resized = Bitmap.createScaledBitmap(img, targetWidth, targetHeight, true)
            if (resized != img) {
                img.recycle()
            }
            resized
        } else {
            val resized = Bitmap.createBitmap(targetWidth, targetHeight, bitmapConfig)
            val drawCanvas = Canvas(resized)
            val srcRect = Rect()
            val dstRect = Rect()
            val maxSrcChunk = 20000
            var srcY = 0
            while (srcY < img.height) {
                val srcChunkH = minOf(maxSrcChunk, img.height - srcY)
                val dstY = ((srcY.toDouble() / img.height) * targetHeight).toInt()
                val dstYEnd = (((srcY + srcChunkH).toDouble() / img.height) * targetHeight).toInt().coerceAtMost(targetHeight)
                val dstChunkH = dstYEnd - dstY
                if (dstChunkH > 0) {
                    val srcChunk = Bitmap.createBitmap(img, 0, srcY, img.width, srcChunkH)
                    val scaledChunk = Bitmap.createScaledBitmap(srcChunk, targetWidth, dstChunkH, true)
                    if (scaledChunk != srcChunk) srcChunk.recycle()

                    srcRect.set(0, 0, scaledChunk.width, scaledChunk.height)
                    dstRect.set(0, dstY, targetWidth, dstY + dstChunkH)
                    drawCanvas.drawBitmap(scaledChunk, srcRect, dstRect, null)
                    scaledChunk.recycle()
                }
                srcY += srcChunkH
            }
            img.recycle()
            resized
        }
    }

    private suspend fun adjustSplitLocation2D(
        canvas: PixelCanvas,
        splitHeight: Int,
        splitOffset: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanStep: Int,
        maxAllowedHeight: Int = Int.MAX_VALUE
    ): Int = coroutineScope {
        val threshold = (255 * (1.0 - (sensitivity / 100.0))).toInt().coerceAtLeast(5)
        val maxHeight = canvas.height
        val maxWidth = canvas.width
        val window = 12

        val minH = (0.4 * splitHeight).toInt().coerceAtLeast(1)
        val maxH = minOf((1.3 * splitHeight).toInt(), maxAllowedHeight).coerceAtMost(maxHeight - splitOffset - 1)

        val coarseStep = maxOf(scanStep * 3, 15)

        val coarseCandidates = mutableListOf<Int>()
        var h = splitHeight
        while (h >= minH) {
            coarseCandidates.add(h)
            h -= coarseStep
        }
        h = splitHeight + coarseStep
        while (h <= maxH) {
            coarseCandidates.add(h)
            h += coarseStep
        }

        // Fast-path: check the first few candidates in exact order for a solid gutter (penalty == 0.0).
        // Because we scan from index 0 in exact coarseCandidates order, returning the first solid gutter
        // is mathematically identical to the full parallel scan.
        val fastRowBuf = IntArray(maxWidth)
        val fastCheckLimit = minOf(12, coarseCandidates.size)
        for (i in 0 until fastCheckLimit) {
            val candH = coarseCandidates[i]
            val splitRow = splitOffset + candH
            if (splitRow in window until (maxHeight - window)) {
                if (isSolidGutterRow(canvas, splitRow, threshold, ignorablePixels, maxWidth, fastRowBuf)) {
                    return@coroutineScope candH
                }
            }
        }

        val numCandidates = coarseCandidates.size
        val coarsePenalties = DoubleArray(numCandidates) { Double.MAX_VALUE }
        val firstZeroIdx = AtomicInteger(Int.MAX_VALUE)
        val globalBestBits = AtomicLong(Double.MAX_VALUE.toRawBits())

        val workerCount = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
        val winHeight = window * 2 + 1

        val jobs = List(workerCount) { workerId ->
            launch(Dispatchers.Default) {
                val localRowBuf = IntArray(maxWidth)
                val localWinBuf = IntArray(winHeight * maxWidth)
                var idx = workerId
                while (idx < numCandidates) {
                    if (idx >= firstZeroIdx.get()) break

                    val candH = coarseCandidates[idx]
                    val splitRow = splitOffset + candH
                    if (splitRow in window until (maxHeight - window)) {
                        val currentMin = Double.fromBits(globalBestBits.get())
                        val penalty = evaluateRow2DPenalty(
                            canvas = canvas,
                            splitRow = splitRow,
                            window = window,
                            threshold = threshold,
                            ignorablePixels = ignorablePixels,
                            maxWidth = maxWidth,
                            currentMinPenalty = currentMin,
                            rowBuffer = localRowBuf,
                            winBuffer = localWinBuf
                        )
                        coarsePenalties[idx] = penalty
                        if (penalty == 0.0) {
                            while (true) {
                                val prevZero = firstZeroIdx.get()
                                if (idx >= prevZero) break
                                if (firstZeroIdx.compareAndSet(prevZero, idx)) break
                            }
                            break
                        }
                        if (penalty < currentMin) {
                            val newBits = penalty.toRawBits()
                            while (true) {
                                val prevBits = globalBestBits.get()
                                if (penalty >= Double.fromBits(prevBits)) break
                                if (globalBestBits.compareAndSet(prevBits, newBits)) break
                            }
                        }
                    }
                    idx += workerCount
                }
            }
        }
        jobs.joinAll()

        var bestCoarseHeight = splitHeight
        var minCoarsePenalty = Double.MAX_VALUE
        for (i in 0 until numCandidates) {
            val penalty = coarsePenalties[i]
            if (penalty == 0.0) {
                return@coroutineScope coarseCandidates[i]
            }
            if (penalty < minCoarsePenalty) {
                minCoarsePenalty = penalty
                bestCoarseHeight = coarseCandidates[i]
            }
        }

        val fineMinH = (bestCoarseHeight - coarseStep).coerceAtLeast(minH)
        val fineMaxH = (bestCoarseHeight + coarseStep).coerceAtMost(maxH)
        val fineStep = minOf(scanStep, 2).coerceAtLeast(1)

        val fineCandidates = mutableListOf<Int>()
        var fh = bestCoarseHeight
        while (fh >= fineMinH) {
            fineCandidates.add(fh)
            fh -= fineStep
        }
        fh = bestCoarseHeight + fineStep
        while (fh <= fineMaxH) {
            fineCandidates.add(fh)
            fh += fineStep
        }

        var bestHeight = bestCoarseHeight
        var minPenalty = minCoarsePenalty

        // Batch-read the entire fine-search pixel block once (at most ~55 rows) to eliminate repeated JNI getPixels calls
        var validMinRow = Int.MAX_VALUE
        var validMaxRow = Int.MIN_VALUE
        for (candH in fineCandidates) {
            val splitRow = splitOffset + candH
            if (splitRow in window until (maxHeight - window)) {
                if (splitRow < validMinRow) validMinRow = splitRow
                if (splitRow > validMaxRow) validMaxRow = splitRow
            }
        }

        if (validMinRow <= validMaxRow) {
            val blockStartY = validMinRow - window
            val blockEndY = validMaxRow + window
            val blockHeight = blockEndY - blockStartY + 1
            val blockBuffer = IntArray(blockHeight * maxWidth)
            canvas.getPixels(blockBuffer, 0, maxWidth, 0, blockStartY, maxWidth, blockHeight)

            for (candH in fineCandidates) {
                val splitRow = splitOffset + candH
                if (splitRow < window || splitRow >= maxHeight - window) continue

                val penalty = evaluateRow2DPenaltyFromBlock(
                    blockBuffer = blockBuffer,
                    blockStartY = blockStartY,
                    splitRow = splitRow,
                    window = window,
                    threshold = threshold,
                    ignorablePixels = ignorablePixels,
                    maxWidth = maxWidth,
                    currentMinPenalty = minPenalty
                )
                if (penalty == 0.0) {
                    return@coroutineScope candH
                }
                if (penalty < minPenalty) {
                    minPenalty = penalty
                    bestHeight = candH
                }
            }
        }

        if (minPenalty < threshold * 10.0) {
            return@coroutineScope bestHeight
        }

        return@coroutineScope adjustSplitLocation(
            canvas = canvas,
            splitHeight = splitHeight,
            splitOffset = splitOffset,
            sensitivity = sensitivity,
            ignorablePixels = ignorablePixels,
            scanStep = scanStep,
            maxAllowedHeight = maxAllowedHeight
        )
    }

    private fun isSolidGutterRow(
        canvas: PixelCanvas,
        splitRow: Int,
        threshold: Int,
        ignorablePixels: Int,
        maxWidth: Int,
        rowBuffer: IntArray
    ): Boolean {
        val startX = ignorablePixels.coerceIn(0, maxWidth - 1)
        val endX = (maxWidth - ignorablePixels - 1).coerceIn(startX, maxWidth - 1)
        if (startX >= endX) return true

        canvas.getPixels(rowBuffer, 0, maxWidth, 0, splitRow, maxWidth, 1)
        return isSolidGutterInBuffer(rowBuffer, 0, startX, endX, threshold)
    }

    private fun isSolidGutterInBuffer(
        buffer: IntArray,
        rowOffset: Int,
        startX: Int,
        endX: Int,
        threshold: Int
    ): Boolean {
        val firstLum = getLuminance(buffer[rowOffset + startX])
        var x = startX + 1
        while (x <= endX) {
            val diff = Math.abs(getLuminance(buffer[rowOffset + x]) - firstLum)
            if (diff > threshold) return false
            x += 4
        }
        for (px in (startX + 1)..endX) {
            val diff = Math.abs(getLuminance(buffer[rowOffset + px]) - firstLum)
            if (diff > threshold) return false
        }
        return true
    }

    private fun evaluateRow2DPenalty(
        canvas: PixelCanvas,
        splitRow: Int,
        window: Int,
        threshold: Int,
        ignorablePixels: Int,
        maxWidth: Int,
        currentMinPenalty: Double,
        rowBuffer: IntArray,
        winBuffer: IntArray
    ): Double {
        val startX = ignorablePixels.coerceIn(0, maxWidth - 1)
        val endX = (maxWidth - ignorablePixels - 1).coerceIn(startX, maxWidth - 1)
        if (startX >= endX) return 0.0

        canvas.getPixels(rowBuffer, 0, maxWidth, 0, splitRow, maxWidth, 1)
        if (isSolidGutterInBuffer(rowBuffer, 0, startX, endX, threshold)) {
            return 0.0
        }

        val winHeight = window * 2 + 1
        val startY = (splitRow - window).coerceIn(0, maxOf(0, canvas.height - winHeight))
        canvas.getPixels(winBuffer, 0, maxWidth, 0, startY, maxWidth, winHeight)

        return compute2DPenaltyFromWindow(
            buffer = winBuffer,
            winBaseOffset = 0,
            winHeight = winHeight,
            centerRowIndex = window,
            startX = startX,
            endX = endX,
            maxWidth = maxWidth,
            threshold = threshold,
            currentMinPenalty = currentMinPenalty
        )
    }

    private fun evaluateRow2DPenaltyFromBlock(
        blockBuffer: IntArray,
        blockStartY: Int,
        splitRow: Int,
        window: Int,
        threshold: Int,
        ignorablePixels: Int,
        maxWidth: Int,
        currentMinPenalty: Double
    ): Double {
        val startX = ignorablePixels.coerceIn(0, maxWidth - 1)
        val endX = (maxWidth - ignorablePixels - 1).coerceIn(startX, maxWidth - 1)
        if (startX >= endX) return 0.0

        val centerRowInBlock = splitRow - blockStartY
        val centerRowOffset = centerRowInBlock * maxWidth
        if (isSolidGutterInBuffer(blockBuffer, centerRowOffset, startX, endX, threshold)) {
            return 0.0
        }

        val winBaseOffset = (centerRowInBlock - window) * maxWidth
        return compute2DPenaltyFromWindow(
            buffer = blockBuffer,
            winBaseOffset = winBaseOffset,
            winHeight = window * 2 + 1,
            centerRowIndex = window,
            startX = startX,
            endX = endX,
            maxWidth = maxWidth,
            threshold = threshold,
            currentMinPenalty = currentMinPenalty
        )
    }

    private fun compute2DPenaltyFromWindow(
        buffer: IntArray,
        winBaseOffset: Int,
        winHeight: Int,
        centerRowIndex: Int,
        startX: Int,
        endX: Int,
        maxWidth: Int,
        threshold: Int,
        currentMinPenalty: Double
    ): Double {
        val centerRowOffset = winBaseOffset + centerRowIndex * maxWidth
        var totalPenalty = 0.0

        var prevLum = getLuminance(buffer[centerRowOffset + startX])
        for (x in (startX + 1)..endX) {
            val curLum = getLuminance(buffer[centerRowOffset + x])
            val diff = Math.abs(curLum - prevLum)
            if (diff > threshold) {
                totalPenalty += (diff - threshold) * 10.0
                if (totalPenalty > currentMinPenalty) return totalPenalty
            }
            prevLum = curLum
        }

        val xStep = if (maxWidth > 1000) 3 else 2
        var x = startX
        while (x <= endX) {
            var prevVertLum = getLuminance(buffer[winBaseOffset + x])
            for (r in 1 until winHeight) {
                val curVertLum = getLuminance(buffer[winBaseOffset + r * maxWidth + x])
                val vDiff = Math.abs(curVertLum - prevVertLum)
                if (vDiff > threshold) {
                    totalPenalty += (vDiff - threshold) * 5.0
                }
                prevVertLum = curVertLum
            }
            if (totalPenalty > currentMinPenalty) return totalPenalty
            x += xStep
        }

        val leftGutterLum = getLuminance(buffer[centerRowOffset + startX])
        val rightGutterLum = getLuminance(buffer[centerRowOffset + endX])
        val midX = (startX + endX) / 2
        val midLum = getLuminance(buffer[centerRowOffset + midX])

        val gutterDiff = Math.abs(leftGutterLum - rightGutterLum)
        val centerGutterDiff = Math.abs(midLum - leftGutterLum)

        if (gutterDiff > threshold) {
            totalPenalty += (gutterDiff - threshold) * 3.0
        }
        if (centerGutterDiff > threshold) {
            totalPenalty += (centerGutterDiff - threshold) * 3.0
        }

        return totalPenalty
    }

    private fun adjustSplitLocation(
        canvas: PixelCanvas,
        splitHeight: Int,
        splitOffset: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanStep: Int,
        maxAllowedHeight: Int = Int.MAX_VALUE
    ): Int {
        val threshold = (255 * (1.0 - (sensitivity / 100.0))).toInt()
        var newSplitHeight = splitHeight
        val maxHeight = canvas.height
        val maxWidth = canvas.width
        val lastRow = maxHeight - 1
        var adjustInProgress = true
        var countdown = true

        val rowBuffer = IntArray(maxWidth)

        while (adjustInProgress) {
            adjustInProgress = false
            val splitRow = splitOffset + newSplitHeight
            if (splitRow > lastRow || newSplitHeight > maxAllowedHeight) {
                newSplitHeight = minOf(newSplitHeight, maxAllowedHeight, maxHeight - splitOffset)
                break
            }

            canvas.getPixels(rowBuffer, 0, maxWidth, 0, splitRow, maxWidth, 1)

            val startX = ignorablePixels
            val endX = maxWidth - ignorablePixels - 1

            if (startX <= endX) {
                var prevPixel = getLuminance(rowBuffer[startX])
                for (x in (startX + 1)..endX) {
                    val currentPixel = getLuminance(rowBuffer[x])
                    val diff = currentPixel - prevPixel
                    if (diff < -threshold || diff > threshold) {
                        if (countdown) {
                            newSplitHeight -= scanStep
                        } else {
                            newSplitHeight += scanStep
                        }
                        adjustInProgress = true
                        break
                    }
                    prevPixel = currentPixel
                }
            }

            if (newSplitHeight < (0.4 * splitHeight).toInt()) {
                newSplitHeight = splitHeight
                countdown = false
                adjustInProgress = true
            }
        }
        return newSplitHeight.coerceIn(1, minOf(maxAllowedHeight, maxHeight - splitOffset))
    }

    private inline fun getLuminance(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 77 + g * 150 + b * 29) shr 8
    }

    private fun saveSingleBitmap(bitmap: Bitmap, file: File, outputType: String, quality: Int) {
        when (outputType.lowercase(Locale.ROOT)) {
            ".bmp" -> MainActivity.saveAsBmp(bitmap, file)
            ".jpg", ".jpeg" -> {
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
                    out.flush()
                }
            }
            ".webp" -> {
                var ok = false
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    if (quality >= 100) {
                        ok = file.outputStream().use { out ->
                            val res = bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 75, out)
                            out.flush()
                            res
                        } && file.length() > 0L
                        if (!ok) {
                            ok = file.outputStream().use { out ->
                                val res = bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 100, out)
                                out.flush()
                                res
                            } && file.length() > 0L
                        }
                    } else {
                        ok = file.outputStream().use { out ->
                            val res = bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality.coerceIn(1, 100), out)
                            out.flush()
                            res
                        } && file.length() > 0L
                    }
                }
                if (!ok) {
                    @Suppress("DEPRECATION")
                    ok = file.outputStream().use { out ->
                        val res = bitmap.compress(Bitmap.CompressFormat.WEBP, quality.coerceIn(1, 100), out)
                        out.flush()
                        res
                    } && file.length() > 0L
                }
                if (!ok) {
                    file.outputStream().use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    }
                }
            }
            ".avif" -> {
                val avifFormat = try {
                    Bitmap.CompressFormat.valueOf("AVIF")
                } catch (_: Exception) {
                    null
                }
                val ok = if (avifFormat != null) {
                    file.outputStream().use { out ->
                        val res = bitmap.compress(avifFormat, quality.coerceIn(1, 100), out)
                        out.flush()
                        res
                    } && file.length() > 0L
                } else {
                    false
                }
                if (!ok) {
                    file.outputStream().use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    }
                }
            }
            else -> { // .png
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                }
            }
        }
    }

    private fun buildFilename(
        idx: Int,
        ext: String,
        template: String?,
        parentName: String,
        dateStr: String,
        timeStr: String
    ): String {
        val cleanExt = ext.removePrefix(".")
        val tmpl = if (!template.isNullOrBlank()) template else "{num}.{ext}"
        return tmpl
            .replace("{num}", String.format(Locale.ROOT, "%02d", idx))
            .replace("{ext}", cleanExt)
            .replace("{parent}", parentName)
            .replace("{time}", timeStr)
            .replace("{date}", dateStr)
            .replace("{char}", indexToLetters(idx))
    }

    private fun indexToLetters(idx: Int): String {
        var num = idx
        val result = StringBuilder()
        while (num > 0) {
            num--
            val rem = num % 26
            result.append(('a'.code + rem).toChar())
            num /= 26
        }
        return if (result.isEmpty()) "a" else result.reverse().toString()
    }

    private object ZipCrc32 {
        private val table = LongArray(256) { i ->
            var c = i.toLong()
            for (k in 0..7) {
                if ((c and 1L) != 0L) c = 0xEDB88320L xor (c ushr 1)
                else c = c ushr 1
            }
            c
        }

        fun update(crc: Long, b: Int): Long {
            val idx = ((crc xor b.toLong()) and 0xFFL).toInt()
            return (table[idx] xor (crc ushr 8)) and 0xFFFFFFFFL
        }
    }

    private class ZipCrypto(password: String) {
        var key0 = 305419896L
        var key1 = 591751049L
        var key2 = 878082192L

        init {
            val pBytes = password.toByteArray(Charsets.UTF_8)
            for (b in pBytes) {
                updateKeys(b.toInt() and 0xFF)
            }
        }

        private fun updateKeys(charVal: Int) {
            key0 = ZipCrc32.update(key0, charVal)
            key1 = ((key1 + (key0 and 0xFFL)) * 134775813L + 1L) and 0xFFFFFFFFL
            key2 = ZipCrc32.update(key2, ((key1 ushr 24) and 0xFFL).toInt())
        }

        fun decryptByte(): Int {
            val temp = (key2 or 2L) and 0xFFFFL
            return (((temp * (temp xor 1L)) ushr 8) and 0xFFL).toInt()
        }

        fun encryptByte(plainByte: Int): Int {
            val k = decryptByte()
            val cipherByte = plainByte xor k
            updateKeys(plainByte)
            return cipherByte
        }
    }

    private fun writeShort(out: java.io.OutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
    }

    private fun writeInt(out: java.io.OutputStream, v: Long) {
        out.write((v and 0xFFL).toInt())
        out.write(((v ushr 8) and 0xFFL).toInt())
        out.write(((v ushr 16) and 0xFFL).toInt())
        out.write(((v ushr 24) and 0xFFL).toInt())
    }

    private val ALREADY_COMPRESSED_EXTS = setOf("jpg", "jpeg", "jfif", "png", "webp", "avif", "jxl")

    private fun packZip(sourceDir: File, zipPassword: String? = null): File {
        val zipFile = File(sourceDir.parentFile, "${sourceDir.name}.zip")
        if (zipFile.exists()) zipFile.delete()

        if (zipPassword.isNullOrBlank()) {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile), 65536)).use { zos ->
                val files = sourceDir.listFiles() ?: arrayOf()
                files.sortWith(NaturalOrderComparator())
                for (file in files) {
                    if (file.isFile) {
                        val ext = file.extension.lowercase(Locale.ROOT)
                        zos.setLevel(
                            if (ext in ALREADY_COMPRESSED_EXTS) java.util.zip.Deflater.NO_COMPRESSION
                            else java.util.zip.Deflater.DEFAULT_COMPRESSION
                        )
                        val entry = ZipEntry(file.name)
                        zos.putNextEntry(entry)
                        file.inputStream().buffered(65536).use { ins ->
                            ins.copyTo(zos, 65536)
                        }
                        zos.closeEntry()
                    }
                }
            }
        } else {
            val files = sourceDir.listFiles()?.filter { it.isFile }?.sortedWith(NaturalOrderComparator()) ?: listOf()
            val cdhBuf = ByteArrayOutputStream()
            var entryCount = 0
            var currentOffset = 0L
            val rnd = java.util.Random()
            val ioBuf = ByteArray(65536)

            FileOutputStream(zipFile).use { fos ->
                BufferedOutputStream(fos, 65536).use { bos ->
                    for (file in files) {
                        val uncompressedSize = file.length()
                        val crc = java.util.zip.CRC32()
                        file.inputStream().buffered(65536).use { ins ->
                            var n = ins.read(ioBuf)
                            while (n != -1) {
                                crc.update(ioBuf, 0, n)
                                n = ins.read(ioBuf)
                            }
                        }
                        val crc32Val = crc.value

                        val ext = file.extension.lowercase(Locale.ROOT)
                        val useStored = ext in ALREADY_COMPRESSED_EXTS
                        val method = if (useStored) 0 else 8
                        var tempDeflatedFile: File? = null
                        val payloadFile: File
                        val payloadSize: Long

                        if (useStored) {
                            payloadFile = file
                            payloadSize = uncompressedSize
                        } else {
                            tempDeflatedFile = File(sourceDir.parentFile, ".tmp_deflate_${System.nanoTime()}")
                            val deflater = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
                            val defBuf = ByteArray(16384)
                            try {
                                FileOutputStream(tempDeflatedFile).buffered(65536).use { dOut ->
                                    file.inputStream().buffered(65536).use { ins ->
                                        var n = ins.read(ioBuf)
                                        while (n != -1) {
                                            deflater.setInput(ioBuf, 0, n)
                                            while (!deflater.needsInput()) {
                                                val c = deflater.deflate(defBuf)
                                                if (c > 0) dOut.write(defBuf, 0, c)
                                            }
                                            n = ins.read(ioBuf)
                                        }
                                        deflater.finish()
                                        while (!deflater.finished()) {
                                            val c = deflater.deflate(defBuf)
                                            if (c > 0) dOut.write(defBuf, 0, c)
                                        }
                                    }
                                }
                            } finally {
                                deflater.end()
                            }
                            payloadFile = tempDeflatedFile
                            payloadSize = tempDeflatedFile.length()
                        }

                        val compressedSize = 12L + payloadSize
                        val filenameBytes = file.name.toByteArray(Charsets.UTF_8)
                        val dosTime = 0x4B210000L

                        val lfhOffset = currentOffset
                        writeInt(bos, 0x04034b50L) // Signature
                        writeShort(bos, 20) // Version needed (2.0)
                        writeShort(bos, 1) // GPBF (Bit 0 = encrypted)
                        writeShort(bos, method) // 0 = Stored, 8 = Deflated
                        writeInt(bos, dosTime) // DOS time/date
                        writeInt(bos, crc32Val) // CRC32
                        writeInt(bos, compressedSize) // Encrypted payload size
                        writeInt(bos, uncompressedSize) // Uncompressed size
                        writeShort(bos, filenameBytes.size) // Filename length
                        writeShort(bos, 0) // Extra field length
                        bos.write(filenameBytes)

                        val encHeader = ByteArray(12)
                        rnd.nextBytes(encHeader)
                        encHeader[11] = ((crc32Val ushr 24) and 0xFFL).toByte()

                        val crypto = ZipCrypto(zipPassword)
                        for (i in 0 until 12) {
                            encHeader[i] = crypto.encryptByte(encHeader[i].toInt() and 0xFF).toByte()
                        }
                        bos.write(encHeader)

                        try {
                            payloadFile.inputStream().buffered(65536).use { pIns ->
                                var n = pIns.read(ioBuf)
                                while (n != -1) {
                                    for (i in 0 until n) {
                                        ioBuf[i] = crypto.encryptByte(ioBuf[i].toInt() and 0xFF).toByte()
                                    }
                                    bos.write(ioBuf, 0, n)
                                    n = pIns.read(ioBuf)
                                }
                            }
                        } finally {
                            tempDeflatedFile?.delete()
                        }

                        val lfhSize = 30L + filenameBytes.size + compressedSize
                        currentOffset += lfhSize

                        writeInt(cdhBuf, 0x02014b50L) // Signature
                        writeShort(cdhBuf, 20) // Version made by
                        writeShort(cdhBuf, 20) // Version needed
                        writeShort(cdhBuf, 1) // GPBF (encrypted)
                        writeShort(cdhBuf, method)
                        writeInt(cdhBuf, dosTime)
                        writeInt(cdhBuf, crc32Val)
                        writeInt(cdhBuf, compressedSize)
                        writeInt(cdhBuf, uncompressedSize)
                        writeShort(cdhBuf, filenameBytes.size)
                        writeShort(cdhBuf, 0) // Extra length
                        writeShort(cdhBuf, 0) // Comment length
                        writeShort(cdhBuf, 0) // Disk start
                        writeShort(cdhBuf, 0) // Internal attr
                        writeInt(cdhBuf, 0) // External attr
                        writeInt(cdhBuf, lfhOffset) // Local Header Offset
                        cdhBuf.write(filenameBytes)

                        entryCount++
                    }

                    val cdhBytes = cdhBuf.toByteArray()
                    val cdhOffset = currentOffset
                    bos.write(cdhBytes)

                    writeInt(bos, 0x06054b50L) // Signature
                    writeShort(bos, 0) // Disk num
                    writeShort(bos, 0) // CD disk
                    writeShort(bos, entryCount) // Entries on disk
                    writeShort(bos, entryCount) // Total entries
                    writeInt(bos, cdhBytes.size.toLong()) // CD size
                    writeInt(bos, cdhOffset) // CD offset
                    writeShort(bos, 0) // Comment length
                }
            }
        }

        sourceDir.deleteRecursively()
        return zipFile
    }

    private fun packPdf(sourceDir: File, pdfPassword: String? = null, quality: Int = 100): File {
        val pdfFile = File(sourceDir.parentFile, "${sourceDir.name}.pdf")
        if (pdfFile.exists()) pdfFile.delete()

        val files = sourceDir.listFiles()?.filter { f ->
            val ext = f.extension.lowercase(Locale.ROOT)
            ext in SUPPORTED_EXTENSIONS
        }?.sortedWith(NaturalOrderComparator()) ?: listOf()

        if (files.isEmpty()) return sourceDir

        val pdDoc = com.tom_roush.pdfbox.pdmodel.PDDocument(
            com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
        )
        try {
            for (imgFile in files) {
                val ext = imgFile.extension.lowercase(Locale.ROOT)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(imgFile.absolutePath, options)
                val width = options.outWidth
                val height = options.outHeight
                if (width <= 0 || height <= 0) continue

                val page = com.tom_roush.pdfbox.pdmodel.PDPage(
                    com.tom_roush.pdfbox.pdmodel.common.PDRectangle(width.toFloat(), height.toFloat())
                )
                pdDoc.addPage(page)

                val pdImage = if (ext == "jpg" || ext == "jpeg" || ext == "jfif") {
                    imgFile.inputStream().buffered(65536).use { ins ->
                        com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromStream(pdDoc, ins)
                    }
                } else {
                    val bitmap = BitmapFactory.decodeFile(imgFile.absolutePath) ?: continue
                    try {
                        val baos = ByteArrayOutputStream()
                        val compQuality = if (quality in 1..100) quality else 90
                        bitmap.compress(Bitmap.CompressFormat.JPEG, compQuality, baos)
                        ByteArrayInputStream(baos.toByteArray()).use { ins ->
                            com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromStream(pdDoc, ins)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }

                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(pdDoc, page).use { contentStream ->
                    contentStream.drawImage(pdImage, 0f, 0f, width.toFloat(), height.toFloat())
                }
            }

            if (!pdfPassword.isNullOrBlank()) {
                val ap = com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission().apply {
                    setCanPrint(true)
                    setCanExtractContent(true)
                }
                val spp = com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy(pdfPassword, pdfPassword, ap)
                spp.encryptionKeyLength = 128
                pdDoc.protect(spp)
            }

            pdDoc.save(pdfFile)
        } finally {
            pdDoc.close()
        }

        sourceDir.deleteRecursively()
        return pdfFile
    }
}
