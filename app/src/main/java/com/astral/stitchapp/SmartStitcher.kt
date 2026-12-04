package com.astral.stitchapp

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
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
                var num1Str = ""
                while (i1 < s1.length && s1[i1].isDigit()) {
                    num1Str += s1[i1]
                    i1++
                }
                var num2Str = ""
                while (i2 < s2.length && s2[i2].isDigit()) {
                    num2Str += s2[i2]
                    i2++
                }
                val n1 = num1Str.toLongOrNull() ?: Long.MAX_VALUE
                val n2 = num2Str.toLongOrNull() ?: Long.MAX_VALUE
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

class ProgressWriter(private val progressPath: String?, offset: Int = 0) {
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
        skipStitching: Boolean = false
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
            skipStitching = skipStitching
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
        skipStitching: Boolean = false
    ): String {
        var finalOutType = outputFilesType
        var finalZip = zipOutput
        var finalPdf = pdfOutput
        if (finalOutType == ".webp" || finalOutType == ".avif") {
            finalOutType = ".bmp"
            finalZip = false
            finalPdf = false
        }

        val resolvedOutputFolder = resolveOutputFolder(inputFolder, outputFolder)
        val progressFile = progressPath ?: File(resolvedOutputFolder, "progress.json").absolutePath
        val writer = ProgressWriter(progressFile, progressOffset)

        val folderPaths = getFolderPaths(batchMode, inputFolder, resolvedOutputFolder)
        if (folderPaths.isEmpty()) {
            writer.finish(markDone)
            return resolvedOutputFolder
        }

        for ((inDirStr, outDirStr) in folderPaths) {
            val inDir = File(inDirStr)
            val outDir = File(outDirStr)
            if (!outDir.exists()) outDir.mkdirs()

            val parentFolderName = inDir.name.ifBlank { inDir.parentFile?.name ?: "Stitched" }

            if (lowRam) {
                var saveOffset = 0
                var nextOffset: Int? = 0
                var firstImage: Bitmap? = null

                while (true) {
                    writer.addTotal(4)
                    val (images, newNextOffset) = loadUnitImagesParallel(inDir, firstImage, nextOffset ?: 0, unitImages)
                    nextOffset = newNextOffset
                    writer.step()

                    if (images.isEmpty()) break

                    val helperResult = helperProcess(
                        images = images,
                        widthEnforceType = widthEnforceType,
                        customWidth = customWidth,
                        splitHeight = splitHeight,
                        sensitivity = sensitivity,
                        ignorablePixels = ignorablePixels,
                        scanLineStep = scanLineStep,
                        splitMode = splitMode,
                        skipStitching = skipStitching,
                        progressWriter = writer
                    )

                    if (helperResult.isEmpty()) continue

                    if (!skipStitching && helperResult.size > 1 && nextOffset != null) {
                        firstImage = helperResult.last()
                        val saveList = helperResult.subList(0, helperResult.size - 1)
                        writer.addTotal(saveList.size)
                        saveOffset = saveSlicesParallel(
                            slices = saveList,
                            outputFolder = outDir,
                            outputType = finalOutType,
                            filenameTemplate = filenameTemplate,
                            parentName = parentFolderName,
                            quality = quality,
                            startOffset = saveOffset,
                            progressWriter = writer
                        )
                    } else {
                        firstImage = null
                        writer.addTotal(helperResult.size)
                        saveOffset = saveSlicesParallel(
                            slices = helperResult,
                            outputFolder = outDir,
                            outputType = finalOutType,
                            filenameTemplate = filenameTemplate,
                            parentName = parentFolderName,
                            quality = quality,
                            startOffset = saveOffset,
                            progressWriter = writer
                        )
                    }

                    if (nextOffset == null) break
                }
            } else {
                writer.addTotal(4)
                val images = loadImagesParallel(inDir)
                writer.step()

                if (images.isNotEmpty()) {
                    val finalImages = helperProcess(
                        images = images,
                        widthEnforceType = widthEnforceType,
                        customWidth = customWidth,
                        splitHeight = splitHeight,
                        sensitivity = sensitivity,
                        ignorablePixels = ignorablePixels,
                        scanLineStep = scanLineStep,
                        splitMode = splitMode,
                        skipStitching = skipStitching,
                        progressWriter = writer
                    )

                    if (finalImages.isNotEmpty()) {
                        writer.addTotal(finalImages.size)
                        saveSlicesParallel(
                            slices = finalImages,
                            outputFolder = outDir,
                            outputType = finalOutType,
                            filenameTemplate = filenameTemplate,
                            parentName = parentFolderName,
                            quality = quality,
                            startOffset = 0,
                            progressWriter = writer
                        )
                    }
                }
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

    class VirtualCanvas(val images: List<Bitmap>) {
        val width: Int = if (images.isEmpty()) 0 else images.maxOf { it.width }
        val height: Int = images.sumOf { it.height }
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

        fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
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

        fun extractSlice(x: Int, y: Int, width: Int, height: Int): Bitmap {
            val slice = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val chunkSize = 1000
            var currY = 0
            while (currY < height) {
                val chunkH = minOf(chunkSize, height - currY)
                if (chunkH > 0) {
                    val buffer = IntArray(width * chunkH)
                    getPixels(buffer, 0, width, x, y + currY, width, chunkH)
                    val safeDstY = currY.coerceIn(0, slice.height - 1)
                    val safeDstH = minOf(chunkH, slice.height - safeDstY)
                    if (safeDstH > 0) {
                        slice.setPixels(buffer, 0, width, 0, safeDstY, width, safeDstH)
                    }
                }
                currY += chunkH
            }
            return slice
        }

        fun recycle() {
            for (img in images) {
                if (!img.isRecycled) {
                    img.recycle()
                }
            }
        }
    }

    private val threadLocalWinBuffer = object : ThreadLocal<IntArray>() {
        override fun initialValue(): IntArray? = null
    }

    private fun getWinBuffer(size: Int): IntArray {
        var buf = threadLocalWinBuffer.get()
        if (buf == null || buf.size < size) {
            buf = IntArray(size)
            threadLocalWinBuffer.set(buf)
        }
        return buf
    }

    private val threadLocalRowBuffer = object : ThreadLocal<IntArray>() {
        override fun initialValue(): IntArray? = null
    }

    private fun getRowBuffer(size: Int): IntArray {
        var buf = threadLocalRowBuffer.get()
        if (buf == null || buf.size < size) {
            buf = IntArray(size)
            threadLocalRowBuffer.set(buf)
        }
        return buf
    }

    private fun helperProcess(
        images: List<Bitmap>,
        widthEnforceType: Int,
        customWidth: Int,
        splitHeight: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanLineStep: Int,
        splitMode: Int,
        skipStitching: Boolean,
        progressWriter: ProgressWriter
    ): List<Bitmap> {
        if (images.isEmpty()) return emptyList()

        val resized = resizeImages(images, widthEnforceType, customWidth)
        progressWriter.step()

        if (skipStitching) {
            progressWriter.step()
            progressWriter.step()
            return resized
        }

        val canvas = VirtualCanvas(resized)
        progressWriter.step()

        val finalImages = splitImage(
            canvas = canvas,
            splitHeight = splitHeight,
            sensitivity = sensitivity,
            ignorablePixels = ignorablePixels,
            scanStep = scanLineStep,
            splitMode = splitMode
        )
        progressWriter.step()

        return finalImages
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

    private suspend fun loadImagesParallel(folder: File): List<Bitmap> = coroutineScope {
        val files = folder.listFiles()?.filter { file ->
            val ext = file.extension.lowercase(Locale.ROOT)
            ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
        }?.sortedWith(NaturalOrderComparator()) ?: listOf()

        val deferreds = files.map { file ->
            async(Dispatchers.IO) {
                decodeImageFile(file)
            }
        }

        deferreds.awaitAll().filterNotNull()
    }

    private suspend fun loadUnitImagesParallel(
        folder: File,
        firstImage: Bitmap?,
        offset: Int,
        unitLimit: Int
    ): Pair<List<Bitmap>, Int?> = coroutineScope {
        val result = mutableListOf<Bitmap>()
        if (firstImage != null) {
            result.add(firstImage)
        }

        val files = folder.listFiles()?.filter { file ->
            val ext = file.extension.lowercase(Locale.ROOT)
            ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
        }?.sortedWith(NaturalOrderComparator()) ?: listOf()

        if (files.isEmpty()) {
            return@coroutineScope Pair(result, null)
        }

        val targetFiles = mutableListOf<File>()
        var loopCount = 0
        var imgCount = 0
        var last = false

        for (file in files) {
            loopCount++
            if (imgCount < unitLimit && loopCount > offset) {
                targetFiles.add(file)
                imgCount++
                last = true
            } else {
                last = false
            }
        }

        val deferreds = targetFiles.map { file ->
            async(Dispatchers.IO) {
                decodeImageFile(file)
            }
        }
        val decoded = deferreds.awaitAll().filterNotNull()
        result.addAll(decoded)

        val nextOffset = if (result.size >= unitLimit && !last) {
            offset + unitLimit
        } else {
            null
        }

        Pair(result, nextOffset)
    }

    private fun decodeImageFile(file: File): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, options)
            if (bmp != null) return bmp

            if (file.extension.equals("jxl", ignoreCase = true)) {
                return com.awxkee.jxlcoder.JxlCoder.decode(file.readBytes())
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun extractSlice(source: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap {
        val slice = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val chunkSize = 1000
        var currY = 0
        while (currY < height) {
            val chunkH = minOf(chunkSize, height - currY)
            val safeY = (y + currY).coerceIn(0, maxOf(0, source.height - 1))
            val safeChunkH = minOf(chunkH, maxOf(0, source.height - safeY))
            val safeX = x.coerceIn(0, maxOf(0, source.width - 1))
            val safeW = minOf(width, maxOf(0, source.width - safeX))
            val safeDstY = currY.coerceIn(0, maxOf(0, slice.height - 1))
            val safeDstH = minOf(safeChunkH, maxOf(0, slice.height - safeDstY))

            if (safeChunkH > 0 && safeW > 0 && safeDstH > 0) {
                val buffer = IntArray(width * safeChunkH)
                source.getPixels(buffer, 0, width, safeX, safeY, safeW, safeChunkH)
                slice.setPixels(buffer, 0, width, 0, safeDstY, safeW, safeDstH)
            }
            currY += chunkH
        }
        return slice
    }

    private fun resizeImages(images: List<Bitmap>, widthEnforceType: Int, customWidth: Int): List<Bitmap> {
        if (widthEnforceType == 0 || images.isEmpty()) return images

        val targetWidth = when (widthEnforceType) {
            1 -> images.minOf { it.width }
            2 -> customWidth
            else -> return images
        }

        return images.map { img ->
            if (img.width == targetWidth) {
                img
            } else {
                val ratio = img.height.toDouble() / img.width.toDouble()
                val targetHeight = (ratio * targetWidth).toInt()
                if (targetHeight <= 0) return@map img

                if (img.height <= 30000) {
                    val resized = Bitmap.createScaledBitmap(img, targetWidth, targetHeight, true)
                    if (resized != img) {
                        img.recycle()
                    }
                    resized
                } else {
                    val resized = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    val maxSrcChunk = 20000
                    var srcY = 0
                    while (srcY < img.height) {
                        val srcChunkH = minOf(maxSrcChunk, img.height - srcY)
                        val dstY = ((srcY.toDouble() / img.height) * targetHeight).toInt()
                        val dstYEnd = (((srcY + srcChunkH).toDouble() / img.height) * targetHeight).toInt().coerceAtMost(targetHeight)
                        val dstChunkH = dstYEnd - dstY
                        if (dstChunkH > 0) {
                            val srcChunk = extractSlice(img, 0, srcY, img.width, srcChunkH)
                            val scaledChunk = Bitmap.createScaledBitmap(srcChunk, targetWidth, dstChunkH, true)
                            if (scaledChunk != srcChunk) srcChunk.recycle()

                            var cY = 0
                            val cChunkSize = 1000
                            while (cY < dstChunkH) {
                                val cH = minOf(cChunkSize, dstChunkH - cY)
                                val safeCY = cY.coerceIn(0, maxOf(0, scaledChunk.height - 1))
                                val safeCH = minOf(cH, maxOf(0, scaledChunk.height - safeCY))
                                val safeDstY = (dstY + cY).coerceIn(0, maxOf(0, resized.height - 1))
                                val safeDstCH = minOf(safeCH, maxOf(0, resized.height - safeDstY))

                                if (safeCH > 0 && safeDstCH > 0) {
                                    val buf = IntArray(targetWidth * safeDstCH)
                                    scaledChunk.getPixels(buf, 0, targetWidth, 0, safeCY, targetWidth, safeDstCH)
                                    resized.setPixels(buf, 0, targetWidth, 0, safeDstY, targetWidth, safeDstCH)
                                }
                                cY += cH
                            }
                            scaledChunk.recycle()
                        }
                        srcY += srcChunkH
                    }
                    img.recycle()
                    resized
                }
            }
        }
    }

    private fun combineImages(images: List<Bitmap>): Bitmap {
        val maxWidth = images.maxOf { it.width }
        val totalHeight = images.sumOf { it.height }

        val combined = Bitmap.createBitmap(maxWidth, totalHeight, Bitmap.Config.ARGB_8888)

        val maxChunkH = 1000
        val buffer = IntArray(maxWidth * maxChunkH)

        var currentY = 0
        for (img in images) {
            val w = img.width
            val h = img.height
            var imgY = 0
            while (imgY < h) {
                val chunkH = minOf(maxChunkH, h - imgY)
                val safeImgY = imgY.coerceIn(0, maxOf(0, h - 1))
                val safeChunkH = minOf(chunkH, maxOf(0, h - safeImgY))
                val safeDstY = (currentY + imgY).coerceIn(0, maxOf(0, combined.height - 1))
                val safeDstH = minOf(safeChunkH, maxOf(0, combined.height - safeDstY))
                val safeW = minOf(w, maxWidth)

                if (safeChunkH > 0 && safeDstH > 0 && safeW > 0) {
                    if (w < maxWidth) {
                        buffer.fill(Color.WHITE, 0, maxWidth * safeDstH)
                    }
                    img.getPixels(buffer, 0, maxWidth, 0, safeImgY, safeW, safeDstH)
                    combined.setPixels(buffer, 0, maxWidth, 0, safeDstY, safeW, safeDstH)
                }
                imgY += chunkH
            }
            currentY += h
            img.recycle()
        }
        return combined
    }

    private fun splitImage(
        canvas: VirtualCanvas,
        splitHeight: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanStep: Int,
        splitMode: Int
    ): List<Bitmap> {
        val maxHeight = canvas.height
        val maxWidth = canvas.width
        val result = mutableListOf<Bitmap>()

        if (splitMode == 3) {
            var splitOffset = 0
            var i = 0
            while (i < canvas.images.size) {
                var chunkH = 0
                val startI = i
                while (i < canvas.images.size) {
                    val imgH = canvas.images[i].height
                    if (chunkH + imgH <= splitHeight) {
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
                    val slice = canvas.extractSlice(0, splitOffset, maxWidth, chunkH)
                    result.add(slice)
                    splitOffset += chunkH
                }
            }
            canvas.recycle()
            return result
        }

        var splitOffset = 0

        while (splitOffset + splitHeight < maxHeight) {
            val newSplitHeight = when (splitMode) {
                1 -> splitHeight
                2 -> adjustSplitLocation2D(
                    canvas = canvas,
                    splitHeight = splitHeight,
                    splitOffset = splitOffset,
                    sensitivity = sensitivity,
                    ignorablePixels = ignorablePixels,
                    scanStep = scanStep
                )
                else -> adjustSplitLocation(
                    canvas = canvas,
                    splitHeight = splitHeight,
                    splitOffset = splitOffset,
                    sensitivity = sensitivity,
                    ignorablePixels = ignorablePixels,
                    scanStep = scanStep
                )
            }

            val slice = canvas.extractSlice(0, splitOffset, maxWidth, newSplitHeight)
            result.add(slice)
            splitOffset += newSplitHeight
        }

        val remainingRows = maxHeight - splitOffset
        if (remainingRows > 0) {
            val slice = canvas.extractSlice(0, splitOffset, maxWidth, remainingRows)
            result.add(slice)
        }

        canvas.recycle()
        return result
    }

    private fun adjustSplitLocation2D(
        canvas: VirtualCanvas,
        splitHeight: Int,
        splitOffset: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanStep: Int
    ): Int {
        val threshold = (255 * (1.0 - (sensitivity / 100.0))).toInt().coerceAtLeast(5)
        val maxHeight = canvas.height
        val maxWidth = canvas.width
        val window = 12

        val minH = (0.4 * splitHeight).toInt().coerceAtLeast(1)
        val maxH = (1.3 * splitHeight).toInt().coerceAtMost(maxHeight - splitOffset - 1)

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

        var bestCoarseHeight = splitHeight
        var minCoarsePenalty = Double.MAX_VALUE

        val coarseResults = runBlocking(Dispatchers.Default) {
            coarseCandidates.map { candH ->
                async {
                    val splitRow = splitOffset + candH
                    if (splitRow < window || splitRow >= maxHeight - window) {
                        Pair(candH, Double.MAX_VALUE)
                    } else {
                        val penalty = evaluateRow2DPenalty(
                            canvas = canvas,
                            splitRow = splitRow,
                            window = window,
                            threshold = threshold,
                            ignorablePixels = ignorablePixels,
                            maxWidth = maxWidth,
                            currentMinPenalty = Double.MAX_VALUE
                        )
                        Pair(candH, penalty)
                    }
                }
            }.awaitAll()
        }

        for ((candH, penalty) in coarseResults) {
            if (penalty == 0.0) {
                return candH
            }
            if (penalty < minCoarsePenalty) {
                minCoarsePenalty = penalty
                bestCoarseHeight = candH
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

        val fineResults = runBlocking(Dispatchers.Default) {
            fineCandidates.map { candH ->
                async {
                    val splitRow = splitOffset + candH
                    if (splitRow < window || splitRow >= maxHeight - window) {
                        Pair(candH, Double.MAX_VALUE)
                    } else {
                        val penalty = evaluateRow2DPenalty(
                            canvas = canvas,
                            splitRow = splitRow,
                            window = window,
                            threshold = threshold,
                            ignorablePixels = ignorablePixels,
                            maxWidth = maxWidth,
                            currentMinPenalty = Double.MAX_VALUE
                        )
                        Pair(candH, penalty)
                    }
                }
            }.awaitAll()
        }

        for ((candH, penalty) in fineResults) {
            if (penalty == 0.0) {
                return candH
            }
            if (penalty < minPenalty) {
                minPenalty = penalty
                bestHeight = candH
            }
        }

        if (minPenalty < threshold * 10.0) {
            return bestHeight
        }

        return adjustSplitLocation(
            canvas = canvas,
            splitHeight = splitHeight,
            splitOffset = splitOffset,
            sensitivity = sensitivity,
            ignorablePixels = ignorablePixels,
            scanStep = scanStep
        )
    }

    private fun evaluateRow2DPenalty(
        canvas: VirtualCanvas,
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

        val rowBuffer = getRowBuffer(maxWidth)
        canvas.getPixels(rowBuffer, 0, maxWidth, 0, splitRow, maxWidth, 1)

        var isSolidGutter = true
        val firstLum = getLuminance(rowBuffer[startX])
        for (x in (startX + 1)..endX step 4) {
            val diff = Math.abs(getLuminance(rowBuffer[x]) - firstLum)
            if (diff > threshold) {
                isSolidGutter = false
                break
            }
        }
        if (isSolidGutter) {
            for (x in (startX + 1)..endX) {
                val diff = Math.abs(getLuminance(rowBuffer[x]) - firstLum)
                if (diff > threshold) {
                    isSolidGutter = false
                    break
                }
            }
            if (isSolidGutter) {
                return 0.0
            }
        }

        val winHeight = window * 2 + 1
        val startY = (splitRow - window).coerceIn(0, maxOf(0, canvas.height - winHeight))
        val winBuffer = getWinBuffer(winHeight * maxWidth)
        canvas.getPixels(winBuffer, 0, maxWidth, 0, startY, maxWidth, winHeight)

        val centerRowOffset = window * maxWidth
        var totalPenalty = 0.0

        var prevLum = getLuminance(winBuffer[centerRowOffset + startX])
        for (x in (startX + 1)..endX) {
            val curLum = getLuminance(winBuffer[centerRowOffset + x])
            val diff = Math.abs(curLum - prevLum)
            if (diff > threshold) {
                totalPenalty += (diff - threshold) * 10.0
                if (totalPenalty >= currentMinPenalty) return totalPenalty
            }
            prevLum = curLum
        }

        val xStep = if (maxWidth > 1000) 3 else 2
        for (x in startX..endX step xStep) {
            var prevVertLum = getLuminance(winBuffer[x])
            for (r in 1 until winHeight) {
                val curVertLum = getLuminance(winBuffer[r * maxWidth + x])
                val vDiff = Math.abs(curVertLum - prevVertLum)
                if (vDiff > threshold) {
                    totalPenalty += (vDiff - threshold) * 5.0
                }
                prevVertLum = curVertLum
            }
            if (totalPenalty >= currentMinPenalty) return totalPenalty
        }

        val leftGutterLum = getLuminance(winBuffer[centerRowOffset + startX])
        val rightGutterLum = getLuminance(winBuffer[centerRowOffset + endX])
        val midX = (startX + endX) / 2
        val midLum = getLuminance(winBuffer[centerRowOffset + midX])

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
        canvas: VirtualCanvas,
        splitHeight: Int,
        splitOffset: Int,
        sensitivity: Int,
        ignorablePixels: Int,
        scanStep: Int
    ): Int {
        val threshold = (255 * (1.0 - (sensitivity / 100.0))).toInt()
        var newSplitHeight = splitHeight
        val maxHeight = canvas.height
        val maxWidth = canvas.width
        val lastRow = maxHeight - 1
        var adjustInProgress = true
        var countdown = true

        val rowBuffer = getRowBuffer(maxWidth)

        while (adjustInProgress) {
            adjustInProgress = false
            val splitRow = splitOffset + newSplitHeight
            if (splitRow > lastRow) break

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
        return newSplitHeight
    }

    private inline fun getLuminance(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 77 + g * 150 + b * 29) shr 8
    }

    private suspend fun saveSlicesParallel(
        slices: List<Bitmap>,
        outputFolder: File,
        outputType: String,
        filenameTemplate: String?,
        parentName: String,
        quality: Int,
        startOffset: Int,
        progressWriter: ProgressWriter?
    ): Int = coroutineScope {
        val ext = outputType.removePrefix(".")
        val dateStr = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
        val timeStr = SimpleDateFormat("HHmmss", Locale.ROOT).format(Date())

        val deferreds = slices.mapIndexed { idx, sliceBitmap ->
            val imageIndex = startOffset + idx + 1
            val filename = buildFilename(imageIndex, ext, filenameTemplate, parentName, dateStr, timeStr)
            val outFile = File(outputFolder, filename)

            async(Dispatchers.IO) {
                saveSingleBitmap(sliceBitmap, outFile, outputType, quality)
                progressWriter?.step()
            }
        }

        deferreds.awaitAll()

        // Set sequential timestamps so files maintain strict order when sorted by date
        val baseTime = System.currentTimeMillis() - (slices.size * 1000L)
        slices.indices.forEach { idx ->
            val imageIndex = startOffset + idx + 1
            val filename = buildFilename(imageIndex, ext, filenameTemplate, parentName, dateStr, timeStr)
            val outFile = File(outputFolder, filename)
            if (outFile.exists()) {
                outFile.setLastModified(baseTime + (idx * 1000L))
            }
        }

        slices.forEach { it.recycle() }
        startOffset + slices.size
    }

    private fun saveSingleBitmap(bitmap: Bitmap, file: File, outputType: String, quality: Int) {
        when (outputType.lowercase(Locale.ROOT)) {
            ".bmp" -> MainActivity.saveAsBmp(bitmap, file)
            ".jpg", ".jpeg" -> {
                file.outputStream().buffered().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
                }
            }
            ".webp" -> {
                file.outputStream().buffered().use { out ->
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        if (quality >= 100) {
                            bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out)
                        } else {
                            bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality.coerceIn(1, 100), out)
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        bitmap.compress(Bitmap.CompressFormat.WEBP, quality.coerceIn(1, 100), out)
                    }
                }
            }
            ".avif" -> {
                file.outputStream().buffered().use { out ->
                    val avifFormat = try {
                        Bitmap.CompressFormat.valueOf("AVIF")
                    } catch (_: Exception) {
                        null
                    }
                    if (avifFormat != null) {
                        bitmap.compress(avifFormat, quality.coerceIn(1, 100), out)
                    } else {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
            }
            else -> { // .png
                saveOptimizedPng(bitmap, file)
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

    private fun packZip(sourceDir: File, zipPassword: String? = null): File {
        val zipFile = File(sourceDir.parentFile, "${sourceDir.name}.zip")
        if (zipFile.exists()) zipFile.delete()

        if (zipPassword.isNullOrBlank()) {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                val files = sourceDir.listFiles() ?: arrayOf()
                files.sortWith(NaturalOrderComparator())
                for (file in files) {
                    if (file.isFile) {
                        val entry = ZipEntry(file.name)
                        zos.putNextEntry(entry)
                        file.inputStream().buffered().use { ins ->
                            ins.copyTo(zos)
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

            FileOutputStream(zipFile).use { fos ->
                BufferedOutputStream(fos).use { bos ->
                    for (file in files) {
                        val uncompressedData = file.readBytes()
                        val uncompressedSize = uncompressedData.size.toLong()

                        val crc = java.util.zip.CRC32()
                        crc.update(uncompressedData)
                        val crc32Val = crc.value

                        val baosComp = ByteArrayOutputStream()
                        val deflater = java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true)
                        deflater.setInput(uncompressedData)
                        deflater.finish()
                        val buf = ByteArray(1024)
                        while (!deflater.finished()) {
                            val count = deflater.deflate(buf)
                            baosComp.write(buf, 0, count)
                        }
                        deflater.end()
                        val compressedBytes = baosComp.toByteArray()

                        val encHeader = ByteArray(12)
                        rnd.nextBytes(encHeader)
                        encHeader[11] = ((crc32Val ushr 24) and 0xFFL).toByte()

                        val crypto = ZipCrypto(zipPassword)
                        val encryptedData = ByteArray(12 + compressedBytes.size)
                        for (i in 0 until 12) {
                            encryptedData[i] = crypto.encryptByte(encHeader[i].toInt() and 0xFF).toByte()
                        }
                        for (i in compressedBytes.indices) {
                            encryptedData[12 + i] = crypto.encryptByte(compressedBytes[i].toInt() and 0xFF).toByte()
                        }

                        val compressedSize = encryptedData.size.toLong()
                        val filenameBytes = file.name.toByteArray(Charsets.UTF_8)
                        val dosTime = 0x4B210000L

                        val lfhOffset = currentOffset
                        writeInt(bos, 0x04034b50L) // Signature
                        writeShort(bos, 20) // Version needed (2.0)
                        writeShort(bos, 1) // GPBF (Bit 0 = encrypted)
                        writeShort(bos, 8) // Method = Deflated
                        writeInt(bos, dosTime) // DOS time/date
                        writeInt(bos, crc32Val) // CRC32
                        writeInt(bos, compressedSize) // Encrypted compressed size
                        writeInt(bos, uncompressedSize) // Uncompressed size
                        writeShort(bos, filenameBytes.size) // Filename length
                        writeShort(bos, 0) // Extra field length
                        bos.write(filenameBytes)

                        bos.write(encryptedData)

                        val lfhSize = 30L + filenameBytes.size + compressedSize
                        currentOffset += lfhSize

                        writeInt(cdhBuf, 0x02014b50L) // Signature
                        writeShort(cdhBuf, 20) // Version made by
                        writeShort(cdhBuf, 20) // Version needed
                        writeShort(cdhBuf, 1) // GPBF (encrypted)
                        writeShort(cdhBuf, 8) // Deflated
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
            ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
        }?.sortedWith(NaturalOrderComparator()) ?: listOf()

        if (files.isEmpty()) return sourceDir

        val pdDoc = com.tom_roush.pdfbox.pdmodel.PDDocument()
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
                    imgFile.inputStream().use { ins ->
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

    private fun saveOptimizedPng(bitmap: Bitmap, file: File) {
        val width = bitmap.width
        val height = bitmap.height
        val hasAlpha = bitmap.hasAlpha()
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val bytesPerPixel = if (hasAlpha) 4 else 3
        val rowSize = width * bytesPerPixel
        val rawData = ByteArray(height * (rowSize + 1))

        var rawIdx = 0
        for (y in 0 until height) {
            val rowOffset = y * width
            rawData[rawIdx++] = 1 // Sub filter
            var prevR = 0; var prevG = 0; var prevB = 0; var prevA = 0
            for (x in 0 until width) {
                val p = pixels[rowOffset + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val a = (p ushr 24) and 0xFF

                rawData[rawIdx++] = ((r - prevR) and 0xFF).toByte()
                rawData[rawIdx++] = ((g - prevG) and 0xFF).toByte()
                rawData[rawIdx++] = ((b - prevB) and 0xFF).toByte()
                if (hasAlpha) {
                    rawData[rawIdx++] = ((a - prevA) and 0xFF).toByte()
                    prevA = a
                }
                prevR = r; prevG = g; prevB = b
            }
        }

        val idatCompressor = ByteArrayOutputStream()
        val deflater = java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION)
        try {
            val dos = java.util.zip.DeflaterOutputStream(idatCompressor, deflater)
            dos.write(rawData)
            dos.finish()
            dos.close()
        } finally {
            deflater.end()
        }

        val idatBytes = idatCompressor.toByteArray()

        file.outputStream().buffered().use { out ->
            val dataOut = DataOutputStream(out)
            // PNG signature
            dataOut.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))

            // IHDR chunk
            val ihdr = ByteArrayOutputStream()
            val ihdrDos = DataOutputStream(ihdr)
            ihdrDos.writeInt(width)
            ihdrDos.writeInt(height)
            ihdrDos.writeByte(8) // bit depth
            ihdrDos.writeByte(if (hasAlpha) 6 else 2) // RGBA vs RGB
            ihdrDos.writeByte(0) // compression
            ihdrDos.writeByte(0) // filter
            ihdrDos.writeByte(0) // interlace
            ihdrDos.flush()
            writePngChunk(dataOut, "IHDR", ihdr.toByteArray())

            // IDAT chunk
            writePngChunk(dataOut, "IDAT", idatBytes)

            // IEND chunk
            writePngChunk(dataOut, "IEND", ByteArray(0))
            dataOut.flush()
        }
    }

    private fun writePngChunk(dos: DataOutputStream, type: String, data: ByteArray) {
        dos.writeInt(data.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        dos.write(typeBytes)
        dos.write(data)

        val crc = java.util.zip.CRC32()
        crc.update(typeBytes)
        crc.update(data)
        dos.writeInt(crc.value.toInt())
    }

    private fun createDirectPngImageXObject(
        pdDoc: com.tom_roush.pdfbox.pdmodel.PDDocument,
        pngFile: File
    ): com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject? {
        try {
            val bytes = pngFile.readBytes()
            if (bytes.size < 8) return null
            if (bytes[0] != 0x89.toByte() || bytes[1] != 'P'.code.toByte() ||
                bytes[2] != 'N'.code.toByte() || bytes[3] != 'G'.code.toByte()) {
                return null
            }

            var offset = 8
            var width = 0
            var height = 0
            var bitDepth = 0
            var colorType = 0
            var interlaceMethod = 0

            val idatStreams = ByteArrayOutputStream()

            while (offset + 8 <= bytes.size) {
                val length = ((bytes[offset].toInt() and 0xFF) shl 24) or
                        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                        (bytes[offset + 3].toInt() and 0xFF)
                val typeStr = String(bytes, offset + 4, 4, Charsets.US_ASCII)
                val dataOffset = offset + 8

                if (dataOffset + length > bytes.size) break

                if (typeStr == "IHDR") {
                    width = ((bytes[dataOffset].toInt() and 0xFF) shl 24) or
                            ((bytes[dataOffset + 1].toInt() and 0xFF) shl 16) or
                            ((bytes[dataOffset + 2].toInt() and 0xFF) shl 8) or
                            (bytes[dataOffset + 3].toInt() and 0xFF)
                    height = ((bytes[dataOffset + 4].toInt() and 0xFF) shl 24) or
                            ((bytes[dataOffset + 5].toInt() and 0xFF) shl 16) or
                            ((bytes[dataOffset + 6].toInt() and 0xFF) shl 8) or
                            (bytes[dataOffset + 7].toInt() and 0xFF)
                    bitDepth = bytes[dataOffset + 8].toInt() and 0xFF
                    colorType = bytes[dataOffset + 9].toInt() and 0xFF
                    interlaceMethod = bytes[dataOffset + 12].toInt() and 0xFF
                } else if (typeStr == "IDAT") {
                    idatStreams.write(bytes, dataOffset, length)
                } else if (typeStr == "IEND") {
                    break
                }
                offset += 12 + length
            }

            if (interlaceMethod != 0 || (colorType != 0 && colorType != 2)) {
                return null
            }

            val idatBytes = idatStreams.toByteArray()
            if (idatBytes.isEmpty() || width <= 0 || height <= 0) return null

            val pdStream = com.tom_roush.pdfbox.pdmodel.common.PDStream(
                pdDoc,
                ByteArrayInputStream(idatBytes),
                com.tom_roush.pdfbox.cos.COSName.FLATE_DECODE
            )
            val cosDict = pdStream.cosObject
            cosDict.setItem(com.tom_roush.pdfbox.cos.COSName.TYPE, com.tom_roush.pdfbox.cos.COSName.XOBJECT)
            cosDict.setItem(com.tom_roush.pdfbox.cos.COSName.SUBTYPE, com.tom_roush.pdfbox.cos.COSName.IMAGE)
            cosDict.setInt(com.tom_roush.pdfbox.cos.COSName.WIDTH, width)
            cosDict.setInt(com.tom_roush.pdfbox.cos.COSName.HEIGHT, height)
            cosDict.setInt(com.tom_roush.pdfbox.cos.COSName.BITS_PER_COMPONENT, bitDepth)
            cosDict.setItem(
                com.tom_roush.pdfbox.cos.COSName.COLORSPACE,
                if (colorType == 0) com.tom_roush.pdfbox.cos.COSName.DEVICEGRAY else com.tom_roush.pdfbox.cos.COSName.DEVICERGB
            )

            val decodeParms = com.tom_roush.pdfbox.cos.COSDictionary()
            decodeParms.setInt(com.tom_roush.pdfbox.cos.COSName.PREDICTOR, 15)
            decodeParms.setInt(com.tom_roush.pdfbox.cos.COSName.COLUMNS, width)
            decodeParms.setInt(com.tom_roush.pdfbox.cos.COSName.COLORS, if (colorType == 2) 3 else 1)
            decodeParms.setInt(com.tom_roush.pdfbox.cos.COSName.BITS_PER_COMPONENT, bitDepth)

            cosDict.setItem(com.tom_roush.pdfbox.cos.COSName.DECODE_PARMS, decodeParms)

            return com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject(pdStream, null)
        } catch (_: Exception) {
            return null
        }
    }
}
