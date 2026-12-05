package com.astral.stitchapp

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.documentfile.provider.DocumentFile
import java.util.zip.ZipInputStream
import com.astral.stitchapp.ui.theme.AstralStitchTheme
import com.astral.stitchapp.ui.theme.ModernProgressBar
import com.astral.stitchapp.ui.theme.SectionCard
import com.astral.stitchapp.ui.theme.StatusBadge
import com.astral.stitchapp.rawloader.BatoEngine
import com.astral.stitchapp.rawloader.MangaGoSyncManager
import com.astral.stitchapp.rawloader.KaganeSyncManager
import com.astral.stitchapp.rawloader.PatchManager
import com.astral.stitchapp.rawloader.Patch
import com.astral.stitchapp.rawloader.WebtoonsApi
import com.astral.stitchapp.rawloader.WebtoonsSession
import com.astral.stitchapp.rawloader.WebtoonsChapter
import com.astral.stitchapp.rawloader.WebtoonsSeriesInfo
import com.astral.stitchapp.rawloader.BilibiliApi
import com.astral.stitchapp.rawloader.BilibiliSession
import com.astral.stitchapp.rawloader.BilibiliChapter
import com.astral.stitchapp.rawloader.BilibiliSeriesInfo
import com.astral.stitchapp.rawloader.BilibiliQrData
import com.astral.stitchapp.rawloader.BilibiliQrPollStatus
import com.astral.stitchapp.rawloader.KuaikanApi
import com.astral.stitchapp.rawloader.KuaikanSession
import com.astral.stitchapp.rawloader.KuaikanChapter
import com.astral.stitchapp.rawloader.KuaikanSeriesInfo
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import com.astral.stitchapp.rawloader.GeckoCookieExtractor
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.cos.COSName

val PauseIcon: ImageVector
    get() {
        if (_pauseIcon != null) return _pauseIcon!!
        _pauseIcon = ImageVector.Builder(
            name = "Pause",
            defaultWidth = 24.0.dp,
            defaultHeight = 24.0.dp,
            viewportWidth = 24.0f,
            viewportHeight = 24.0f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6.0f, 19.0f)
                horizontalLineToRelative(4.0f)
                verticalLineTo(5.0f)
                horizontalLineTo(6.0f)
                verticalLineToRelative(14.0f)
                close()
                moveTo(14.0f, 5.0f)
                verticalLineToRelative(14.0f)
                horizontalLineToRelative(4.0f)
                verticalLineTo(5.0f)
                horizontalLineToRelative(-4.0f)
                close()
            }
        }.build()
        return _pauseIcon!!
    }
private var _pauseIcon: ImageVector? = null

enum class PackagingOption {
    FOLDER, ZIP, PDF
}

data class Template(val name: String, val settings: JSONObject)

object TemplateManager {
    fun load(context: Context): List<Template> {
        val prefs = context.getSharedPreferences("stitch_templates", Context.MODE_PRIVATE)
        val set = prefs.getStringSet("templates", setOf()) ?: setOf()
        return set.mapNotNull {
            try {
                val json = JSONObject(it)
                Template(json.getString("name"), json.getJSONObject("settings"))
            } catch (e: Exception) { null }
        }.sortedBy { it.name }
    }

    fun save(context: Context, name: String, settings: JSONObject) {
        val prefs = context.getSharedPreferences("stitch_templates", Context.MODE_PRIVATE)
        val set = prefs.getStringSet("templates", mutableSetOf())!!.toMutableSet()
        set.removeIf {
            try { JSONObject(it).getString("name") == name } catch(e:Exception){false}
        }
        val tObj = JSONObject().apply {
            put("name", name)
            put("settings", settings)
        }
        set.add(tObj.toString())
        prefs.edit().putStringSet("templates", set).apply()
    }

    fun delete(context: Context, name: String) {
        val prefs = context.getSharedPreferences("stitch_templates", Context.MODE_PRIVATE)
        val set = prefs.getStringSet("templates", mutableSetOf())!!.toMutableSet()
        set.removeIf {
            try { JSONObject(it).getString("name") == name } catch(e:Exception){false}
        }
        prefs.edit().putStringSet("templates", set).apply()
    }
}

class MainActivity : ComponentActivity() {
    companion object {
        @JvmStatic
        fun saveAsBmp(bitmap: Bitmap, file: File) {
            val width = bitmap.width
            val height = bitmap.height
            val headerSize = 54
            val imageSize = width.toLong() * height.toLong() * 4L
            val fileSize = headerSize + imageSize

            val headerBuffer = java.nio.ByteBuffer.allocate(headerSize)
            headerBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)

            // BMP Header
            headerBuffer.put(0x42.toByte()); headerBuffer.put(0x4D.toByte()) // "BM"
            headerBuffer.putInt(fileSize.toInt())
            headerBuffer.putInt(0) // Reserved
            headerBuffer.putInt(headerSize) // Offset

            // DIB Header
            headerBuffer.putInt(40) // Header size
            headerBuffer.putInt(width)
            headerBuffer.putInt(-height) // Negative height for top-down
            headerBuffer.putShort(1.toShort()) // Planes
            headerBuffer.putShort(32.toShort()) // BitCount
            headerBuffer.putInt(0) // Compression (BI_RGB)
            headerBuffer.putInt(imageSize.toInt())
            headerBuffer.putInt(0); headerBuffer.putInt(0)
            headerBuffer.putInt(0); headerBuffer.putInt(0)

            file.outputStream().buffered(65536).use { out ->
                out.write(headerBuffer.array())

                val chunkRows = minOf(256, maxOf(1, height))
                val chunkPixels = IntArray(width * chunkRows)
                val chunkByteBuffer = java.nio.ByteBuffer.allocate(width * chunkRows * 4)
                chunkByteBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)

                var y = 0
                while (y < height) {
                    val rows = minOf(chunkRows, height - y)
                    val pixelCount = width * rows
                    bitmap.getPixels(chunkPixels, 0, width, 0, y, width, rows)
                    chunkByteBuffer.clear()
                    chunkByteBuffer.asIntBuffer().put(chunkPixels, 0, pixelCount)
                    out.write(chunkByteBuffer.array(), 0, pixelCount * 4)
                    y += rows
                }
            }
        }

        @JvmStatic
        fun convertWebpToPng(path: String): Boolean {
            val file = File(path)
            if (!file.exists()) return false
            return try {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                if (bitmap != null) {
                    val pngFile = File(file.parent, file.nameWithoutExtension + ".png")
                    pngFile.outputStream().use { outs ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outs)
                    }
                    bitmap.recycle()
                    true
                } else {
                    false
                }
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
        }

        @JvmStatic
        fun convertAvifToPng(path: String): Boolean {
            val file = File(path)
            if (!file.exists()) return false
            return try {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                if (bitmap != null) {
                    val pngFile = File(file.parent, file.nameWithoutExtension + ".png")
                    pngFile.outputStream().use { outs ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outs)
                    }
                    bitmap.recycle()
                    true
                } else {
                    false
                }
            } catch (e: Exception) {
                e.printStackTrace()
                false
            }
        }

        @JvmStatic
        fun isFakeJpg(context: Context, uri: Uri): Boolean {
             return try {
                 context.contentResolver.openInputStream(uri)?.use { ins ->
                     val header = ByteArray(32)
                     val read = ins.read(header)
                     if (read < 2) return false
                     val headerStr = String(header, 0, read, Charsets.US_ASCII)
                     val isWebp = (read >= 12 && headerStr.startsWith("RIFF") && headerStr.substring(8, 12) == "WEBP")
                     val isFakeJpg = headerStr.contains("Fake jpg")
                     val isAvif = (read >= 12 && headerStr.substring(4, 12) == "ftypavif")
                     val isJxl = (read >= 2 && header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) ||
                             (read >= 12 && (headerStr.substring(4, 8) == "JXL " || headerStr.contains("ftypjxl")))
                     isFakeJpg || isWebp || isAvif || isJxl
                 } ?: false
             } catch (e: Exception) {
                 false
             }
        }

        @JvmStatic
        fun isWebpOrFakeJpg(context: Context, uri: Uri): Boolean {
             return isFakeJpg(context, uri)
        }

        @JvmStatic
        fun extractFromZip(context: Context, zipUri: Uri, destDir: File) {
            context.contentResolver.openInputStream(zipUri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val name = entry.name
                            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                            val isImage = ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
                            if (isImage) {
                                val fileName = name.substringAfterLast('/')
                                val baseName = fileName.substringBeforeLast('.')
                                val isJpg = ext in setOf("jpg", "jpeg", "jfif")

                                val tempFile = File(destDir, "temp_$fileName")
                                tempFile.outputStream().use { outs -> zis.copyTo(outs) }

                                if (isJpg) {
                                    val header = ByteArray(32)
                                    val read = try {
                                        tempFile.inputStream().use { it.read(header) }
                                    } catch (_: Exception) { 0 }
                                    val headerStr = if (read >= 12) String(header, 0, read, Charsets.US_ASCII) else ""
                                    val isWebp = headerStr.length >= 12 && headerStr.startsWith("RIFF") && headerStr.substring(8, 12) == "WEBP"
                                    val isFakeJpg = headerStr.contains("Fake jpg")
                                    val isAvif = headerStr.length >= 12 && headerStr.substring(4, 12) == "ftypavif"
                                    val isJxl = (read >= 2 && header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) ||
                                            (read >= 12 && (headerStr.substring(4, 8) == "JXL " || headerStr.contains("ftypjxl")))

                                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    BitmapFactory.decodeFile(tempFile.absolutePath, options)
                                    val actualMime = options.outMimeType

                                    if (isFakeJpg || isWebp || isAvif || isJxl || actualMime == "image/webp" || actualMime == "image/avif" || actualMime == "image/jxl") {
                                        val targetExt = if (isJxl || actualMime == "image/jxl") "jxl" else "webp"
                                        val targetFile = File(destDir, "$baseName.$targetExt")
                                        tempFile.renameTo(targetFile)
                                    } else {
                                        val targetFile = File(destDir, fileName)
                                        tempFile.renameTo(targetFile)
                                    }
                                } else {
                                    val targetFile = File(destDir, fileName)
                                    tempFile.renameTo(targetFile)
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }

        @JvmStatic
        fun extractFromPdf(context: Context, pdfUri: Uri, destDir: File) {
            val tempFile = File(context.cacheDir, "temp_render_input.pdf")
            if (tempFile.exists()) {
                try { tempFile.delete() } catch (_: Exception) {}
            }

            try {
                context.contentResolver.openInputStream(pdfUri)?.use { ins ->
                    tempFile.outputStream().use { outs ->
                        ins.copyTo(outs)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                return
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                return
            }

            PDFBoxResourceLoader.init(context)
            var document: PDDocument? = null
            try {
                document = PDDocument.load(tempFile)
                var imageIndex = 1
                for (page in document.pages) {
                    val resources = page.resources
                    for (xObjectName in resources.xObjectNames) {
                        val xObject = resources.getXObject(xObjectName)
                        if (xObject is PDImageXObject) {
                            val bitmap: Bitmap = xObject.image
                            val fileName = String.format(java.util.Locale.ROOT, "page_%04d.png", imageIndex++)
                            val targetFile = File(destDir, fileName)
                            targetFile.outputStream().use { outs ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, outs)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try { document?.close() } catch (e: Exception) {}
                try { tempFile.delete() } catch (e: Exception) {}
            }
        }

        @JvmStatic
        fun processOutput(finalFile: File, outputType: String, packaging: PackagingOption, quality: Int = 100, pdfPassword: String? = null, zipPassword: String? = null): File {
            var resultFile = finalFile
            if ((outputType == ".webp" || outputType == ".avif") && resultFile.isDirectory) {
                resultFile.listFiles()?.forEach { f ->
                    if (f.isFile && f.extension.equals("bmp", ignoreCase = true)) {
                        val bitmap = BitmapFactory.decodeFile(f.absolutePath)
                        if (bitmap != null) {
                            val outFile = File(f.parent, f.nameWithoutExtension + outputType)
                            when (outputType.lowercase(Locale.ROOT)) {
                                ".webp" -> {
                                    outFile.outputStream().use { out ->
                                        if (Build.VERSION.SDK_INT >= 30) {
                                            if (quality == 100) {
                                                bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out)
                                            } else {
                                                bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
                                            }
                                        } else {
                                            @Suppress("DEPRECATION")
                                            bitmap.compress(Bitmap.CompressFormat.WEBP, quality, out)
                                        }
                                    }
                                }
                                ".avif" -> {
                                    outFile.outputStream().buffered().use { out ->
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
                            }
                            bitmap.recycle()
                            f.delete()
                        }
                    }
                }
            }

            if (resultFile.isDirectory && packaging != PackagingOption.FOLDER) {
                val packedPath = SmartStitcher.packArchive(resultFile.absolutePath, packaging.name, pdfPassword, zipPassword, quality)
                resultFile = File(packedPath)
            }

            return resultFile
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            PDFBoxResourceLoader.init(applicationContext)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        setContent {
            val prefs = getSharedPreferences("app_settings", MODE_PRIVATE)
            val isDarkTheme = remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }

            AstralStitchTheme(darkTheme = isDarkTheme.value) {
                MainScreen(
                    isDarkTheme = isDarkTheme.value,
                    onThemeChange = { isDark ->
                        isDarkTheme.value = isDark
                        prefs.edit().putBoolean("dark_mode", isDark).apply()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(isDarkTheme: Boolean, onThemeChange: (Boolean) -> Unit) {
    val titles = listOf("Local", "Rawloader", "Manual")
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { titles.size })
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var availableTemplates by remember { mutableStateOf(TemplateManager.load(context)) }

    var availableStorageBytes by remember { mutableLongStateOf(context.filesDir.usableSpace) }
    LaunchedEffect(Unit) {
        while (isActive) {
            availableStorageBytes = context.filesDir.usableSpace
            delay(2000)
        }
    }

    val threeGBInBytes = 3L * 1024L * 1024L * 1024L
    if (availableStorageBytes < threeGBInBytes) {
        LowStorageDialog(availableStorageBytes = availableStorageBytes)
    }

    fun refreshTemplates() {
        availableTemplates = TemplateManager.load(context)
    }

    if (showSettings) {
        SettingsScreen(
            onDismiss = { showSettings = false },
            isDarkTheme = isDarkTheme,
            onThemeChange = onThemeChange,
            onTemplatesImported = { refreshTemplates() }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                shadowElevation = 2.dp
            ) {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "AstralStitch",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                )
                                StatusBadge(
                                    text = "v1.6.0",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { showSettings = true }) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings")
                            }
                        }
                    )
                    TabRow(
                        selectedTabIndex = pagerState.currentPage,
                        containerColor = Color.Transparent
                    ) {
                        titles.forEachIndexed { index, title ->
                            val isSelected = pagerState.currentPage == index
                            Tab(
                                selected = isSelected,
                                onClick = {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                },
                                text = {
                                    Text(
                                        text = title,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 2,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) { page ->
            when (page) {
                0 -> StitchTab(
                    availableTemplates = availableTemplates,
                    onRefreshTemplates = { refreshTemplates() }
                )
                1 -> BatoTab(
                    availableTemplates = availableTemplates,
                    onRefreshTemplates = { refreshTemplates() },
                    showSettings = showSettings
                )
                else -> ManualTab()
            }
        }
    }
}

@Composable
fun CookieWebViewDialog(
    url: String,
    onDismiss: () -> Unit,
    onCookiesCaptured: (String) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Column(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.userAgentString = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                    val reqUrl = request?.url?.toString() ?: return false
                                    if (reqUrl.startsWith("http://") || reqUrl.startsWith("https://")) {
                                        return false
                                    }
                                    return try {
                                        val intent = android.content.Intent.parseUri(reqUrl, android.content.Intent.URI_INTENT_SCHEME)
                                        val ctx = view?.context ?: return true
                                        if (intent.resolveActivity(ctx.packageManager) != null) {
                                            ctx.startActivity(intent)
                                        } else {
                                            val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                            if (!fallbackUrl.isNullOrEmpty()) {
                                                view?.loadUrl(fallbackUrl)
                                            }
                                        }
                                        true
                                    } catch (e: Exception) {
                                        true
                                    }
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    val newWebView = WebView(view!!.context)
                                    newWebView.settings.javaScriptEnabled = true
                                    newWebView.settings.domStorageEnabled = true
                                    newWebView.settings.userAgentString = view.settings.userAgentString
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(newWebView, true)

                                    newWebView.webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(v: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                            val popupUrl = request?.url?.toString() ?: return false
                                            if (popupUrl.startsWith("http://") || popupUrl.startsWith("https://")) {
                                                view.loadUrl(popupUrl)
                                                return true
                                            }
                                            return try {
                                                val intent = android.content.Intent.parseUri(popupUrl, android.content.Intent.URI_INTENT_SCHEME)
                                                val ctx = v?.context ?: return true
                                                if (intent.resolveActivity(ctx.packageManager) != null) {
                                                    ctx.startActivity(intent)
                                                } else {
                                                    val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                                    if (!fallbackUrl.isNullOrEmpty()) {
                                                        view.loadUrl(fallbackUrl)
                                                    }
                                                }
                                                true
                                            } catch (e: Exception) {
                                                true
                                            }
                                        }

                                        override fun onPageStarted(v: WebView?, popupUrl: String?, favicon: android.graphics.Bitmap?) {
                                            super.onPageStarted(v, popupUrl, favicon)
                                        }
                                    }

                                    val transport = resultMsg?.obj as? WebView.WebViewTransport
                                    if (transport != null) {
                                        transport.webView = newWebView
                                        resultMsg.sendToTarget()
                                    }
                                    return true
                                }
                            }
                            loadUrl(url)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(0.8f).height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                "Close",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                val cookieManager = CookieManager.getInstance()
                                val cookies = cookieManager.getCookie(url)
                                if (cookies != null) {
                                    onCookiesCaptured(cookies)
                                }
                                onDismiss()
                            },
                            modifier = Modifier.weight(1.4f).height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text(
                                "Capture Cookies & Close",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LowStorageDialog(availableStorageBytes: Long) {
    val availableGB = availableStorageBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    val formattedGB = String.format(Locale.US, "%.2f", availableGB)

    Dialog(
        onDismissRequest = { /* Non-dismissible */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Peringatan Penyimpanan! ⚠️",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Sisa ruang penyimpanan perangkat Anda kurang dari 3 GB (Tersedia: $formattedGB GB).\n\nSilakan bebaskan ruang penyimpanan hingga lebih dari 3 GB untuk melanjutkan penggunaan aplikasi AstralStitch.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun DonationDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Terbantu dengan aplikasi ini? 🚀",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Kalau aplikasi ini bikin kerjaan atau hobi kamu jadi lebih mudah, yuk apresiasi pengembangannya.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://parlor.astralscans.site/donasi.html"))
                        context.startActivity(intent)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) {
                    Text("Donasi ❤️", color = Color.White)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tutup")
                }
            }
        }
    }
}

fun checkAndShowDonationPopup(context: Context, onShow: () -> Unit) {
    val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    val currentTime = System.currentTimeMillis()
    if (!prefs.contains("last_donation_popup_time")) {
        prefs.edit().putLong("last_donation_popup_time", currentTime).apply()
        onShow()
        return
    }
    val lastShowTime = prefs.getLong("last_donation_popup_time", currentTime)
    val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
    if (currentTime - lastShowTime >= sevenDaysMs) {
        prefs.edit().putLong("last_donation_popup_time", currentTime).apply()
        onShow()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onDismiss: () -> Unit,
    isDarkTheme: Boolean,
    onThemeChange: (Boolean) -> Unit,
    onTemplatesImported: () -> Unit
) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)

    var soundEnabled by remember { mutableStateOf(prefs.getBoolean("sound_enabled", true)) }
    var chooseZip by remember { mutableStateOf(prefs.getBoolean("choose_zip", false)) }
    var choosePdf by remember { mutableStateOf(prefs.getBoolean("choose_pdf", false)) }
    var maxConcurrent by remember { mutableIntStateOf(prefs.getInt("max_concurrent_tasks", 1)) }
    var defaultOutputUri by remember { mutableStateOf(prefs.getString("default_output_uri", null)) }
    var installedPatches by remember { mutableStateOf(PatchManager.loadAll(context)) }

    val pickDefaultOutput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            defaultOutputUri = uri.toString()
            prefs.edit().putString("default_output_uri", uri.toString()).apply()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val tmplPrefs = context.getSharedPreferences("stitch_templates", android.content.Context.MODE_PRIVATE)
            val set = tmplPrefs.getStringSet("templates", setOf()) ?: setOf()
            val exportList = JSONArray()
            set.forEach { exportList.put(JSONObject(it)) }
            try {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(exportList.toString(2).toByteArray())
                }
                Toast.makeText(context, "Templates Exported!", Toast.LENGTH_SHORT).show()
            } catch(e:Exception) {
                Toast.makeText(context, "Export Failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { ins ->
                    val jsonStr = ins.bufferedReader().readText()
                    val jsonArr = JSONArray(jsonStr)
                    val tmplPrefs = context.getSharedPreferences("stitch_templates", android.content.Context.MODE_PRIVATE)
                    val currentSet = tmplPrefs.getStringSet("templates", mutableSetOf())!!.toMutableSet()
                    var added = 0
                    for(i in 0 until jsonArr.length()) {
                        val obj = jsonArr.getJSONObject(i)
                        if(obj.has("name") && obj.has("settings")) {
                            val name = obj.getString("name")
                            currentSet.removeIf { JSONObject(it).getString("name") == name }
                            currentSet.add(obj.toString())
                            added++
                        }
                    }
                    tmplPrefs.edit().putStringSet("templates", currentSet).apply()
                    Toast.makeText(context, "Imported $added templates!", Toast.LENGTH_SHORT).show()
                    onTemplatesImported()
                }
            } catch(e:Exception) {
                Toast.makeText(context, "Import Failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val patchImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val patch = PatchManager.importFromUri(context, uri)
            if (patch != null) {
                installedPatches = PatchManager.loadAll(context)
                Toast.makeText(context, "Patch imported: ${patch.name}", Toast.LENGTH_SHORT).show()
                onTemplatesImported()
            } else {
                Toast.makeText(context, "Failed to import patch (.asp)", Toast.LENGTH_LONG).show()
            }
        }
    }

    var cacheSize by remember { mutableStateOf("Calculating...") }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val sizeBytes = context.cacheDir.walkTopDown().filter { it.isFile }.map { it.length() }.sum()
            val mb = sizeBytes / (1024.0 * 1024.0)
            withContext(Dispatchers.Main) {
                cacheSize = "%.2f MB".format(mb)
            }
        }
    }

    var patchesExpanded by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 3.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close Settings")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Appearance & Alerts
                    SectionCard(title = "Appearance & Alerts") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Dark Mode", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Switch light / dark theme",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = isDarkTheme, onCheckedChange = onThemeChange)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Notification Sound", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Play chime when tasks complete",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = soundEnabled, onCheckedChange = {
                                soundEnabled = it
                                prefs.edit().putBoolean("sound_enabled", it).apply()
                            })
                        }
                    }

                    // 2. Local Input & Performance
                    SectionCard(title = "Local Input & Performance") {
                        Text(
                            "Input Source Type",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val currentInputMode = when {
                                chooseZip -> "ZIP"
                                choosePdf -> "PDF"
                                else -> "Folder"
                            }
                            listOf("Folder", "ZIP", "PDF").forEach { mode ->
                                FilterChip(
                                    selected = currentInputMode == mode,
                                    onClick = {
                                        chooseZip = (mode == "ZIP")
                                        choosePdf = (mode == "PDF")
                                        prefs.edit()
                                            .putBoolean("choose_zip", chooseZip)
                                            .putBoolean("choose_pdf", choosePdf)
                                            .apply()
                                    },
                                    label = {
                                        Text(
                                            mode,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Concurrent Local Tasks", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Max simultaneous ZIP/Folder jobs (1–10)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusBadge(
                                text = "${maxConcurrent}x",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Slider(
                            value = maxConcurrent.coerceIn(1, 10).toFloat(),
                            onValueChange = { v ->
                                val c = v.toInt().coerceIn(1, 10)
                                maxConcurrent = c
                                prefs.edit().putInt("max_concurrent_tasks", c).apply()
                            },
                            valueRange = 1f..10f,
                            steps = 8,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 2, 4, 6, 10).forEach { count ->
                                val isSelected = maxConcurrent == count
                                OutlinedButton(
                                    onClick = {
                                        maxConcurrent = count
                                        prefs.edit().putInt("max_concurrent_tasks", count).apply()
                                    },
                                    modifier = Modifier.weight(1f).height(34.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(0.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                ) {
                                    Text("$count", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        var hasDirectAccess by remember { mutableStateOf(StorageHelper.hasAllFilesAccess(context)) }
                        val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
                        DisposableEffect(lifecycleOwner) {
                            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                    hasDirectAccess = StorageHelper.hasAllFilesAccess(context)
                                }
                            }
                            lifecycleOwner.lifecycle.addObserver(observer)
                            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Direct Storage (Zero-Copy)", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (hasDirectAccess) "Instant save without copying from cache" else "Grant All Files Access for instant save",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (hasDirectAccess) {
                                StatusBadge(
                                    text = "Active",
                                    containerColor = Color(0xFF16A34A).copy(alpha = 0.16f),
                                    contentColor = Color(0xFF22C55E)
                                )
                            } else {
                                FilledTonalButton(
                                    onClick = { StorageHelper.openAllFilesAccessSettings(context) },
                                    modifier = Modifier.height(34.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                                ) {
                                    Text("Enable", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }

                    // 3. Custom Patches (Collapsible)
                    SectionCard(
                        title = "Custom Patches (.asp)",
                        subtitle = "${installedPatches.size} installed",
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalButton(
                                    onClick = { patchImportLauncher.launch(arrayOf("*/*")) },
                                    modifier = Modifier.height(34.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                ) {
                                    Text("Import", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                                if (installedPatches.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = { patchesExpanded = !patchesExpanded },
                                        modifier = Modifier.height(34.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            if (patchesExpanded) "Hide ▲" else "View ▼",
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    ) {
                        if (installedPatches.isEmpty()) {
                            Text(
                                "No custom patches installed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (patchesExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                installedPatches.forEach { patch ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    patch.name,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "Type: ${patch.type}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                OutlinedButton(
                                                    onClick = { patchImportLauncher.launch(arrayOf("*/*")) },
                                                    modifier = Modifier.height(32.dp),
                                                    shape = RoundedCornerShape(8.dp),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                ) {
                                                    Text("Update", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                                }
                                                IconButton(
                                                    onClick = {
                                                        PatchManager.deletePatch(context, patch.id)
                                                        installedPatches = PatchManager.loadAll(context)
                                                        Toast.makeText(context, "Patch deleted", Toast.LENGTH_SHORT).show()
                                                        onTemplatesImported()
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Close,
                                                        contentDescription = "Delete Patch",
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Storage & Templates
                    SectionCard(title = "Storage & Templates") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("App Cache", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    cacheSize,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    context.cacheDir.deleteRecursively()
                                    cacheSize = "0.00 MB"
                                    Toast.makeText(context, "Cache Cleared", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.height(36.dp),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                            ) {
                                Text("Clear Cache", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { exportLauncher.launch("stitch_templates.json") },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("Export Templates", fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { importLauncher.launch(arrayOf("application/json")) },
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("Import Templates", fontSize = 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // Footer actions
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://parlor.astralscans.site/donasi.html"))
                            context.startActivity(intent)
                        },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Text("Donate ❤️", fontSize = 13.sp, color = Color.White, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Text("Done", fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StitchSettingsUI(
    splitHeight: String, onSplitH: (String)->Unit,
    outputType: String, onOutT: (String)->Unit,
    customFileName: String, onFileN: (String)->Unit,
    widthEnforce: Int, onWidthEn: (Int)->Unit,
    customWidth: String, onCustW: (String)->Unit,
    sensitivity: String, onSens: (String)->Unit,
    ignorable: String, onIgn: (String)->Unit,
    scanStep: String, onScan: (String)->Unit,
    packaging: PackagingOption, onPack: (PackagingOption)->Unit,
    splitMode: Int, onSplitMode: (Int)->Unit,
    lowRam: Boolean, onLowRam: (Boolean)->Unit,
    quality: Int, onQuality: (Int)->Unit,
    pdfPassword: String = "", onPdfPass: (String)->Unit = {},
    zipPassword: String = "", onZipPass: (String)->Unit = {},
    skipStitching: Boolean = false, onSkipStitching: (Boolean)->Unit = {},
    preCheckManual: Boolean = false, onPreCheckManual: (Boolean)->Unit = {},
    showPreCheckManual: Boolean = false, preCheckManualEnabled: Boolean = true,
    currentTemplate: Template?,
    availableTemplates: List<Template>,
    onLoadTemplate: (Template?) -> Unit,
    onSaveTemplate: (String) -> Unit,
    onDeleteTemplate: (Template) -> Unit
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var newTemplateName by remember { mutableStateOf("") }
    var expandedTemplates by remember { mutableStateOf(false) }
    var expandedMode by remember { mutableStateOf(false) }
    var expandedAdvanced by remember { mutableStateOf(false) }

    val modeText = when (splitMode) {
        1 -> "Direct (Fixed)"
        2 -> "Super Smart"
        3 -> "Manganism"
        else -> "Smart (Legacy)"
    }

    val widthSummary = when (widthEnforce) {
        0 -> "Original"
        1 -> "Min Width"
        else -> "${customWidth}px"
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Core Stitching & Output Card
        SectionCard(title = "Stitching & Output") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1.1f)) {
                    OutlinedButton(
                        onClick = { expandedMode = true },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Text(
                                "Stitch Mode",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                modeText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    DropdownMenu(expanded = expandedMode, onDismissRequest = { expandedMode = false }) {
                        DropdownMenuItem(text = { Text("Super Smart") }, onClick = { onSplitMode(2); expandedMode = false })
                        DropdownMenuItem(text = { Text("Smart (Legacy)") }, onClick = { onSplitMode(0); expandedMode = false })
                        DropdownMenuItem(text = { Text("Direct (Fixed)") }, onClick = { onSplitMode(1); expandedMode = false })
                        DropdownMenuItem(text = { Text("Manganism") }, onClick = { onSplitMode(3); expandedMode = false })
                    }
                }

                OutlinedTextField(
                    value = splitHeight,
                    onValueChange = { onSplitH(it.filter { ch -> ch.isDigit() }) },
                    label = { Text("Split Height (px)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Width Enforcement",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val widthLabels = listOf(0 to "Original", 1 to "Min", 2 to "Custom")
                    widthLabels.forEach { (w, lbl) ->
                        FilterChip(
                            selected = widthEnforce == w,
                            onClick = { onWidthEn(w) },
                            label = { Text(lbl, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                if (widthEnforce == 2) {
                    OutlinedTextField(
                        value = customWidth,
                        onValueChange = { onCustW(it.filter { ch -> ch.isDigit() }) },
                        label = { Text("Custom Width (px)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Output Format",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    listOf(".png", ".jpg", ".webp", ".avif").forEach { t ->
                        FilterChip(
                            selected = outputType == t,
                            onClick = { onOutT(t) },
                            label = { Text(t.uppercase(Locale.ROOT).removePrefix("."), maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }

            if (outputType == ".jpg" || outputType == ".webp" || outputType == ".avif") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Quality",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusBadge(
                            text = "$quality%",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Slider(
                        value = quality.toFloat(),
                        onValueChange = { onQuality(it.toInt()) },
                        valueRange = 50f..100f,
                        steps = 49
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Packaging",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PackagingOption.values().forEach { opt ->
                        FilterChip(
                            selected = packaging == opt,
                            onClick = { onPack(opt) },
                            label = { Text(opt.name, maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }

            if (packaging == PackagingOption.ZIP) {
                OutlinedTextField(
                    value = zipPassword,
                    onValueChange = onZipPass,
                    label = { Text("ZIP Password (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }

            if (packaging == PackagingOption.PDF) {
                OutlinedTextField(
                    value = pdfPassword,
                    onValueChange = onPdfPass,
                    label = { Text("PDF Password (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = skipStitching, onCheckedChange = onSkipStitching)
                    Text("Skip Stitching (PDF only)", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (showPreCheckManual) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (preCheckManualEnabled) 1f else 0.5f)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pre-check Manual", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Inspect & adjust cut lines before saving",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preCheckManual,
                        onCheckedChange = onPreCheckManual,
                        enabled = preCheckManualEnabled
                    )
                }
            }
        }

        // Collapsible Advanced Settings Card
        SectionCard(
            title = "Advanced Settings",
            subtitle = "Sens: $sensitivity • Ignore: $ignorable • Step: $scanStep" + if (lowRam) " • Low RAM" else "",
            trailing = {
                OutlinedButton(
                    onClick = { expandedAdvanced = !expandedAdvanced },
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                ) {
                    Text(
                        if (expandedAdvanced) "Hide ▲" else "Show ▼",
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        ) {
            if (expandedAdvanced) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Low RAM Mode", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Lower concurrency & buffer for older devices",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = lowRam, onCheckedChange = onLowRam)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                OutlinedTextField(
                    value = customFileName,
                    onValueChange = onFileN,
                    label = { Text("Custom Filename ({num}.{ext})") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    "Gutter Detection",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sensitivity,
                        onValueChange = { onSens(it.filter { ch -> ch.isDigit() }) },
                        label = { Text("Sens.") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = ignorable,
                        onValueChange = { onIgn(it.filter { ch -> ch.isDigit() }) },
                        label = { Text("Ignore Px") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = scanStep,
                        onValueChange = { onScan(it.filter { ch -> ch.isDigit() }) },
                        label = { Text("Step") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Templates Card
        SectionCard(title = "Preset Template") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { expandedTemplates = true },
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = currentTemplate?.name ?: "Default Settings",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(expanded = expandedTemplates, onDismissRequest = { expandedTemplates = false }) {
                        DropdownMenuItem(
                            text = { Text("Default Settings") },
                            onClick = { onLoadTemplate(null); expandedTemplates = false }
                        )
                        availableTemplates.forEach { t ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(t.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Delete Template",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp).clickable { onDeleteTemplate(t) }
                                        )
                                    }
                                },
                                onClick = { onLoadTemplate(t); expandedTemplates = false }
                            )
                        }
                    }
                }
                FilledTonalButton(
                    onClick = { showSaveDialog = true },
                    modifier = Modifier.height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                ) {
                    Text("Save", maxLines = 1, softWrap = false)
                }
            }
        }

        if (showSaveDialog) {
            AlertDialog(
                onDismissRequest = { showSaveDialog = false },
                title = { Text("Save Template") },
                text = {
                    OutlinedTextField(
                        value = newTemplateName,
                        onValueChange = { newTemplateName = it },
                        label = { Text("Template Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        if (newTemplateName.isNotBlank()) {
                            onSaveTemplate(newTemplateName)
                            showSaveDialog = false
                            newTemplateName = ""
                        }
                    }) { Text("Save") }
                },
                dismissButton = { OutlinedButton(onClick = { showSaveDialog = false }) { Text("Cancel") } }
            )
        }
    }
}

data class LocalQueueItem(
    val id: String,
    val path: String,
    val name: String,
    val status: String,
    val progress: Double
)

data class QueueItem(
    val id: String,
    val url: String,
    val title: String,
    val status: String,
    val progress: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StitchTab(
    availableTemplates: List<Template>,
    onRefreshTemplates: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    var chooseZip by remember { mutableStateOf(prefs.getBoolean("choose_zip", false)) }
    var choosePdf by remember { mutableStateOf(prefs.getBoolean("choose_pdf", false)) }

    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "choose_zip" || key == "choose_pdf") {
                chooseZip = prefs.getBoolean("choose_zip", false)
                choosePdf = prefs.getBoolean("choose_pdf", false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    // Input/Output state
    var inputUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var outputUri by remember { mutableStateOf<Uri?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("Ready") }
    var showDonationPopup by remember { mutableStateOf(false) }

    if (showDonationPopup) {
        DonationDialog(onDismiss = { showDonationPopup = false })
    }

    // Settings State
    var splitHeight by remember { mutableStateOf("5000") }
    var outputType by remember { mutableStateOf(".png") }
    var customFileName by remember { mutableStateOf("") }
    var widthEnforce by remember { mutableIntStateOf(2) }
    var customWidth by remember { mutableStateOf("720") }
    var sensitivity by remember { mutableStateOf("90") }
    var ignorable by remember { mutableStateOf("0") }
    var scanStep by remember { mutableStateOf("5") }
    var packagingOption by remember { mutableStateOf(PackagingOption.FOLDER) }
    var splitMode by remember { mutableIntStateOf(2) }
    var lowRam by remember { mutableStateOf(false) }
    var quality by remember { mutableIntStateOf(100) }
    var pdfPassword by remember { mutableStateOf("") }
    var zipPassword by remember { mutableStateOf("") }
    var skipStitching by remember {
        mutableStateOf(
            if (prefs.contains("local_skip_stitching")) prefs.getBoolean("local_skip_stitching", false)
            else prefs.getBoolean("skip_stitching", false)
        )
    }
    var preCheckManual by remember { mutableStateOf(prefs.getBoolean("pre_check_manual", false)) }

    val isMultipleZip = chooseZip && inputUris.size > 1
    val effectivePreCheckManual = preCheckManual && !isMultipleZip

    var currentTemplate by remember { mutableStateOf<Template?>(null) }

    val pickInput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            inputUris = listOf(uri)
            val doc = DocumentFile.fromTreeUri(context, uri)
            statusText = "Selected: ${doc?.name ?: "Unknown"}"
        }
    }

    val pickZipInput = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            inputUris = uris
            if (uris.size == 1) {
                val doc = DocumentFile.fromSingleUri(context, uris.first())
                statusText = "Selected ZIP: ${doc?.name ?: "Unknown"}"
            } else {
                statusText = "Selected ${uris.size} ZIP files"
            }
        }
    }

    val pickPdfInput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            inputUris = listOf(uri)
            val doc = DocumentFile.fromSingleUri(context, uri)
            statusText = "Selected PDF: ${doc?.name ?: "Unknown"}"
        }
    }

    val pickOutput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            outputUri = uri
        }
    }

    fun saveTemplate(name: String) {
        val settings = JSONObject().apply {
            put("splitHeight", splitHeight)
            put("outputType", outputType)
            put("customFileName", customFileName)
            put("widthEnforce", widthEnforce)
            put("customWidth", customWidth)
            put("sensitivity", sensitivity)
            put("ignorable", ignorable)
            put("scanStep", scanStep)
            put("packaging", packagingOption.name)
            put("splitMode", splitMode)
            put("lowRam", lowRam)
            put("quality", quality)
            put("pdfPassword", pdfPassword)
            put("zipPassword", zipPassword)
            put("skipStitching", skipStitching)
            put("preCheckManual", preCheckManual)
        }
        TemplateManager.save(context, name, settings)
        onRefreshTemplates()
        currentTemplate = Template(name, settings)
    }

    fun deleteTemplate(t: Template) {
        TemplateManager.delete(context, t.name)
        onRefreshTemplates()
        if (currentTemplate?.name == t.name) currentTemplate = null
    }

    fun applyTemplate(t: Template?) {
        currentTemplate = t
        if (t != null) {
            val s = t.settings
            splitHeight = s.optString("splitHeight", "5000")
            outputType = s.optString("outputType", ".png")
            customFileName = s.optString("customFileName", "")
            widthEnforce = s.optInt("widthEnforce", 2)
            customWidth = s.optString("customWidth", "720")
            sensitivity = s.optString("sensitivity", "90")
            ignorable = s.optString("ignorable", "0")
            scanStep = s.optString("scanStep", "5")
            packagingOption = try { PackagingOption.valueOf(s.optString("packaging", "FOLDER")) } catch(e:Exception) { PackagingOption.FOLDER }
            splitMode = s.optInt("splitMode", 2)
            lowRam = s.optBoolean("lowRam", false)
            quality = s.optInt("quality", 100)
            pdfPassword = s.optString("pdfPassword", "")
            zipPassword = s.optString("zipPassword", "")
            skipStitching = s.optBoolean("skipStitching", prefs.getBoolean("local_skip_stitching", false))
            preCheckManual = s.optBoolean("preCheckManual", prefs.getBoolean("pre_check_manual", false))
        } else {
            splitHeight = "5000"
            outputType = ".png"
            customFileName = ""
            widthEnforce = 2
            customWidth = "720"
            sensitivity = "90"
            ignorable = "0"
            scanStep = "5"
            packagingOption = PackagingOption.FOLDER
            splitMode = 2
            lowRam = false
            quality = 100
            pdfPassword = ""
            zipPassword = ""
            skipStitching = prefs.getBoolean("local_skip_stitching", false)
            preCheckManual = prefs.getBoolean("pre_check_manual", false)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        var hasDirectAccess by remember { mutableStateOf(StorageHelper.hasAllFilesAccess(context)) }
        val stitchLifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
        DisposableEffect(stitchLifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    hasDirectAccess = StorageHelper.hasAllFilesAccess(context)
                }
            }
            stitchLifecycleOwner.lifecycle.addObserver(observer)
            onDispose { stitchLifecycleOwner.lifecycle.removeObserver(observer) }
        }

        SectionCard(
            title = "Input & Output",
            trailing = {
                if (hasDirectAccess) {
                    StatusBadge(
                        text = "Direct Zero-Copy",
                        containerColor = Color(0xFF16A34A).copy(alpha = 0.16f),
                        contentColor = Color(0xFF22C55E)
                    )
                } else {
                    OutlinedButton(
                        onClick = { StorageHelper.openAllFilesAccessSettings(context) },
                        modifier = Modifier.height(30.dp),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Enable Direct", fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val inputLabel = when {
                    chooseZip -> "Select ZIP"
                    choosePdf -> "Select PDF"
                    else -> "Input Folder"
                }
                Button(
                    onClick = {
                        when {
                            chooseZip -> pickZipInput.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                            choosePdf -> pickPdfInput.launch(arrayOf("application/pdf"))
                            else -> pickInput.launch(null)
                        }
                    },
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                ) {
                    Text(inputLabel, fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = { pickOutput.launch(null) },
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                ) {
                    Text("Output Folder", fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
                Text(
                    text = if (outputUri != null) {
                        DocumentFile.fromTreeUri(context, outputUri!!)?.name ?: "Selected"
                    } else {
                        if (chooseZip || choosePdf) "Downloads/AstralStitch" else "Same as Input"
                    },
                    modifier = Modifier.weight(1f),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (outputUri != null) {
                    IconButton(
                        onClick = { outputUri = null },
                        enabled = !isProcessing,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Clear Output Folder",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isProcessing) {
                ModernProgressBar(
                    progress = progress,
                    label = statusText,
                    height = 9.dp
                )
            }
        }

        StitchSettingsUI(
            splitHeight, { splitHeight = it },
            outputType, { outputType = it },
            customFileName, { customFileName = it },
            widthEnforce, { widthEnforce = it },
            customWidth, { customWidth = it },
            sensitivity, { sensitivity = it },
            ignorable, { ignorable = it },
            scanStep, { scanStep = it },
            packagingOption, { packagingOption = it },
            splitMode, { splitMode = it },
            lowRam, { lowRam = it },
            quality, { quality = it },
            pdfPassword, { pdfPassword = it },
            zipPassword, { zipPassword = it },
            skipStitching, {
                skipStitching = it
                prefs.edit().putBoolean("local_skip_stitching", it).apply()
            },
            preCheckManual, {
                preCheckManual = it
                prefs.edit().putBoolean("pre_check_manual", it).apply()
            },
            showPreCheckManual = true,
            preCheckManualEnabled = !isMultipleZip,
            currentTemplate,
            availableTemplates,
            ::applyTemplate, ::saveTemplate, ::deleteTemplate
        )

        Button(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp),
            onClick = {
                if (inputUris.isEmpty()) {
                    val msg = if (chooseZip) {
                        "Please select ZIP file(s)"
                    } else if (choosePdf) {
                        "Please select a PDF file"
                    } else {
                        "Please select an input folder"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    return@Button
                }
                isProcessing = true
                progress = 0f

                scope.launch(Dispatchers.IO) {
                    try {
                        val maxConcurrent = prefs.getInt("max_concurrent_tasks", 1).coerceIn(1, 10)
                        val semaphore = Semaphore(maxConcurrent)
                        val totalZipCount = inputUris.size
                        val completedCount = AtomicInteger(0)
                        val individualProgress = ConcurrentHashMap<Int, Float>()

                        val tasks = inputUris.mapIndexed { zipIndex, uri ->
                            async(Dispatchers.IO) {
                                semaphore.withPermit {
                                    val doc = if (chooseZip || choosePdf) DocumentFile.fromSingleUri(context, uri) else DocumentFile.fromTreeUri(context, uri)
                                    val name = doc?.name ?: "Input_${zipIndex + 1}"

                                    withContext(Dispatchers.Main) {
                                        statusText = if (totalZipCount > 1) "Processing batch ($totalZipCount files)..." else "Processing..."
                                    }

                                    val uniqueTime = "${System.currentTimeMillis()}_${zipIndex}"
                                    val directInputDir = if (!chooseZip && !choosePdf) {
                                        StorageHelper.resolveTreeUriToFile(context, uri)
                                    } else {
                                        null
                                    }

                                    val cacheIn: File? = if (directInputDir == null) {
                                        File(context.cacheDir, "stitch_in_$uniqueTime").apply {
                                            deleteRecursively()
                                            mkdirs()
                                        }
                                    } else {
                                        null
                                    }

                                    if (cacheIn != null) {
                                        if (chooseZip) {
                                            MainActivity.extractFromZip(context, uri, cacheIn)
                                        } else if (choosePdf) {
                                            MainActivity.extractFromPdf(context, uri, cacheIn)
                                        } else {
                                            copyFromTree(context, uri, cacheIn)
                                        }
                                    }
                                    val actualInputDir = directInputDir ?: cacheIn!!

                                    val outputName = if (chooseZip || choosePdf) {
                                        name.substringBeforeLast(".") + " [Stitched]"
                                    } else {
                                        "$name [Stitched]"
                                    }

                                    val directOutParent: File? = if (!effectivePreCheckManual) {
                                        when {
                                            outputUri != null -> StorageHelper.resolveTreeUriToFile(context, outputUri)
                                            chooseZip || choosePdf -> StorageHelper.getDirectDownloadsDir(context)
                                            else -> StorageHelper.resolveTreeUriToFile(context, uri)
                                        }
                                    } else {
                                        null
                                    }
                                    val isDirectOutput = directOutParent != null

                                    val cacheOutParent: File? = if (!isDirectOutput) {
                                        File(context.cacheDir, "stitch_out_$uniqueTime").apply {
                                            deleteRecursively()
                                            mkdirs()
                                        }
                                    } else {
                                        null
                                    }

                                    val outParent = directOutParent ?: cacheOutParent!!
                                    val dir = File(outParent, outputName)
                                    if (isDirectOutput && dir.exists()) {
                                        dir.deleteRecursively()
                                    }
                                    dir.mkdirs()

                                    val progressScale = when {
                                        isDirectOutput && packagingOption == PackagingOption.FOLDER -> 1.0f
                                        isDirectOutput -> 0.92f
                                        else -> 0.85f
                                    }

                                    val finalPathStr = SmartStitcher.runAsync(
                                        inputFolder = actualInputDir.absolutePath,
                                        splitHeight = splitHeight.toIntOrNull() ?: 5000,
                                        outputFilesType = outputType,
                                        batchMode = false,
                                        widthEnforceType = widthEnforce,
                                        customWidth = customWidth.toIntOrNull() ?: 720,
                                        sensitivity = sensitivity.toIntOrNull() ?: 90,
                                        ignorablePixels = ignorable.toIntOrNull() ?: 0,
                                        scanLineStep = scanStep.toIntOrNull() ?: 5,
                                        lowRam = lowRam,
                                        unitImages = 20,
                                        outputFolder = dir.absolutePath,
                                        filenameTemplate = customFileName.takeIf { it.isNotBlank() },
                                        zipOutput = if (effectivePreCheckManual) false else packagingOption == PackagingOption.ZIP,
                                        pdfOutput = if (effectivePreCheckManual) false else packagingOption == PackagingOption.PDF,
                                        pdfPassword = pdfPassword.takeIf { it.isNotBlank() },
                                        zipPassword = zipPassword.takeIf { it.isNotBlank() },
                                        progressPath = null,
                                        progressOffset = 0,
                                        markDone = true,
                                        splitMode = splitMode,
                                        quality = quality,
                                        skipStitching = skipStitching,
                                        onProgress = { p, t ->
                                            val rawProg = if (t > 0) p.toFloat() / t else 0f
                                            individualProgress[zipIndex] = (rawProg * progressScale).coerceIn(0f, progressScale)
                                            val currentSum = individualProgress.values.sum()
                                            val overallProg = (completedCount.get() + currentSum) / totalZipCount
                                            scope.launch(Dispatchers.Main) {
                                                progress = overallProg.coerceIn(0f, 1f)
                                            }
                                        }
                                    )

                                    if (effectivePreCheckManual) {
                                        val convertedDir = MainActivity.processOutput(dir, outputType, PackagingOption.FOLDER, quality)

                                        val precheckInDir = File(context.cacheDir, "manual_precheck_in_${System.currentTimeMillis()}")
                                        precheckInDir.mkdirs()
                                        convertedDir.copyRecursively(precheckInDir, overwrite = true)

                                        val files = precheckInDir.listFiles()?.filter { f ->
                                            val ext = f.extension.lowercase(Locale.ROOT)
                                            ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
                                        }?.sortedWith(NaturalOrderComparator()) ?: emptyList()

                                        if (files.isNotEmpty()) {
                                            val imagePaths = ArrayList(files.map { it.absolutePath })
                                            var currY = 0
                                            val heights = files.map { file ->
                                                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                                BitmapFactory.decodeFile(file.absolutePath, options)
                                                val h = maxOf(1, options.outHeight)
                                                currY += h
                                                h
                                            }

                                            val initialCutPositions = ArrayList<Int>()
                                            var runY = 0
                                            for (h in heights.dropLast(1)) {
                                                runY += h
                                                initialCutPositions.add(runY)
                                            }

                                            val directManualOutParent = when {
                                                outputUri != null -> StorageHelper.resolveTreeUriToFile(context, outputUri)
                                                !chooseZip && !choosePdf && inputUris.isNotEmpty() -> StorageHelper.resolveTreeUriToFile(context, inputUris.first())
                                                else -> StorageHelper.getDirectDownloadsDir(context)
                                            }

                                            val (targetOutDir, outUriStr) = if (directManualOutParent != null) {
                                                val outDir = File(directManualOutParent, dir.name)
                                                outDir.mkdirs()
                                                Pair(outDir, null)
                                            } else if (outputUri != null) {
                                                val tempParent = File(context.cacheDir, "manual_out_parent_${System.currentTimeMillis()}")
                                                val tempOutDir = File(tempParent, dir.name)
                                                tempOutDir.mkdirs()
                                                Pair(tempOutDir, outputUri.toString())
                                            } else if (!chooseZip && !choosePdf && inputUris.isNotEmpty()) {
                                                val tempParent = File(context.cacheDir, "manual_out_parent_${System.currentTimeMillis()}")
                                                val tempOutDir = File(tempParent, dir.name)
                                                tempOutDir.mkdirs()
                                                Pair(tempOutDir, inputUris.first().toString())
                                            } else {
                                                val downloadsDir = File(
                                                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                                                    "AstralStitch"
                                                )
                                                downloadsDir.mkdirs()
                                                val outDir = File(downloadsDir, dir.name)
                                                outDir.mkdirs()
                                                Pair(outDir, null)
                                            }

                                            withContext(Dispatchers.Main) {
                                                val intent = Intent(context, ManualStitchActivity::class.java).apply {
                                                    putStringArrayListExtra("imagePaths", imagePaths)
                                                    putExtra("initialCutPositions", initialCutPositions.toIntArray())
                                                    putExtra("outputFolder", targetOutDir.absolutePath)
                                                    putExtra("outputUri", outUriStr)
                                                    putExtra("outputType", outputType)
                                                    putExtra("quality", quality)
                                                    putExtra("packaging", packagingOption.name)
                                                    putExtra("pdfPassword", pdfPassword)
                                                    putExtra("zipPassword", zipPassword)
                                                }
                                                context.startActivity(intent)
                                            }
                                        }
                                    } else if (!isDirectOutput) {
                                        withContext(Dispatchers.Main) {
                                            statusText = if (totalZipCount > 1) "Saving batch..." else "Saving to output folder..."
                                        }
                                        val rawFile = File(finalPathStr)
                                        val finalFile = MainActivity.processOutput(rawFile, outputType, packagingOption, quality, pdfPassword.takeIf { it.isNotBlank() }, zipPassword.takeIf { it.isNotBlank() })

                                        if (outputUri == null && (chooseZip || choosePdf)) {
                                            val downloadsDir = File(
                                                android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                                                "AstralStitch"
                                            )
                                            downloadsDir.mkdirs()
                                            val destFile = File(downloadsDir, finalFile.name)
                                            if (finalFile.isDirectory) {
                                                finalFile.copyRecursively(destFile, overwrite = true)
                                                finalFile.deleteRecursively()
                                            } else {
                                                finalFile.copyTo(destFile, overwrite = true)
                                                finalFile.delete()
                                            }
                                        } else {
                                            val targetTree = if (outputUri != null) {
                                                DocumentFile.fromTreeUri(context, outputUri!!)
                                            } else {
                                                DocumentFile.fromTreeUri(context, uri)
                                            }

                                            if (targetTree != null && targetTree.canWrite()) {
                                                if (finalFile.isDirectory) {
                                                    copyToTree(context, finalFile, targetTree)
                                                } else {
                                                    val mime = if (finalFile.extension == "pdf") "application/pdf" else "application/zip"
                                                    copyToTree(context, finalFile, targetTree, mime)
                                                }
                                            } else {
                                                val destDir = context.getExternalFilesDir(null)
                                                if (destDir != null && finalFile.exists()) {
                                                    val destFile = File(destDir, finalFile.name)
                                                    if (finalFile.isDirectory) {
                                                        finalFile.copyRecursively(destFile, overwrite = true)
                                                        finalFile.deleteRecursively()
                                                    } else {
                                                        finalFile.copyTo(destFile, overwrite = true)
                                                        finalFile.delete()
                                                    }
                                                    withContext(Dispatchers.Main) {
                                                        Toast.makeText(context, "Saved to App Storage: ${destFile.name}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    cacheIn?.deleteRecursively()
                                    cacheOutParent?.deleteRecursively()

                                    individualProgress.remove(zipIndex)
                                    val finishedCount = completedCount.incrementAndGet()
                                    withContext(Dispatchers.Main) {
                                        progress = (finishedCount.toFloat() / totalZipCount).coerceIn(0f, 1f)
                                        statusText = if (finishedCount < totalZipCount) "Processing ($finishedCount/$totalZipCount)" else "Done!"
                                    }
                                }
                            }
                        }

                        tasks.awaitAll()

                        withContext(Dispatchers.Main) {
                            isProcessing = false
                            progress = 1f
                            statusText = "Done!"
                            Toast.makeText(context, "Stitching Complete!", Toast.LENGTH_SHORT).show()
                            if (prefs.getBoolean("sound_enabled", true)) {
                                val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
                                toneGen.startTone(ToneGenerator.TONE_PROP_BEEP)
                            }
                            checkAndShowDonationPopup(context) {
                                showDonationPopup = true
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            isProcessing = false
                            statusText = "Error: ${e.message}"
                            Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = if(isProcessing) Color.Gray else Color(0xFF4CAF50)),
            enabled = !isProcessing
        ) { Text(if (isProcessing) "PROCESSING..." else "START STITCHING") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatoTab(
    availableTemplates: List<Template>,
    onRefreshTemplates: () -> Unit,
    showSettings: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = context.getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)

    val installedPatches = remember(showSettings) { PatchManager.loadAll(context) }
    val builtInSources = listOf("Ridibooks", "Bomtoon", "Lezhin", "MrBlue", "KakaoPage", "TappyToon", "Comix", "MangaGo", "Kagane", "Naver Webtoon", "Webtoons", "Bilibili", "KuaikanManhua")
    val allSources = builtInSources + installedPatches.map { it.name }

    var selectedSource by remember { mutableStateOf("Ridibooks") }
    var expandedSource by remember { mutableStateOf(false) }
    var sourceSearchQuery by remember { mutableStateOf("") }

    var webtoonsSession by remember { mutableStateOf(WebtoonsApi.loadSession(context)) }
    var webtoonsEmailInput by remember { mutableStateOf("") }
    var webtoonsPasswordInput by remember { mutableStateOf("") }
    var isWebtoonsLoggingIn by remember { mutableStateOf(false) }
    var webtoonsLoginError by remember { mutableStateOf<String?>(null) }

    var showWebtoonsChapterDialog by remember { mutableStateOf(false) }
    var webtoonsFetchedSeriesInfo by remember { mutableStateOf<WebtoonsSeriesInfo?>(null) }
    var webtoonsSelectedChapters by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var isWebtoonsFetchingChapters by remember { mutableStateOf(false) }
    var webtoonsRangeInput by remember { mutableStateOf("") }

    var bilibiliSession by remember { mutableStateOf(BilibiliApi.loadSession(context)) }
    var bilibiliQrData by remember { mutableStateOf<BilibiliQrData?>(null) }
    var bilibiliQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var bilibiliQrStatusText by remember { mutableStateOf("") }
    var isGeneratingBilibiliQr by remember { mutableStateOf(false) }
    var isBilibiliPolling by remember { mutableStateOf(false) }
    var showBilibiliChapterDialog by remember { mutableStateOf(false) }
    var bilibiliFetchedSeriesInfo by remember { mutableStateOf<BilibiliSeriesInfo?>(null) }
    var bilibiliSelectedChapters by remember { mutableStateOf<Set<Float>>(emptySet()) }
    var isBilibiliFetchingChapters by remember { mutableStateOf(false) }
    var bilibiliRangeInput by remember { mutableStateOf("") }

    var kuaikanSession by remember { mutableStateOf(KuaikanApi.loadSession(context)) }
    var showKuaikanChapterDialog by remember { mutableStateOf(false) }
    var kuaikanFetchedSeriesInfo by remember { mutableStateOf<KuaikanSeriesInfo?>(null) }
    var kuaikanSelectedChapters by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var isKuaikanFetchingChapters by remember { mutableStateOf(false) }
    var kuaikanRangeInput by remember { mutableStateOf("") }

    var urlInput by remember { mutableStateOf("") }
    var chapterInput by remember { mutableStateOf("") }
    var cookieInput by remember { mutableStateOf(prefs.getString("ridi_cookie", "") ?: "") }
    var bomtoonCookieInput by remember { mutableStateOf(prefs.getString("bomtoon_cookie", "") ?: "") }
    var lezhinCookieInput by remember { mutableStateOf(prefs.getString("lezhin_cookie", "") ?: "") }
    var mrblueCookieInput by remember { mutableStateOf(prefs.getString("mrblue_cookie", "") ?: "") }
    var kakaopageCookieInput by remember { mutableStateOf(prefs.getString("kakaopage_cookie", "") ?: "") }
    var tappytoonCookieInput by remember { mutableStateOf(prefs.getString("tappytoon_cookie", "") ?: "") }
    var mangagoCookieInput by remember { mutableStateOf(prefs.getString("mangago_cookie", "") ?: "") }
    var kaganeCookieInput by remember { mutableStateOf(prefs.getString("kagane_cookie", "") ?: "") }

    var comixAddonVersion by remember { mutableStateOf(com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)) }
    var isComixAutoUpdate by remember { mutableStateOf(com.astral.stitchapp.rawloader.ComixExtensionManager.isAutoUpdateEnabled(context)) }
    var isComixUpdating by remember { mutableStateOf(false) }
    var comixStatusMsg by remember { mutableStateOf<String?>(null) }

    var mangagoScriptVersion by remember { mutableStateOf(com.astral.stitchapp.rawloader.MangaGoSyncManager.getInstalledVersionInfo(context)) }
    var isMangaGoAutoSync by remember { mutableStateOf(com.astral.stitchapp.rawloader.MangaGoSyncManager.isAutoSyncEnabled(context)) }
    var isMangaGoSyncing by remember { mutableStateOf(false) }
    var mangagoStatusMsg by remember { mutableStateOf<String?>(null) }

    var kaganeScriptVersion by remember { mutableStateOf(com.astral.stitchapp.rawloader.KaganeSyncManager.getInstalledVersionInfo(context)) }
    var isKaganeAutoSync by remember { mutableStateOf(com.astral.stitchapp.rawloader.KaganeSyncManager.isAutoSyncEnabled(context)) }
    var isKaganeSyncing by remember { mutableStateOf(false) }
    var kaganeStatusMsg by remember { mutableStateOf<String?>(null) }

    var autoRetry by remember { mutableStateOf(true) }
    var skipStitching by remember {
        mutableStateOf(
            if (prefs.contains("rawloader_skip_stitching")) prefs.getBoolean("rawloader_skip_stitching", false)
            else prefs.getBoolean("skip_stitching", false)
        )
    }
    var showScraperDialog by remember { mutableStateOf(false) }
    var scraperUrl by remember { mutableStateOf("") }
    var scraperScript by remember { mutableStateOf("") }

    var queueItems by remember { mutableStateOf(listOf<QueueItem>()) }
    var isProcessorRunning by remember { mutableStateOf(false) }
    var showDonationPopup by remember { mutableStateOf(false) }

    if (showDonationPopup) {
        DonationDialog(onDismiss = { showDonationPopup = false })
    }

    var isAddingToQueue by remember { mutableStateOf(false) }

    LaunchedEffect(isBilibiliPolling, bilibiliQrData) {
        if (isBilibiliPolling && bilibiliQrData != null && !bilibiliSession.isLoggedIn) {
            val key = bilibiliQrData!!.qrcodeKey
            var keepPolling = true
            while (keepPolling && isActive) {
                delay(2000L)
                val status = BilibiliApi.pollQrCode(key, bilibiliSession)
                when (status) {
                    is BilibiliQrPollStatus.WaitingScan -> {
                        bilibiliQrStatusText = "Menunggu scan..."
                    }
                    is BilibiliQrPollStatus.ScannedWaitingConfirmation -> {
                        bilibiliQrStatusText = "QR telah di-scan! Konfirmasi di aplikasi Bilibili..."
                    }
                    is BilibiliQrPollStatus.Expired -> {
                        bilibiliQrStatusText = "Kode QR telah kedaluwarsa. Silakan refresh."
                        isBilibiliPolling = false
                        keepPolling = false
                    }
                    is BilibiliQrPollStatus.Success -> {
                        bilibiliQrStatusText = "Login berhasil!"
                        isBilibiliPolling = false
                        keepPolling = false
                        val newSession = status.session
                        BilibiliApi.saveSession(context, newSession)
                        bilibiliSession = newSession
                        bilibiliQrBitmap = null
                        bilibiliQrData = null
                        Toast.makeText(context, "Login Bilibili berhasil: ${newSession.username}", Toast.LENGTH_SHORT).show()
                    }
                    is BilibiliQrPollStatus.Error -> {
                        bilibiliQrStatusText = status.message
                    }
                }
            }
        }
    }

    var rawloaderOutputUri by remember { mutableStateOf(prefs.getString("rawloader_output_uri", null)) }
    val pickRawloaderOutput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            rawloaderOutputUri = uri.toString()
            prefs.edit().putString("rawloader_output_uri", uri.toString()).apply()
        }
    }

    // Settings
    var splitHeight by remember { mutableStateOf("5000") }
    var outputType by remember { mutableStateOf(".png") }
    var customFileName by remember { mutableStateOf("") }
    var widthEnforce by remember { mutableIntStateOf(2) }
    var customWidth by remember { mutableStateOf("720") }
    var sensitivity by remember { mutableStateOf("90") }
    var ignorable by remember { mutableStateOf("0") }
    var scanStep by remember { mutableStateOf("5") }
    var packagingOption by remember { mutableStateOf(PackagingOption.FOLDER) }
    var splitMode by remember { mutableIntStateOf(2) }
    var lowRam by remember { mutableStateOf(false) }
    var quality by remember { mutableIntStateOf(100) }
    var pdfPassword by remember { mutableStateOf("") }
    var zipPassword by remember { mutableStateOf("") }

    var currentTemplate by remember { mutableStateOf<Template?>(null) }

    fun saveTemplate(name: String) {
        val settings = JSONObject().apply {
            put("splitHeight", splitHeight)
            put("outputType", outputType)
            put("customFileName", customFileName)
            put("widthEnforce", widthEnforce)
            put("customWidth", customWidth)
            put("sensitivity", sensitivity)
            put("ignorable", ignorable)
            put("scanStep", scanStep)
            put("packaging", packagingOption.name)
            put("splitMode", splitMode)
            put("lowRam", lowRam)
            put("quality", quality)
            put("pdfPassword", pdfPassword)
            put("zipPassword", zipPassword)
            put("skipStitching", skipStitching)
        }
        TemplateManager.save(context, name, settings)
        onRefreshTemplates()
        currentTemplate = Template(name, settings)
    }

    fun deleteTemplate(t: Template) {
        TemplateManager.delete(context, t.name)
        onRefreshTemplates()
        if (currentTemplate?.name == t.name) currentTemplate = null
    }

    fun applyTemplate(t: Template?) {
        currentTemplate = t
        if (t != null) {
            val s = t.settings
            splitHeight = s.optString("splitHeight", "5000")
            outputType = s.optString("outputType", ".png")
            customFileName = s.optString("customFileName", "")
            widthEnforce = s.optInt("widthEnforce", 2)
            customWidth = s.optString("customWidth", "720")
            sensitivity = s.optString("sensitivity", "90")
            ignorable = s.optString("ignorable", "0")
            scanStep = s.optString("scanStep", "5")
            packagingOption = try { PackagingOption.valueOf(s.optString("packaging", "FOLDER")) } catch(e:Exception) { PackagingOption.FOLDER }
            splitMode = s.optInt("splitMode", 2)
            lowRam = s.optBoolean("lowRam", false)
            quality = s.optInt("quality", 100)
            pdfPassword = s.optString("pdfPassword", "")
            zipPassword = s.optString("zipPassword", "")
            skipStitching = s.optBoolean("skipStitching", prefs.getBoolean("rawloader_skip_stitching", false))
        } else {
            splitHeight = "5000"
            outputType = ".png"
            customFileName = ""
            widthEnforce = 2
            customWidth = "720"
            sensitivity = "90"
            ignorable = "0"
            scanStep = "5"
            packagingOption = PackagingOption.FOLDER
            splitMode = 2
            lowRam = false
            quality = 100
            pdfPassword = ""
            zipPassword = ""
            skipStitching = prefs.getBoolean("rawloader_skip_stitching", false)
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            while(isActive) {
                try {
                    val jsonStr = BatoEngine.getQueueJson(context.cacheDir)
                    val jsonArr = JSONArray(jsonStr)
                    val list = mutableListOf<QueueItem>()
                    for (i in 0 until jsonArr.length()) {
                        val obj = jsonArr.getJSONObject(i)
                        list.add(QueueItem(
                            id = obj.getString("id"),
                            url = obj.getString("url"),
                            title = obj.getString("title"),
                            status = obj.getString("status"),
                            progress = obj.optDouble("progress", 0.0)
                        ))
                    }
                    withContext(Dispatchers.Main) {
                        queueItems = list
                    }
                } catch (e: Exception) { e.printStackTrace() }
                delay(1000)
            }
        }
    }

    LaunchedEffect(isProcessorRunning) {
        if (!isProcessorRunning) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            launch {
                while (isActive && isProcessorRunning) {
                    val outputUri = if (rawloaderOutputUri != null) Uri.parse(rawloaderOutputUri) else null

                    val pendingCount = queueItems.count { it.status == "pending" || it.status == "downloading" || it.status == "unscrambling" || it.status == "stitching" || it.status == "initializing" }
                    if (pendingCount == 0 && queueItems.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            isProcessorRunning = false
                            Toast.makeText(context, "All tasks completed!", Toast.LENGTH_SHORT).show()
                            if (prefs.getBoolean("sound_enabled", true)) {
                                val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)
                                toneGen.startTone(ToneGenerator.TONE_PROP_BEEP)
                            }
                            checkAndShowDonationPopup(context) {
                                showDonationPopup = true
                            }
                        }
                        break
                    }
                    try {
                        val params = JSONObject().apply {
                            put("splitHeight", splitHeight)
                            put("outputType", outputType)
                            put("packaging", packagingOption.name)
                            put("widthEnforce", widthEnforce)
                            put("customWidth", customWidth)
                            put("sensitivity", sensitivity)
                            put("ignorable", ignorable)
                            put("scanStep", scanStep)
                            put("autoRetry", autoRetry)
                            put("skipStitching", skipStitching)
                            put("splitMode", splitMode)
                            put("lowRam", lowRam)
                            put("quality", quality)
                            put("pdfPassword", pdfPassword)
                            put("zipPassword", zipPassword)
                        }
                        val result = BatoEngine.processNextItem(context, params.toString())
                        if (result.has("status")) {
                            val status = result.getString("status")
                            if (status == "empty") {
                                delay(2000)
                            } else if (status == "success") {
                                val path = result.getString("path")
                                val rawFile = File(path)
                                val file = MainActivity.processOutput(rawFile, outputType, packagingOption, quality, pdfPassword.takeIf { it.isNotBlank() }, zipPassword.takeIf { it.isNotBlank() })

                                if (outputUri != null && file.exists()) {
                                    val directOutDir = StorageHelper.resolveTreeUriToFile(context, outputUri)
                                    if (directOutDir != null) {
                                        val destFile = File(directOutDir, file.name)
                                        if (file.isDirectory) {
                                            if (destFile.exists()) destFile.deleteRecursively()
                                            file.copyRecursively(destFile, overwrite = true)
                                            file.deleteRecursively()
                                        } else {
                                            file.copyTo(destFile, overwrite = true)
                                            file.delete()
                                        }
                                    } else {
                                        val targetTree = DocumentFile.fromTreeUri(context, outputUri)
                                        if (targetTree != null) {
                                            if (file.isDirectory) {
                                                copyToTree(context, file, targetTree)
                                            } else {
                                                val mime = if (file.extension == "pdf") "application/pdf" else "application/zip"
                                                copyToTree(context, file, targetTree, mime)
                                            }
                                        }
                                    }
                                } else {
                                    val destDir = context.getExternalFilesDir(null)
                                    if (destDir != null && file.exists()) {
                                        val destFile = File(destDir, file.name)
                                        file.copyTo(destFile, overwrite = true)
                                        if (file.isDirectory) {
                                            file.deleteRecursively()
                                        } else {
                                            file.delete()
                                        }
                                    }
                                }
                            } else {
                                delay(1000)
                            }
                        } else if (result.has("error")) {
                            delay(1000)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        delay(2000)
                    }
                }
            }
        }
    }

    @Composable
    fun QueueItemRow(item: QueueItem, onDelete: (String) -> Unit, onRetry: (String) -> Unit, onPause: (String) -> Unit) {
        val statusLower = item.status.lowercase(Locale.ROOT)
        val (badgeBg, badgeFg) = when (statusLower) {
            "done" -> Color(0xFF16A34A).copy(alpha = 0.16f) to Color(0xFF22C55E)
            "failed" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
            "downloading", "unscrambling", "stitching" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
            "paused" -> Color(0xFFD97706).copy(alpha = 0.16f) to Color(0xFFF59E0B)
            else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        }
        val isActiveState = statusLower == "downloading" || statusLower == "unscrambling" || statusLower == "stitching"

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = { onDelete(item.id) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Remove from queue",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StatusBadge(
                        text = item.status.uppercase(Locale.ROOT),
                        containerColor = badgeBg,
                        contentColor = badgeFg
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (statusLower == "downloading" || statusLower == "stitching") {
                            FilledTonalIconButton(
                                onClick = { onPause(item.id) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(PauseIcon, contentDescription = "Pause", modifier = Modifier.size(16.dp))
                            }
                        }
                        if (statusLower == "paused") {
                            FilledTonalButton(
                                onClick = { onRetry(item.id) },
                                modifier = Modifier.height(30.dp),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Text("Resume", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                        if (statusLower == "failed") {
                            FilledTonalButton(
                                onClick = { onRetry(item.id) },
                                modifier = Modifier.height(30.dp),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Text("Retry", fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                if (isActiveState) {
                    ModernProgressBar(
                        progress = item.progress.toFloat().coerceIn(0f, 1f),
                        label = when (statusLower) {
                            "downloading" -> "Downloading"
                            "unscrambling" -> "Unscrambling"
                            else -> "Stitching"
                        },
                        height = 7.dp
                    )
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Source: ", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = {
                        sourceSearchQuery = ""
                        expandedSource = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Text(
                                text = selectedSource,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val isBuiltIn = selectedSource in builtInSources
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = if (isBuiltIn) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = if (isBuiltIn) "Built-in" else "Patch",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "(${allSources.size}) ▾",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (expandedSource) {
                    Popup(
                        alignment = Alignment.TopStart,
                        onDismissRequest = {
                            expandedSource = false
                            sourceSearchQuery = ""
                        },
                        properties = PopupProperties(focusable = true)
                    ) {
                        val filteredSources = remember(allSources, sourceSearchQuery) {
                            if (sourceSearchQuery.isBlank()) allSources
                            else allSources.filter { it.contains(sourceSearchQuery.trim(), ignoreCase = true) }
                        }
                        ElevatedCard(
                            modifier = Modifier
                                .widthIn(min = 260.dp, max = 340.dp)
                                .heightIn(max = 380.dp)
                                .padding(top = 4.dp),
                            shape = MaterialTheme.shapes.medium,
                            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Pilih Source (${allSources.size})",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    IconButton(
                                        onClick = {
                                            expandedSource = false
                                            sourceSearchQuery = ""
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Close",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = sourceSearchQuery,
                                    onValueChange = { sourceSearchQuery = it },
                                    placeholder = { Text("Cari source...", style = MaterialTheme.typography.bodySmall) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = MaterialTheme.typography.bodySmall
                                )
                                HorizontalDivider()
                                if (filteredSources.isEmpty()) {
                                    Text(
                                        text = "Tidak ada source yang cocok",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                } else {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 250.dp)
                                    ) {
                                        items(filteredSources) { src ->
                                            val isSelected = src == selectedSource
                                            val isBuiltIn = src in builtInSources
                                            DropdownMenuItem(
                                                text = {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = src,
                                                            style = if (isSelected) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Spacer(Modifier.width(6.dp))
                                                        Surface(
                                                            shape = MaterialTheme.shapes.extraSmall,
                                                            color = if (isBuiltIn) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
                                                        ) {
                                                            Text(
                                                                text = if (isBuiltIn) "Built-in" else "Patch",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                    }
                                                },
                                                leadingIcon = {
                                                    RadioButton(
                                                        selected = isSelected,
                                                        onClick = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                onClick = {
                                                    selectedSource = src
                                                    expandedSource = false
                                                    sourceSearchQuery = ""
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (selectedSource == "Webtoons") {
            if (!webtoonsSession.isLoggedIn) {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Login Webtoons", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = webtoonsEmailInput,
                            onValueChange = { webtoonsEmailInput = it },
                            label = { Text("Email") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = webtoonsPasswordInput,
                            onValueChange = { webtoonsPasswordInput = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        if (webtoonsLoginError != null) {
                            Text(webtoonsLoginError!!, color = Color.Red, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            onClick = {
                                webtoonsLoginError = null
                                isWebtoonsLoggingIn = true
                                scope.launch(Dispatchers.IO) {
                                    val res = WebtoonsApi.login(context, webtoonsEmailInput, webtoonsPasswordInput)
                                    withContext(Dispatchers.Main) {
                                        isWebtoonsLoggingIn = false
                                        if (res.isSuccess) {
                                            val session = res.getOrThrow()
                                            WebtoonsApi.saveSession(context, session)
                                            webtoonsSession = session
                                            Toast.makeText(context, "Login berhasil!", Toast.LENGTH_SHORT).show()
                                        } else {
                                            webtoonsLoginError = res.exceptionOrNull()?.message ?: "Login gagal"
                                        }
                                    }
                                }
                            },
                            enabled = !isWebtoonsLoggingIn,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isWebtoonsLoggingIn) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Login")
                            }
                        }
                    }
                }
            } else {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Username: ${webtoonsSession.username}", style = MaterialTheme.typography.bodyMedium)
                            Text("Jumlah Coin: ${webtoonsSession.coins}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        OutlinedButton(
                            onClick = {
                                WebtoonsApi.clearSession(context)
                                webtoonsSession = WebtoonsSession()
                                Toast.makeText(context, "Berhasil logout", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Logout")
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("URL Webtoons / Series ID (title_no)") },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (isWebtoonsFetchingChapters) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        Button(
                            onClick = {
                                if (urlInput.isBlank()) {
                                    Toast.makeText(context, "Masukkan URL atau Series ID!", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                isWebtoonsFetchingChapters = true
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val info = WebtoonsApi.fetchSeriesInfo(urlInput, context = context)
                                        withContext(Dispatchers.Main) {
                                            isWebtoonsFetchingChapters = false
                                            if (info.chapters.isNotEmpty()) {
                                                webtoonsFetchedSeriesInfo = info
                                                webtoonsSelectedChapters = info.chapters.map { it.number }.toSet()
                                                showWebtoonsChapterDialog = true
                                            } else {
                                                Toast.makeText(context, "Tidak ada chapter yang ditemukan untuk '$urlInput'", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    } catch (e: Exception) {
                                        e.printStackTrace()
                                        withContext(Dispatchers.Main) {
                                            isWebtoonsFetchingChapters = false
                                            Toast.makeText(context, "Gagal mengambil chapter: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            },
                            enabled = urlInput.isNotBlank()
                        ) {
                            Text("Fetch Chapters")
                        }
                    }
                }
            }
        } else if (selectedSource == "Bilibili") {
            if (!bilibiliSession.isLoggedIn) {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Login Bilibili", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Scan kode QR dengan aplikasi resmi Bilibili di ponsel Anda.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                            textAlign = TextAlign.Center
                        )

                        if (bilibiliQrBitmap == null) {
                            Button(
                                onClick = {
                                    isGeneratingBilibiliQr = true
                                    bilibiliQrStatusText = "Menghubungi server Bilibili..."
                                    scope.launch(Dispatchers.IO) {
                                        val qrResult = BilibiliApi.generateQrCode()
                                        withContext(Dispatchers.Main) {
                                            isGeneratingBilibiliQr = false
                                            if (qrResult.isSuccess) {
                                                val data = qrResult.getOrThrow()
                                                bilibiliQrData = data
                                                bilibiliQrBitmap = BilibiliApi.generateQrBitmap(data.url)
                                                bilibiliQrStatusText = "Silakan scan kode QR dengan aplikasi Bilibili"
                                                isBilibiliPolling = true
                                            } else {
                                                bilibiliQrStatusText = "Gagal membuat QR: ${qrResult.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                },
                                enabled = !isGeneratingBilibiliQr,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isGeneratingBilibiliQr) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Generate QR Login")
                                }
                            }
                        } else {
                            Card(
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color.LightGray),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier.padding(8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = bilibiliQrBitmap!!.asImageBitmap(),
                                        contentDescription = "Bilibili Login QR",
                                        modifier = Modifier.size(200.dp)
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isBilibiliPolling) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                }
                                Text(
                                    bilibiliQrStatusText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        bilibiliQrBitmap = null
                                        bilibiliQrData = null
                                        isBilibiliPolling = false
                                        bilibiliQrStatusText = ""
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Batal")
                                }
                                Button(
                                    onClick = {
                                        isGeneratingBilibiliQr = true
                                        bilibiliQrStatusText = "Membuat QR baru..."
                                        scope.launch(Dispatchers.IO) {
                                            val qrResult = BilibiliApi.generateQrCode()
                                            withContext(Dispatchers.Main) {
                                                isGeneratingBilibiliQr = false
                                                if (qrResult.isSuccess) {
                                                    val data = qrResult.getOrThrow()
                                                    bilibiliQrData = data
                                                    bilibiliQrBitmap = BilibiliApi.generateQrBitmap(data.url)
                                                    bilibiliQrStatusText = "Silakan scan kode QR dengan aplikasi Bilibili"
                                                    isBilibiliPolling = true
                                                } else {
                                                    bilibiliQrStatusText = "Gagal membuat QR: ${qrResult.exceptionOrNull()?.message}"
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Refresh QR")
                                }
                            }
                        }
                    }
                }
            } else {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Akun Bilibili: ${bilibiliSession.username}", style = MaterialTheme.typography.bodyMedium)
                            Text("漫币 (Coins): ${bilibiliSession.gold} | 漫读券 (Tickets): ${bilibiliSession.coupon}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        OutlinedButton(
                            onClick = {
                                BilibiliApi.clearSession(context)
                                bilibiliSession = BilibiliSession()
                                bilibiliQrBitmap = null
                                bilibiliQrData = null
                                isBilibiliPolling = false
                                Toast.makeText(context, "Berhasil logout", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Logout")
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("URL Bilibili / Comic ID (misal: mc25717 atau 25717)") },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (isBilibiliFetchingChapters) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        Button(
                            onClick = {
                                if (urlInput.isBlank()) {
                                    Toast.makeText(context, "Masukkan URL atau Comic ID!", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                isBilibiliFetchingChapters = true
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val info = BilibiliApi.fetchSeriesInfo(urlInput, context = context, session = bilibiliSession)
                                        withContext(Dispatchers.Main) {
                                            isBilibiliFetchingChapters = false
                                            if (info.chapters.isNotEmpty()) {
                                                bilibiliFetchedSeriesInfo = info
                                                bilibiliSelectedChapters = info.chapters.map { it.number }.toSet()
                                                showBilibiliChapterDialog = true
                                            } else {
                                                Toast.makeText(context, "Tidak ada chapter yang ditemukan untuk '$urlInput'", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    } catch (e: Exception) {
                                        e.printStackTrace()
                                        withContext(Dispatchers.Main) {
                                            isBilibiliFetchingChapters = false
                                            Toast.makeText(context, "Gagal mengambil chapter: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            },
                            enabled = urlInput.isNotBlank()
                        ) {
                            Text("Fetch Chapters")
                        }
                    }
                }
            }
        } else if (selectedSource == "KuaikanManhua") {
            if (!kuaikanSession.isLoggedIn) {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Login KuaikanManhua", style = MaterialTheme.typography.titleMedium)
                        Button(
                            onClick = {
                                scraperUrl = KuaikanApi.LOGIN_URL
                                scraperScript = ScraperScripts.KUAIKAN
                                showScraperDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Login KuaikanManhua")
                        }
                    }
                }
            } else {
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Akun KuaikanManhua: ${kuaikanSession.username.ifBlank { "Cookie Active" }}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    scraperUrl = KuaikanApi.LOGIN_URL
                                    scraperScript = ScraperScripts.KUAIKAN
                                    showScraperDialog = true
                                }
                            ) {
                                Text("Re-login")
                            }
                            OutlinedButton(
                                onClick = {
                                    KuaikanApi.clearSession(context)
                                    kuaikanSession = KuaikanSession()
                                    Toast.makeText(context, "Berhasil logout KuaikanManhua", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("Logout")
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Url Komik") },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (isKuaikanFetchingChapters) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        Button(
                            onClick = {
                                if (urlInput.isBlank()) {
                                    Toast.makeText(context, "Masukkan URL Komik (Topic) atau Topic ID!", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                isKuaikanFetchingChapters = true
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val info = KuaikanApi.fetchSeriesInfo(urlInput, context = context, session = kuaikanSession)
                                        withContext(Dispatchers.Main) {
                                            isKuaikanFetchingChapters = false
                                            if (info.chapters.isNotEmpty()) {
                                                kuaikanFetchedSeriesInfo = info
                                                kuaikanSelectedChapters = info.chapters.map { it.number }.toSet()
                                                showKuaikanChapterDialog = true
                                            } else {
                                                Toast.makeText(context, "Tidak ada chapter yang ditemukan untuk '$urlInput'", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    } catch (e: Exception) {
                                        e.printStackTrace()
                                        withContext(Dispatchers.Main) {
                                            isKuaikanFetchingChapters = false
                                            Toast.makeText(context, "Gagal mengambil chapter: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            },
                            enabled = urlInput.isNotBlank()
                        ) {
                            Text("Fetch Chapters")
                        }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val labelText = when(selectedSource) {
                    "Ridibooks" -> "Url (Book)"
                    "Naver Webtoon" -> "Comic ID"
                    else -> "Url (Chapter/Series)"
                }
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text(labelText) },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                if (isAddingToQueue) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                } else {
                    Button(
                        onClick = {
                            if (selectedSource == "Naver Webtoon" && chapterInput.isBlank()) {
                                Toast.makeText(context, "Chapter ID required for Naver!", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            isAddingToQueue = true
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val patchObj = PatchManager.getPatch(context, selectedSource) ?: installedPatches.find { it.name.equals(selectedSource, ignoreCase = true) }
                                    val type = when(selectedSource) {
                                        "Ridibooks" -> "ridi"
                                        "Bomtoon" -> "bomtoon"
                                        "Lezhin" -> "lezhin"
                                        "MrBlue" -> "mrblue"
                                        "KakaoPage" -> "kakaopage"
                                        "TappyToon" -> "tappytoon"
                                        "Comix" -> "comix"
                                        "MangaGo" -> "mangago"
                                        "Kagane" -> "kagane"
                                        "Naver Webtoon" -> "naver"
                                        else -> patchObj?.type ?: selectedSource.lowercase()
                                    }

                                    val scraperInfo = when {
                                        type == "ridi" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://ridibooks.com/", ScraperScripts.RIDIBOOKS)
                                        type == "bomtoon" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://www.bomtoon.com/", ScraperScripts.BOMTOON)
                                        type == "lezhin" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://www.lezhin.com/", ScraperScripts.LEZHIN)
                                        type == "mrblue" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://www.mrblue.com/", ScraperScripts.MRBLUE)
                                        type == "kakaopage" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://page.kakao.com/", ScraperScripts.KAKAOPAGE)
                                        type == "tappytoon" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://www.tappytoon.com/", ScraperScripts.TAPPYTOON)
                                        type == "comix" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://comix.to/", ScraperScripts.COMIX)
                                        type == "mangago" -> Pair(if (urlInput.isNotBlank()) urlInput else "https://www.mangago.me/", MangaGoSyncManager.getScraperScript(context))
                                        type == "kagane" -> {
                                            val kaganeUrl = if (urlInput.isNotBlank()) urlInput else KaganeSyncManager.getDefaultBaseUrl(context)
                                            KaganeSyncManager.setLastBaseUrl(context, kaganeUrl)
                                            Pair(kaganeUrl, KaganeSyncManager.getScraperScript(context))
                                        }
                                        patchObj != null -> Pair(if (urlInput.isNotBlank()) urlInput else patchObj.baseUrl, patchObj.script)
                                        else -> null
                                    }

                                    if (scraperInfo != null) {
                                        scraperUrl = scraperInfo.first
                                        scraperScript = scraperInfo.second
                                        withContext(Dispatchers.Main) {
                                            showScraperDialog = true
                                            isAddingToQueue = false
                                        }
                                        return@launch
                                    }

                                    val cookieToUse = when(type) {
                                        "ridi" -> cookieInput
                                        "bomtoon" -> bomtoonCookieInput
                                        "lezhin" -> lezhinCookieInput
                                        "mrblue" -> mrblueCookieInput
                                        "mangago" -> mangagoCookieInput
                                        "kagane" -> kaganeCookieInput
                                        "kakaopage" -> {
                                            if (kakaopageCookieInput.isNotBlank()) kakaopageCookieInput
                                            else prefs.getString("kakaopage_cookie", "")?.takeIf { it.isNotBlank() }
                                                ?: GeckoCookieExtractor.extractCookieString(context, "https://page.kakao.com/")
                                        }
                                        "tappytoon" -> {
                                            if (tappytoonCookieInput.isNotBlank()) tappytoonCookieInput
                                            else prefs.getString("tappytoon_cookie", "")?.takeIf { it.isNotBlank() }
                                                ?: GeckoCookieExtractor.extractCookieString(context, "https://www.tappytoon.com/")
                                        }
                                        else -> ""
                                    }

                                    if (type == "naver" && chapterInput.contains("-")) {
                                        // Range support: 1-10
                                        val parts = chapterInput.split("-")
                                        if (parts.size == 2) {
                                            val start = parts[0].trim().toIntOrNull()
                                            val end = parts[1].trim().toIntOrNull()
                                            if (start != null && end != null && start <= end) {
                                                for (no in start..end) {
                                                    val finalUrl = "https://comic.naver.com/webtoon/detail?titleId=$urlInput&no=$no"
                                                    BatoEngine.addUrl(context.cacheDir, finalUrl, type, cookieToUse)
                                                }
                                            }
                                        }
                                    } else {
                                        val finalUrl = if (type == "naver") {
                                            "https://comic.naver.com/webtoon/detail?titleId=$urlInput&no=$chapterInput"
                                        } else {
                                            urlInput
                                        }
                                        BatoEngine.addUrl(context.cacheDir, finalUrl, type, cookieToUse)
                                    }

                                    withContext(Dispatchers.Main) {
                                        urlInput = ""
                                        chapterInput = ""
                                    }
                                } finally {
                                    withContext(Dispatchers.Main) {
                                        isAddingToQueue = false
                                    }
                                }
                            }
                        },
                        enabled = urlInput.isNotBlank() || PatchManager.getPatch(context, selectedSource) != null || installedPatches.any { it.name.equals(selectedSource, ignoreCase = true) } || selectedSource in listOf("Ridibooks", "Bomtoon", "Lezhin", "MrBlue", "KakaoPage", "TappyToon", "Comix", "MangaGo", "Kagane")) { Text("Add") }
                }
            }
        }

        if (selectedSource == "Naver Webtoon") {
             OutlinedTextField(
                value = chapterInput,
                onValueChange = { chapterInput = it }, // Allow dash for range
                label = { Text("Chapter (No. or 1-10)") },
                modifier = Modifier.fillMaxWidth()
            )
        }

        when(selectedSource) {
            "Ridibooks" -> OutlinedTextField(value = cookieInput, onValueChange = { cookieInput = it; prefs.edit().putString("ridi_cookie", it).apply() }, label = { Text("Ridibooks Cookie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            "Bomtoon" -> OutlinedTextField(value = bomtoonCookieInput, onValueChange = { bomtoonCookieInput = it; prefs.edit().putString("bomtoon_cookie", it).apply() }, label = { Text("Bomtoon Cookie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            "Lezhin" -> OutlinedTextField(value = lezhinCookieInput, onValueChange = { lezhinCookieInput = it; prefs.edit().putString("lezhin_cookie", it).apply() }, label = { Text("Lezhin Cookie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            "MrBlue" -> OutlinedTextField(value = mrblueCookieInput, onValueChange = { mrblueCookieInput = it; prefs.edit().putString("mrblue_cookie", it).apply() }, label = { Text("MrBlue Cookie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            "KakaoPage" -> OutlinedTextField(value = kakaopageCookieInput, onValueChange = { kakaopageCookieInput = it; prefs.edit().putString("kakaopage_cookie", it).apply() }, label = { Text("KakaoPage Cookie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            "TappyToon" -> OutlinedTextField(value = tappytoonCookieInput, onValueChange = { tappytoonCookieInput = it; prefs.edit().putString("tappytoon_cookie", it).apply() }, label = { Text("TappyToon Cookie") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            "MangaGo" -> {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "MangaGo Script Sync (Keiyoushi)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Synced Version: $mangagoScriptVersion",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        mangagoStatusMsg?.let { msg ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = isMangaGoAutoSync,
                                    onCheckedChange = { checked ->
                                        isMangaGoAutoSync = checked
                                        MangaGoSyncManager.setAutoSyncEnabled(context, checked)
                                    }
                                )
                                Text("Auto Sync", style = MaterialTheme.typography.bodySmall)
                            }

                            Button(
                                onClick = {
                                    isMangaGoSyncing = true
                                    mangagoStatusMsg = "Checking Keiyoushi repo..."
                                    scope.launch(Dispatchers.IO) {
                                        val res = MangaGoSyncManager.checkAndSyncScript(
                                            context,
                                            forceManual = true,
                                            onProgress = { status ->
                                                scope.launch(Dispatchers.Main) { mangagoStatusMsg = status }
                                            }
                                        )
                                        withContext(Dispatchers.Main) {
                                            isMangaGoSyncing = false
                                            if (res.isSuccess) {
                                                mangagoScriptVersion = MangaGoSyncManager.getInstalledVersionInfo(context)
                                                mangagoStatusMsg = res.getOrNull() ?: "Script synced ($mangagoScriptVersion)"
                                                Toast.makeText(context, mangagoStatusMsg, Toast.LENGTH_SHORT).show()
                                            } else {
                                                mangagoStatusMsg = "Sync error: ${res.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                },
                                enabled = !isMangaGoSyncing
                            ) {
                                if (isMangaGoSyncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("Refresh Script")
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = mangagoCookieInput,
                    onValueChange = {
                        mangagoCookieInput = it
                        prefs.edit().putString("mangago_cookie", it).apply()
                    },
                    label = { Text("MangaGo Cookie (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            "Kagane" -> {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Kagane Script Sync (Keiyoushi)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Synced Version: $kaganeScriptVersion",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        kaganeStatusMsg?.let { msg ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = isKaganeAutoSync,
                                    onCheckedChange = { checked ->
                                        isKaganeAutoSync = checked
                                        KaganeSyncManager.setAutoSyncEnabled(context, checked)
                                    }
                                )
                                Text("Auto Sync", style = MaterialTheme.typography.bodySmall)
                            }

                            Button(
                                onClick = {
                                    isKaganeSyncing = true
                                    kaganeStatusMsg = "Checking Keiyoushi repo..."
                                    scope.launch(Dispatchers.IO) {
                                        val res = KaganeSyncManager.checkAndSyncScript(
                                            context,
                                            forceManual = true,
                                            onProgress = { status ->
                                                scope.launch(Dispatchers.Main) { kaganeStatusMsg = status }
                                            }
                                        )
                                        withContext(Dispatchers.Main) {
                                            isKaganeSyncing = false
                                            if (res.isSuccess) {
                                                kaganeScriptVersion = KaganeSyncManager.getInstalledVersionInfo(context)
                                                kaganeStatusMsg = res.getOrNull() ?: "Script synced ($kaganeScriptVersion)"
                                                Toast.makeText(context, kaganeStatusMsg, Toast.LENGTH_SHORT).show()
                                            } else {
                                                kaganeStatusMsg = "Sync error: ${res.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                },
                                enabled = !isKaganeSyncing
                            ) {
                                if (isKaganeSyncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("Refresh Script")
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = kaganeCookieInput,
                    onValueChange = {
                        kaganeCookieInput = it
                        prefs.edit().putString("kagane_cookie", it).apply()
                    },
                    label = { Text("Kagane Cookie (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            "Comix" -> {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Comix Chapter Downloader Addon",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Installed Version: $comixAddonVersion",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        comixStatusMsg?.let { msg ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = isComixAutoUpdate,
                                    onCheckedChange = { checked ->
                                        isComixAutoUpdate = checked
                                        com.astral.stitchapp.rawloader.ComixExtensionManager.setAutoUpdateEnabled(context, checked)
                                    }
                                )
                                Text("Auto Update", style = MaterialTheme.typography.bodySmall)
                            }

                            Button(
                                onClick = {
                                    isComixUpdating = true
                                    comixStatusMsg = "Checking update..."
                                    scope.launch(Dispatchers.IO) {
                                        val res = com.astral.stitchapp.rawloader.ComixExtensionManager.checkAndUpdateAddon(
                                            context,
                                            forceManual = true,
                                            onProgress = { status ->
                                                scope.launch(Dispatchers.Main) { comixStatusMsg = status }
                                            }
                                        )
                                        withContext(Dispatchers.Main) {
                                            isComixUpdating = false
                                            if (res.isSuccess) {
                                                comixAddonVersion = com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)
                                                comixStatusMsg = "Addon ready (v$comixAddonVersion)"
                                            } else {
                                                comixStatusMsg = "Update error: ${res.exceptionOrNull()?.message}"
                                            }
                                        }
                                    }
                                },
                                enabled = !isComixUpdating
                            ) {
                                if (isComixUpdating) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("Update Addon")
                            }
                        }
                    }
                }
            }
        }

        if (showWebtoonsChapterDialog && webtoonsFetchedSeriesInfo != null) {
            val info = webtoonsFetchedSeriesInfo!!
            Dialog(onDismissRequest = { showWebtoonsChapterDialog = false }) {
                Card(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(8.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = {
                                    webtoonsSelectedChapters = info.chapters.map { it.number }.toSet()
                                }) {
                                    Text("Pilih Semua", style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(onClick = {
                                    webtoonsSelectedChapters = emptySet()
                                }) {
                                    Text("Hapus Semua", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text("${webtoonsSelectedChapters.size}/${info.chapters.size} dipilih", style = MaterialTheme.typography.bodySmall)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = webtoonsRangeInput,
                                onValueChange = { webtoonsRangeInput = it },
                                label = { Text("Range (misal: 1-10)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = {
                                val parts = webtoonsRangeInput.split("-")
                                if (parts.size == 2) {
                                    val start = parts[0].trim().toIntOrNull()
                                    val end = parts[1].trim().toIntOrNull()
                                    if (start != null && end != null && start <= end) {
                                        val inRange = info.chapters.filter { it.number in start..end }.map { it.number }.toSet()
                                        webtoonsSelectedChapters = inRange
                                    }
                                }
                            }) {
                                Text("Terapkan")
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(info.chapters) { ch ->
                                val isSelected = ch.number in webtoonsSelectedChapters
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            webtoonsSelectedChapters = if (isSelected) {
                                                webtoonsSelectedChapters - ch.number
                                            } else {
                                                webtoonsSelectedChapters + ch.number
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            webtoonsSelectedChapters = if (checked) {
                                                webtoonsSelectedChapters + ch.number
                                            } else {
                                                webtoonsSelectedChapters - ch.number
                                            }
                                        }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Episode ${ch.number}: ${ch.title}", style = MaterialTheme.typography.bodyMedium)
                                        if (ch.isPurchased) {
                                            Text("[Sudah Dibeli / Unlocked]", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4CAF50))
                                        } else if (ch.isAdRequired) {
                                            val label = if (ch.price > 0) "[Fast Pass - ${ch.price} Coins / Ad Watch]" else "[Fast Pass / Ad Watch]"
                                            Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF9800))
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showWebtoonsChapterDialog = false },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Batal")
                            }
                            Button(
                                onClick = {
                                    val selectedChs = info.chapters.filter { it.number in webtoonsSelectedChapters }
                                    if (selectedChs.isEmpty()) {
                                        Toast.makeText(context, "Pilih minimal 1 chapter!", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    showWebtoonsChapterDialog = false
                                    scope.launch(Dispatchers.IO) {
                                        val added = BatoEngine.addWebtoonsChapters(context.cacheDir, selectedChs, info.title, webtoonsSession.token)
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, "Menambahkan $added chapter ke queue!", Toast.LENGTH_SHORT).show()
                                            urlInput = ""
                                        }
                                    }
                                },
                                enabled = webtoonsSelectedChapters.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tambah (${webtoonsSelectedChapters.size})")
                            }
                        }
                    }
                }
            }
        }

        if (showBilibiliChapterDialog && bilibiliFetchedSeriesInfo != null) {
            val info = bilibiliFetchedSeriesInfo!!
            Dialog(onDismissRequest = { showBilibiliChapterDialog = false }) {
                Card(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(8.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = {
                                    bilibiliSelectedChapters = info.chapters.map { it.number }.toSet()
                                }) {
                                    Text("Pilih Semua", style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(onClick = {
                                    bilibiliSelectedChapters = emptySet()
                                }) {
                                    Text("Hapus Semua", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text("${bilibiliSelectedChapters.size}/${info.chapters.size} dipilih", style = MaterialTheme.typography.bodySmall)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = bilibiliRangeInput,
                                onValueChange = { bilibiliRangeInput = it },
                                label = { Text("Range (misal: 1-10)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = {
                                val parts = bilibiliRangeInput.split("-")
                                if (parts.size == 2) {
                                    val start = parts[0].trim().toFloatOrNull()
                                    val end = parts[1].trim().toFloatOrNull()
                                    if (start != null && end != null && start <= end) {
                                        val inRange = info.chapters.filter { it.number in start..end }.map { it.number }.toSet()
                                        bilibiliSelectedChapters = inRange
                                    }
                                }
                            }) {
                                Text("Terapkan")
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(info.chapters) { ch ->
                                val isSelected = ch.number in bilibiliSelectedChapters
                                val ordStr = if (ch.number % 1.0f == 0.0f) ch.number.toInt().toString() else ch.number.toString()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            bilibiliSelectedChapters = if (isSelected) {
                                                bilibiliSelectedChapters - ch.number
                                            } else {
                                                bilibiliSelectedChapters + ch.number
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            bilibiliSelectedChapters = if (checked) {
                                                bilibiliSelectedChapters + ch.number
                                            } else {
                                                bilibiliSelectedChapters - ch.number
                                            }
                                        }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Chapter $ordStr${if (ch.title.isNotBlank()) ": ${ch.title}" else ""}",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        if (ch.isLocked && !ch.isInFree) {
                                            Text(
                                                "[Terkunci - ${ch.payGold} coins]",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFFF9800)
                                            )
                                        } else {
                                            Text(
                                                "[Tersedia / Unlocked]",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF4CAF50)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showBilibiliChapterDialog = false },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Batal")
                            }
                            Button(
                                onClick = {
                                    val selectedChs = info.chapters.filter { it.number in bilibiliSelectedChapters }
                                    if (selectedChs.isEmpty()) {
                                        Toast.makeText(context, "Pilih minimal 1 chapter!", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    showBilibiliChapterDialog = false
                                    scope.launch(Dispatchers.IO) {
                                        val added = BatoEngine.addBilibiliChapters(
                                            context.cacheDir,
                                            selectedChs,
                                            info.title,
                                            bilibiliSession.toCookieHeader()
                                        )
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, "Menambahkan $added chapter ke queue!", Toast.LENGTH_SHORT).show()
                                            urlInput = ""
                                        }
                                    }
                                },
                                enabled = bilibiliSelectedChapters.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tambah (${bilibiliSelectedChapters.size})")
                            }
                        }
                    }
                }
            }
        }

        if (showKuaikanChapterDialog && kuaikanFetchedSeriesInfo != null) {
            val info = kuaikanFetchedSeriesInfo!!
            Dialog(onDismissRequest = { showKuaikanChapterDialog = false }) {
                Card(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(8.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Topic ID: ${info.topicId} • ${info.chapters.size} Chapters",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Gray
                        )
                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = {
                                    kuaikanSelectedChapters = info.chapters.map { it.number }.toSet()
                                }) {
                                    Text("Pilih Semua", style = MaterialTheme.typography.labelSmall)
                                }
                                OutlinedButton(onClick = {
                                    kuaikanSelectedChapters = emptySet()
                                }) {
                                    Text("Hapus Semua", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text("${kuaikanSelectedChapters.size}/${info.chapters.size} dipilih", style = MaterialTheme.typography.bodySmall)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = kuaikanRangeInput,
                                onValueChange = { kuaikanRangeInput = it },
                                label = { Text("Range (misal: 1-10)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = {
                                val parts = kuaikanRangeInput.split("-")
                                if (parts.size == 2) {
                                    val start = parts[0].trim().toIntOrNull()
                                    val end = parts[1].trim().toIntOrNull()
                                    if (start != null && end != null && start <= end) {
                                        val inRange = info.chapters.filter { it.number in start..end }.map { it.number }.toSet()
                                        kuaikanSelectedChapters = inRange
                                    }
                                }
                            }) {
                                Text("Terapkan")
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(info.chapters) { ch ->
                                val isSelected = ch.number in kuaikanSelectedChapters
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            kuaikanSelectedChapters = if (isSelected) {
                                                kuaikanSelectedChapters - ch.number
                                            } else {
                                                kuaikanSelectedChapters + ch.number
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            kuaikanSelectedChapters = if (checked) {
                                                kuaikanSelectedChapters + ch.number
                                            } else {
                                                kuaikanSelectedChapters - ch.number
                                            }
                                        }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            ch.title.ifBlank { "${ch.number}" },
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        val pagesStr = if (ch.imageCount > 0) " • ${ch.imageCount}p" else ""
                                        if (ch.isFree) {
                                            Text(
                                                "[FREE$pagesStr]",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF4CAF50)
                                            )
                                        } else if (ch.canView) {
                                            Text(
                                                "[Tersedia / Unlocked$pagesStr]",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF4CAF50)
                                            )
                                        } else {
                                            Text(
                                                "[PAID / Terkunci$pagesStr]",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFFFF9800)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showKuaikanChapterDialog = false },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Batal")
                            }
                            Button(
                                onClick = {
                                    val selectedChs = info.chapters.filter { it.number in kuaikanSelectedChapters }
                                    if (selectedChs.isEmpty()) {
                                        Toast.makeText(context, "Pilih minimal 1 chapter!", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    showKuaikanChapterDialog = false
                                    scope.launch(Dispatchers.IO) {
                                        val added = BatoEngine.addKuaikanChapters(
                                            context.cacheDir,
                                            selectedChs,
                                            info.title,
                                            kuaikanSession.netscapeCookie.ifBlank { kuaikanSession.rawCookie }
                                        )
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(context, "Menambahkan $added chapter ke queue!", Toast.LENGTH_SHORT).show()
                                            urlInput = ""
                                        }
                                    }
                                },
                                enabled = kuaikanSelectedChapters.isNotEmpty(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Tambah (${kuaikanSelectedChapters.size})")
                            }
                        }
                    }
                }
            }
        }

        if (showScraperDialog) {
            ScraperWebViewDialog(
                url = scraperUrl,
                script = scraperScript,
                onDismiss = {
                    showScraperDialog = false
                    comixAddonVersion = com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)
                    mangagoScriptVersion = MangaGoSyncManager.getInstalledVersionInfo(context)
                    kaganeScriptVersion = KaganeSyncManager.getInstalledVersionInfo(context)
                },
                onQueueUpdated = {
                    comixAddonVersion = com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)
                    mangagoScriptVersion = MangaGoSyncManager.getInstalledVersionInfo(context)
                    kaganeScriptVersion = KaganeSyncManager.getInstalledVersionInfo(context)
                },
                onScrapeSuccess = { title, images, cookie ->
                    showScraperDialog = false
                    comixAddonVersion = com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)
                    mangagoScriptVersion = MangaGoSyncManager.getInstalledVersionInfo(context)
                    kaganeScriptVersion = KaganeSyncManager.getInstalledVersionInfo(context)
                    val patchObj = PatchManager.getPatch(context, selectedSource) ?: installedPatches.find { it.name.equals(selectedSource, ignoreCase = true) }
                    val type = when(selectedSource) {
                        "Ridibooks" -> "ridi"
                        "Bomtoon" -> "bomtoon"
                        "Lezhin" -> "lezhin"
                        "MrBlue" -> "mrblue"
                        "KakaoPage" -> "kakaopage"
                        "TappyToon" -> "tappytoon"
                        "Comix" -> "comix"
                        "MangaGo" -> "mangago"
                        "Kagane" -> "kagane"
                        "KuaikanManhua" -> "kuaikan"
                        else -> patchObj?.type ?: selectedSource.lowercase()
                    }
                    if (type == "kuaikan") {
                        scope.launch(Dispatchers.IO) {
                            try {
                                val rawToSave = cookie.ifBlank {
                                    GeckoCookieExtractor.extractCookieString(context, KuaikanApi.LOGIN_URL)
                                }
                                if (rawToSave.isBlank()) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Cookie kosong! Pastikan Anda sudah login.", Toast.LENGTH_LONG).show()
                                    }
                                    return@launch
                                }
                                val newSession = KuaikanApi.generateSessionFromRawCookie(context, rawToSave)
                                withContext(Dispatchers.Main) {
                                    kuaikanSession = newSession
                                    Toast.makeText(context, "Cookie Netscape (.kuaikan_cookies) berhasil digenerate!", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Gagal membuat cookie: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        return@ScraperWebViewDialog
                    }
                    val resolvedCookie = when(type) {
                        "ridi" -> {
                            val merged = GeckoCookieExtractor.mergeCookieStrings(cookieInput, cookie)
                            if (merged.isNotBlank()) {
                                cookieInput = merged
                                prefs.edit().putString("ridi_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "bomtoon" -> {
                            val merged = GeckoCookieExtractor.mergeCookieStrings(bomtoonCookieInput, cookie)
                            if (merged.isNotBlank()) {
                                bomtoonCookieInput = merged
                                prefs.edit().putString("bomtoon_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "lezhin" -> {
                            val merged = GeckoCookieExtractor.mergeCookieStrings(lezhinCookieInput, cookie)
                            if (merged.isNotBlank()) {
                                lezhinCookieInput = merged
                                prefs.edit().putString("lezhin_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "mrblue" -> {
                            val merged = GeckoCookieExtractor.mergeCookieStrings(mrblueCookieInput, cookie)
                            if (merged.isNotBlank()) {
                                mrblueCookieInput = merged
                                prefs.edit().putString("mrblue_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "kakaopage" -> {
                            val existing = if (kakaopageCookieInput.isNotBlank()) kakaopageCookieInput else prefs.getString("kakaopage_cookie", "") ?: ""
                            val merged = GeckoCookieExtractor.mergeCookieStrings(existing, cookie)
                            if (merged.isNotBlank()) {
                                kakaopageCookieInput = merged
                                prefs.edit().putString("kakaopage_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "tappytoon" -> {
                            val existing = if (tappytoonCookieInput.isNotBlank()) tappytoonCookieInput else prefs.getString("tappytoon_cookie", "") ?: ""
                            val merged = GeckoCookieExtractor.mergeCookieStrings(existing, cookie)
                            if (merged.isNotBlank()) {
                                tappytoonCookieInput = merged
                                prefs.edit().putString("tappytoon_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "mangago" -> {
                            val existing = if (mangagoCookieInput.isNotBlank()) mangagoCookieInput else prefs.getString("mangago_cookie", "") ?: ""
                            val merged = GeckoCookieExtractor.mergeCookieStrings(existing, cookie)
                            if (merged.isNotBlank()) {
                                mangagoCookieInput = merged
                                prefs.edit().putString("mangago_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        "kagane" -> {
                            val existing = if (kaganeCookieInput.isNotBlank()) kaganeCookieInput else prefs.getString("kagane_cookie", "") ?: ""
                            val merged = GeckoCookieExtractor.mergeCookieStrings(existing, cookie)
                            if (merged.isNotBlank()) {
                                kaganeCookieInput = merged
                                prefs.edit().putString("kagane_cookie", merged).apply()
                                merged
                            } else cookie
                        }
                        else -> cookie
                    }

                    scope.launch(Dispatchers.IO) {
                        try {
                            BatoEngine.addDirectJob(context.cacheDir, title, images, resolvedCookie, type)

                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Added ${images.size} images: $title", Toast.LENGTH_SHORT).show()
                                urlInput = ""
                            }
                        } catch(e: Exception) {
                            e.printStackTrace()
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Failed to add job: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            )
        }

        HorizontalDivider()

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { pickRawloaderOutput.launch(null) }, modifier = Modifier.weight(1f)) {
                Text(if (rawloaderOutputUri != null) "Change Output" else "Select Output Folder")
            }
            if (rawloaderOutputUri != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = Uri.parse(rawloaderOutputUri).lastPathSegment ?: "Selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (rawloaderOutputUri == null) {
            Text("Output folder is mandatory for Rawloader!", color = Color.Red, style = MaterialTheme.typography.labelSmall)
        }

        SectionCard(title = "Rawloader Options") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Auto Retry Failed Chapters", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = autoRetry, onCheckedChange = { autoRetry = it })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Skip Stitching (Rawloader)", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = skipStitching, onCheckedChange = {
                    skipStitching = it
                    prefs.edit().putBoolean("rawloader_skip_stitching", it).apply()
                })
            }
        }
        StitchSettingsUI(
            splitHeight = splitHeight, onSplitH = { splitHeight = it },
            outputType = outputType, onOutT = { outputType = it },
            customFileName = customFileName, onFileN = { customFileName = it },
            widthEnforce = widthEnforce, onWidthEn = { widthEnforce = it },
            customWidth = customWidth, onCustW = { customWidth = it },
            sensitivity = sensitivity, onSens = { sensitivity = it },
            ignorable = ignorable, onIgn = { ignorable = it },
            scanStep = scanStep, onScan = { scanStep = it },
            packaging = packagingOption, onPack = { packagingOption = it },
            splitMode = splitMode, onSplitMode = { splitMode = it },
            lowRam = lowRam, onLowRam = { lowRam = it },
            quality = quality, onQuality = { quality = it },
            pdfPassword = pdfPassword, onPdfPass = { pdfPassword = it },
            zipPassword = zipPassword, onZipPass = { zipPassword = it },
            skipStitching = skipStitching, onSkipStitching = {
                skipStitching = it
                prefs.edit().putBoolean("rawloader_skip_stitching", it).apply()
            },
            showPreCheckManual = false,
            currentTemplate = currentTemplate,
            availableTemplates = availableTemplates,
            onLoadTemplate = ::applyTemplate,
            onSaveTemplate = ::saveTemplate,
            onDeleteTemplate = ::deleteTemplate
        )

        val doneCount = queueItems.count { it.status.equals("done", ignoreCase = true) }
        val failedCount = queueItems.count { it.status.equals("failed", ignoreCase = true) }
        val queueSubtitle = buildString {
            append("${queueItems.size} total")
            if (doneCount > 0) append(" • $doneCount done")
            if (failedCount > 0) append(" • $failedCount failed")
        }

        SectionCard(
            title = "Queue",
            subtitle = queueSubtitle,
            trailing = {
                FilledTonalButton(
                    onClick = { scope.launch(Dispatchers.IO) { BatoEngine.clearCompleted(context.cacheDir) } },
                    enabled = doneCount > 0,
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                ) {
                    Text("Clear Done", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        ) {
            Button(
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(12.dp),
                onClick = { isProcessorRunning = !isProcessorRunning },
                enabled = rawloaderOutputUri != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isProcessorRunning) Color(0xFFDC2626) else Color(0xFF16A34A)
                )
            ) {
                Text(
                    text = if (isProcessorRunning) "STOP QUEUE" else "START QUEUE",
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (queueItems.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Text(
                            text = "Queue is empty. Add chapters from a source above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 420.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(380.dp),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(queueItems, key = { it.id }) { item ->
                            QueueItemRow(
                                item = item,
                                onDelete = { id -> scope.launch(Dispatchers.IO) { BatoEngine.removeItem(context.cacheDir, id) } },
                                onRetry = { id -> scope.launch(Dispatchers.IO) { BatoEngine.retryItem(context.cacheDir, id) } },
                                onPause = { id -> scope.launch(Dispatchers.IO) { BatoEngine.pauseItem(context.cacheDir, id) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

fun copyFromTree(ctx: android.content.Context, treeUri: Uri, dest: java.io.File) {
    val root = DocumentFile.fromTreeUri(ctx, treeUri) ?: return
    val imageExts = setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
    val jpgExts = setOf("jpg", "jpeg", "jfif")

    fun copy(doc: DocumentFile, base: java.io.File, isRoot: Boolean) {
        if (doc.isDirectory) {
            if (isRoot) {
                for (child in doc.listFiles()) copy(child, base, false)
            }
            return
        }

        val name = doc.name ?: return
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in imageExts) return

        val isJpg = ext in jpgExts
        val baseName = name.substringBeforeLast('.')

        ctx.contentResolver.openInputStream(doc.uri)?.use { rawIns ->
            val bis = java.io.BufferedInputStream(rawIns, 65536)
            var outFile = java.io.File(base, name)

            if (isJpg) {
                bis.mark(32)
                val header = ByteArray(32)
                val read = bis.read(header)
                bis.reset()

                if (read >= 2) {
                    val headerStr = String(header, 0, read, Charsets.US_ASCII)
                    val isWebp = read >= 12 && headerStr.startsWith("RIFF") && headerStr.substring(8, 12) == "WEBP"
                    val isFakeJpg = headerStr.contains("Fake jpg")
                    val isAvif = read >= 12 && headerStr.substring(4, 12) == "ftypavif"
                    val isJxl = (header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) ||
                            (read >= 12 && (headerStr.substring(4, 8) == "JXL " || headerStr.contains("ftypjxl")))

                    if (isFakeJpg || isWebp || isAvif || isJxl) {
                        val extToUse = if (isJxl) "jxl" else "webp"
                        var targetFile = java.io.File(base, "$baseName.$extToUse")
                        var index = 1
                        while (targetFile.exists()) {
                            targetFile = java.io.File(base, "${baseName}_$index.$extToUse")
                            index += 1
                        }
                        outFile = targetFile
                    }
                }
            }

            outFile.outputStream().buffered(65536).use { outs ->
                bis.copyTo(outs, 65536)
            }
        }
    }
    copy(root, dest, true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    var chooseZip by remember { mutableStateOf(prefs.getBoolean("choose_zip", false)) }
    var choosePdf by remember { mutableStateOf(prefs.getBoolean("choose_pdf", false)) }

    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "choose_zip" || key == "choose_pdf") {
                chooseZip = prefs.getBoolean("choose_zip", false)
                choosePdf = prefs.getBoolean("choose_pdf", false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    var inputUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var outputUri by remember { mutableStateOf<Uri?>(null) }

    var statusText by remember { mutableStateOf("Ready") }
    var inputImageCount by remember { mutableIntStateOf(0) }
    var isPreparing by remember { mutableStateOf(false) }

    // Split options
    var splitModeOption by remember { mutableStateOf("HEIGHT") } // "HEIGHT" or "SPLIT_COUNT"
    var isAutoHeight by remember { mutableStateOf(true) }
    var manualHeightInput by remember { mutableStateOf("5000") }
    var splitCountInput by remember { mutableStateOf("") }

    // Output format
    var outputFormat by remember { mutableStateOf(".png") }
    var quality by remember { mutableIntStateOf(100) }

    // PackAs options
    var packagingOption by remember { mutableStateOf(PackagingOption.FOLDER) }
    var pdfPassword by remember { mutableStateOf("") }
    var zipPassword by remember { mutableStateOf("") }

    val pickInput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) { e.printStackTrace() }
            inputUris = listOf(uri)
            val doc = DocumentFile.fromTreeUri(context, uri)
            statusText = "Selected: ${doc?.name ?: "Unknown"}"

            scope.launch(Dispatchers.IO) {
                val tempDir = File(context.cacheDir, "manual_count_temp_${System.currentTimeMillis()}")
                tempDir.mkdirs()
                copyFromTree(context, uri, tempDir)
                val count = tempDir.listFiles()?.filter { f ->
                    val ext = f.extension.lowercase(Locale.ROOT)
                    ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
                }?.size ?: 0
                tempDir.deleteRecursively()
                withContext(Dispatchers.Main) {
                    inputImageCount = count
                    splitCountInput = count.toString()
                }
            }
        }
    }

    val pickZipInput = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e: Exception) { e.printStackTrace() }
            }
            inputUris = uris
            if (uris.size == 1) {
                val doc = DocumentFile.fromSingleUri(context, uris.first())
                statusText = "Selected ZIP: ${doc?.name ?: "Unknown"}"
            } else {
                statusText = "Selected ${uris.size} ZIP files"
            }

            scope.launch(Dispatchers.IO) {
                val tempDir = File(context.cacheDir, "manual_zip_count_temp_${System.currentTimeMillis()}")
                tempDir.mkdirs()
                uris.forEach { u -> MainActivity.extractFromZip(context, u, tempDir) }
                val count = tempDir.listFiles()?.filter { f ->
                    val ext = f.extension.lowercase(Locale.ROOT)
                    ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
                }?.size ?: 0
                tempDir.deleteRecursively()
                withContext(Dispatchers.Main) {
                    inputImageCount = count
                    splitCountInput = count.toString()
                }
            }
        }
    }

    val pickPdfInput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) { e.printStackTrace() }
            inputUris = listOf(uri)
            val doc = DocumentFile.fromSingleUri(context, uri)
            statusText = "Selected PDF: ${doc?.name ?: "Unknown"}"

            scope.launch(Dispatchers.IO) {
                val tempDir = File(context.cacheDir, "manual_pdf_count_temp_${System.currentTimeMillis()}")
                tempDir.mkdirs()
                MainActivity.extractFromPdf(context, uri, tempDir)
                val count = tempDir.listFiles()?.filter { f ->
                    val ext = f.extension.lowercase(Locale.ROOT)
                    ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
                }?.size ?: 0
                tempDir.deleteRecursively()
                withContext(Dispatchers.Main) {
                    inputImageCount = count
                    splitCountInput = count.toString()
                }
            }
        }
    }

    val pickOutput = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) { e.printStackTrace() }
            outputUri = uri
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (chooseZip) {
                Button(onClick = { pickZipInput.launch(arrayOf("application/zip", "application/x-zip-compressed")) }, enabled = !isPreparing) {
                    Text("Select ZIP")
                }
            } else if (choosePdf) {
                Button(onClick = { pickPdfInput.launch(arrayOf("application/pdf")) }, enabled = !isPreparing) {
                    Text("Select PDF")
                }
            } else {
                Button(onClick = { pickInput.launch(null) }, enabled = !isPreparing) {
                    Text("Select Input Folder")
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = statusText,
                modifier = Modifier.weight(1f),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { pickOutput.launch(null) }, enabled = !isPreparing) { Text("Select Output Folder") }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (outputUri != null) {
                    DocumentFile.fromTreeUri(context, outputUri!!)?.name ?: "Selected"
                } else {
                    if (chooseZip || choosePdf) "Downloads/AstralStitch" else "Same as Input"
                },
                modifier = Modifier.weight(1f),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall
            )
            if (outputUri != null) {
                IconButton(onClick = { outputUri = null }, enabled = !isPreparing) {
                    Icon(Icons.Default.Close, contentDescription = "Clear Output Folder", tint = Color.Red)
                }
            }
        }

        SectionCard(title = "Opsi Pemotongan") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = splitModeOption == "HEIGHT",
                    onClick = { splitModeOption = "HEIGHT" },
                    label = { Text("Height", maxLines = 1, softWrap = false) }
                )
                FilterChip(
                    selected = splitModeOption == "SPLIT_COUNT",
                    onClick = { splitModeOption = "SPLIT_COUNT" },
                    label = { Text("Split Count", maxLines = 1, softWrap = false) }
                )
            }

            if (splitModeOption == "HEIGHT") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto Height", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Initial height sesuai masing-masing gambar input",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isAutoHeight,
                        onCheckedChange = { isAutoHeight = it }
                    )
                }

                if (!isAutoHeight) {
                    OutlinedTextField(
                        value = manualHeightInput,
                        onValueChange = { manualHeightInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Split Height (px)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                OutlinedTextField(
                    value = splitCountInput,
                    onValueChange = { splitCountInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Split Count (Jumlah potongan)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Jumlah gambar input: $inputImageCount") }
                )
            }
        }

        SectionCard(title = "Output & Packaging") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Output Format",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    listOf(".png", ".jpg", ".webp", ".avif").forEach { fmt ->
                        FilterChip(
                            selected = outputFormat == fmt,
                            onClick = { outputFormat = fmt },
                            label = { Text(fmt.uppercase(Locale.ROOT).removePrefix("."), maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }

            if (outputFormat == ".jpg" || outputFormat == ".webp" || outputFormat == ".avif") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Quality",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        StatusBadge(
                            text = "$quality%",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Slider(
                        value = quality.toFloat(),
                        onValueChange = { quality = it.toInt() },
                        valueRange = 50f..100f,
                        steps = 49
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Packaging",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PackagingOption.values().forEach { opt ->
                        FilterChip(
                            selected = packagingOption == opt,
                            onClick = { packagingOption = opt },
                            label = { Text(opt.name, maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }

            if (packagingOption == PackagingOption.ZIP) {
                OutlinedTextField(
                    value = zipPassword,
                    onValueChange = { zipPassword = it },
                    label = { Text("ZIP Password (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }

            if (packagingOption == PackagingOption.PDF) {
                OutlinedTextField(
                    value = pdfPassword,
                    onValueChange = { pdfPassword = it },
                    label = { Text("PDF Password (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
        }

        if (isPreparing) {
            ModernProgressBar(
                progress = null,
                label = "Mempersiapkan gambar...",
                showPercent = false,
                height = 8.dp
            )
        }

        Button(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp),
            onClick = {
                if (inputUris.isEmpty()) {
                    val msg = if (chooseZip) {
                        "Please select ZIP file(s)"
                    } else if (choosePdf) {
                        "Please select a PDF file"
                    } else {
                        "Please select an input folder"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    return@Button
                }

                isPreparing = true

                scope.launch(Dispatchers.IO) {
                    try {
                        val directInDir = if (!chooseZip && !choosePdf && inputUris.size == 1) {
                            StorageHelper.resolveTreeUriToFile(context, inputUris.first())
                        } else {
                            null
                        }

                        val sourceDir = if (directInDir != null) {
                            directInDir
                        } else {
                            val tempInDir = File(context.cacheDir, "manual_input_${System.currentTimeMillis()}")
                            tempInDir.mkdirs()

                            if (chooseZip) {
                                inputUris.forEach { u -> MainActivity.extractFromZip(context, u, tempInDir) }
                            } else if (choosePdf) {
                                inputUris.forEach { u -> MainActivity.extractFromPdf(context, u, tempInDir) }
                            } else {
                                inputUris.forEach { u -> copyFromTree(context, u, tempInDir) }
                            }
                            tempInDir
                        }

                        val files = sourceDir.listFiles()?.filter { f ->
                            val ext = f.extension.lowercase(Locale.ROOT)
                            f.isFile && ext in setOf("png", "jpg", "jpeg", "jfif", "webp", "bmp", "tiff", "tif", "tga", "avif", "jxl")
                        }?.sortedWith(NaturalOrderComparator()) ?: emptyList()

                        if (files.isEmpty()) {
                            withContext(Dispatchers.Main) {
                                isPreparing = false
                                Toast.makeText(context, "Tidak ada gambar yang ditemukan dalam input!", Toast.LENGTH_LONG).show()
                            }
                            return@launch
                        }

                        val imagePaths = ArrayList(files.map { it.absolutePath })

                        // Compute initial cut positions
                        var currY = 0
                        val heights = files.map { file ->
                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(file.absolutePath, options)
                            val h = maxOf(1, options.outHeight)
                            currY += h
                            h
                        }

                        val totalCanvasHeight = currY
                        val initialCutPositions = ArrayList<Int>()

                        if (splitModeOption == "HEIGHT") {
                            if (isAutoHeight) {
                                var runY = 0
                                for (h in heights.dropLast(1)) {
                                    runY += h
                                    initialCutPositions.add(runY)
                                }
                            } else {
                                val splitH = manualHeightInput.toIntOrNull() ?: 5000
                                var runY = splitH
                                while (runY < totalCanvasHeight) {
                                    initialCutPositions.add(runY)
                                    runY += splitH
                                }
                            }
                        } else {
                            val count = splitCountInput.toIntOrNull() ?: files.size
                            if (count > 1) {
                                val stepH = totalCanvasHeight / count
                                for (i in 1 until count) {
                                    initialCutPositions.add(i * stepH)
                                }
                            }
                        }

                        val downloadsDir = File(
                            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                            "AstralStitch"
                        )
                        downloadsDir.mkdirs()

                        val firstUri = inputUris.firstOrNull()
                        val doc = if (firstUri != null) {
                            if (chooseZip || choosePdf) DocumentFile.fromSingleUri(context, firstUri) else DocumentFile.fromTreeUri(context, firstUri)
                        } else null
                        val rawName = doc?.name ?: "ManualStitch_${System.currentTimeMillis()}"
                        val cleanName = if (rawName.endsWith(".zip", ignoreCase = true) || rawName.endsWith(".pdf", ignoreCase = true)) {
                            rawName.substringBeforeLast(".")
                        } else {
                            rawName
                        }
                        val outputName = if (cleanName.endsWith(" [Stitched]", ignoreCase = true)) cleanName else "$cleanName [Stitched]"

                        val directOutParent = when {
                            outputUri != null -> StorageHelper.resolveTreeUriToFile(context, outputUri)
                            !chooseZip && !choosePdf && inputUris.isNotEmpty() -> StorageHelper.resolveTreeUriToFile(context, inputUris.first())
                            else -> StorageHelper.getDirectDownloadsDir(context)
                        }

                        val (targetOutDir, outUriStr) = if (directOutParent != null) {
                            val outDir = File(directOutParent, outputName)
                            outDir.mkdirs()
                            Pair(outDir, null)
                        } else if (outputUri != null) {
                            val tempParent = File(context.cacheDir, "manual_out_parent_${System.currentTimeMillis()}")
                            val tempOutDir = File(tempParent, outputName)
                            tempOutDir.mkdirs()
                            Pair(tempOutDir, outputUri.toString())
                        } else if (!chooseZip && !choosePdf && inputUris.isNotEmpty()) {
                            val tempParent = File(context.cacheDir, "manual_out_parent_${System.currentTimeMillis()}")
                            val tempOutDir = File(tempParent, outputName)
                            tempOutDir.mkdirs()
                            Pair(tempOutDir, inputUris.first().toString())
                        } else {
                            val outDir = File(downloadsDir, outputName)
                            outDir.mkdirs()
                            Pair(outDir, null)
                        }

                        withContext(Dispatchers.Main) {
                            isPreparing = false
                            val intent = Intent(context, ManualStitchActivity::class.java).apply {
                                putStringArrayListExtra("imagePaths", imagePaths)
                                putExtra("initialCutPositions", initialCutPositions.toIntArray())
                                putExtra("outputFolder", targetOutDir.absolutePath)
                                putExtra("outputUri", outUriStr)
                                putExtra("outputType", outputFormat)
                                putExtra("quality", quality)
                                putExtra("packaging", packagingOption.name)
                                putExtra("pdfPassword", pdfPassword)
                                putExtra("zipPassword", zipPassword)
                            }
                            context.startActivity(intent)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            isPreparing = false
                            Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = if (isPreparing) Color.Gray else Color(0xFF4CAF50)),
            enabled = !isPreparing
        ) {
            Text(if (isPreparing) "MEMPERSIAPKAN..." else "START STITCHING")
        }
    }
}

fun copyToTree(
    ctx: android.content.Context,
    src: java.io.File,
    destTree: DocumentFile?,
    mimeOverride: String? = null
) {
    if (destTree == null) return

    fun inferredMime(file: java.io.File): String {
        return when (file.extension.lowercase(Locale.ROOT)) {
            "webp" -> "image/webp"
            "avif" -> "image/avif"
            "jxl" -> "image/jxl"
            "png", "jpg", "jpeg", "bmp", "tiff", "tif", "tga" -> "image/*"
            "zip" -> "application/zip"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    fun upload(
        file: java.io.File,
        parent: DocumentFile,
        existingInParent: Map<String?, DocumentFile>?,
        overrideMime: String? = null
    ) {
        if (file.isDirectory) {
            val existingDir = if (existingInParent != null) {
                existingInParent[file.name]?.takeIf { it.isDirectory }
            } else {
                parent.findFile(file.name)?.takeIf { it.isDirectory }
            }
            val dir = existingDir ?: parent.createDirectory(file.name)!!
            val childMap = if (existingDir != null) {
                dir.listFiles().associateBy { it.name }
            } else {
                emptyMap()
            }
            val children = file.listFiles()?.sortedWith(NaturalOrderComparator()) ?: emptyList()
            for (child in children) {
                upload(child, dir, childMap, null)
            }
        } else {
            val mime = overrideMime ?: inferredMime(file)
            val existing = if (existingInParent != null) {
                existingInParent[file.name]
            } else {
                parent.findFile(file.name)
            }
            if (existing != null) existing.delete()

            val target = parent.createFile(mime, file.name)!!
            ctx.contentResolver.openOutputStream(target.uri, "w")?.use { outs ->
                file.inputStream().buffered(65536).use { ins -> ins.copyTo(outs, 65536) }
                outs.flush()
            }
        }
    }
    upload(src, destTree, null, mimeOverride)
}
