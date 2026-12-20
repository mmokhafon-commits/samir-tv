package com.samir.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import kotlin.math.abs

data class Channel(
    val name: String,
    val logo: String,
    val category: String,
    val url: String
)

class MainActivity : Activity() {

    companion object {
        private const val TAG = "SAMIR_TV"
        private const val LOGO_TAG = "SAMIR_LOGO"
        private const val ACTIVATION_CODE = "0000"
        private const val PREF_ACTIVATED_KEY = "activated_v2"
        private const val SERVER_URL =
            "http://samirvtpi.xyz/get.php?username=Z399N8U&password=9J5YRFF&type=m3u&output=mpegts"
        private const val WHATSAPP_URL = "https://wa.me/32492865905"
        private const val WHATSAPP_LABEL = "Contact sur WhatsApp"

        private const val MAX_PARSE_CHANNELS = 1_000_000
        private const val MAX_CACHE_CHANNELS = 1_000_000
        private const val PROGRESS_STEP_LINES = 50_000
        private const val KEY_FULLSCREEN = "is_fullscreen"
        private const val SEARCH_DEBOUNCE_MS = 160L

        private val PANEL_BOUQUETS = listOf(
            "ARABIC SPORTS",
            "ARABIC FULL",
            "SPAIN",
            "FRANCE",
            "VIP PACKAGES",
            "UNITED KINGDOM",
            "GERMANY",
            "ITALY",
            "PORTUGAL",
            "TURKEY",
            "BELGIUM",
            "NETHERLAND",
            "UNITED STATES",
            "CANADA",
            "LATINO",
            "AFRICA",
            "SWITZERLAND",
            "AUSTRIA",
            "SWEDEN",
            "NORWAY",
            "DENMARK",
            "FINLAND",
            "ICELAND",
            "POLAND",
            "ROMANIA",
            "GREECE",
            "CYPRUS",
            "MALTA",
            "BRAZIL",
            "CARIBBEAN",
            "AUSTRALIA",
            "NEW ZEALAND",
            "INDIA",
            "ASIA",
            "ISRAEL",
            "CZECH",
            "RUSSIA",
            "UKRAINE",
            "LITHUANIA",
            "GEORGIA",
            "ARMENIA",
            "HUNGARIA",
            "AZERBAIJAN",
            "ESTONIA",
            "LATVIA",
            "SLOVAKIA",
            "ALBANIA",
            "EXYU",
            "BULGARIA",
            "VOD | ENGLISH",
            "VOD | FRENCH",
            "VOD | SPAIN",
            "VOD | GERMANY",
            "VOD | ARABIC",
            "VOD | TURKEY",
            "SRS | ARABIC",
            "SRS | ENGLISH",
            "SRS | FRENCH",
            "SRS | GERMANY",
            "SRS | SPAIN",
            "SRS | TURKEY"
        )

        private val PRIORITY_CATEGORIES =
            listOf("All Channels") + PANEL_BOUQUETS + listOf("Movies", "Series", "Other")

        private val BADGE_COLORS = intArrayOf(
            Color.rgb(0, 122, 224),
            Color.rgb(16, 148, 112),
            Color.rgb(156, 74, 189),
            Color.rgb(214, 102, 36),
            Color.rgb(58, 96, 176),
            Color.rgb(184, 52, 92),
            Color.rgb(38, 134, 166),
            Color.rgb(112, 126, 42)
        )
    }

    private lateinit var root: LinearLayout
    private lateinit var categoryBar: LinearLayout
    private lateinit var channelList: ListView
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var whatsappBanner: TextView
    private lateinit var errorText: TextView
    private lateinit var searchBox: EditText
    private lateinit var channelAdapter: ChannelAdapter
    private lateinit var fullscreenButton: TextView

    private lateinit var loadBannerButton: LinearLayout
    private lateinit var loadBannerLabel: TextView
    private lateinit var loadBannerProgress: ProgressBar

    private lateinit var contentContainer: FrameLayout
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var overlayTitle: TextView
    private lateinit var overlayCount: TextView
    private lateinit var overlayProgress: ProgressBar

    private var player: ExoPlayer? = null
    private var updateMediaPlayer: MediaPlayer? = null
    private var channels: MutableList<Channel> = mutableListOf()
    private var categoriesCache: List<String> = listOf("All Channels")
    private var channelsForDisplay: List<Channel> = emptyList()

    private var selectedCategory = "All Channels"
    private var searchQuery = ""
    private var wideLayout = false
    private var fullscreen = false

    private var topInset = 0
    private var bottomInset = 0
    private var leftInset = 0
    private var rightInset = 0
    private val loadingPlaylist = AtomicBoolean(false)
    private val filterGeneration = AtomicInteger(0)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingSearchRunnable: Runnable? = null

    private val ioExecutor = Executors.newFixedThreadPool(2)
    private val logoExecutor = Executors.newFixedThreadPool(4)

    private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L)
        .toInt()
        .coerceAtLeast(2048)

    private val logoCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.byteCount / 1024
    }

    private val badgeCache = object : LruCache<String, Bitmap>(2048) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.byteCount / 1024
    }

    private val bg = Color.rgb(10, 15, 27)
    private val panel = Color.rgb(19, 28, 45)
    private val itemColor = Color.rgb(29, 42, 63)
    private val blue = Color.rgb(0, 145, 255)
    private val white = Color.WHITE
    private val muted = Color.rgb(155, 172, 195)

    private val prefs by lazy {
        getSharedPreferences("samir_tv", MODE_PRIVATE)
    }

    private val cacheFile: File
        get() = File(filesDir, "samir_channels_cache.bin")

    private val legacyCacheFile: File
        get() = File(filesDir, "samir_channels_cache.tsv")

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun playUpdateSound() {
        try {
            val resId = resources.getIdentifier("update_sound", "raw", packageName)
            if (resId == 0) {
                Log.w(TAG, "update_sound not found in res/raw")
                return
            }

            updateMediaPlayer?.release()
            updateMediaPlayer = null

            val mp = MediaPlayer.create(this, resId) ?: return
            updateMediaPlayer = mp
            mp.setOnCompletionListener { playerInstance ->
                playerInstance.release()
                if (updateMediaPlayer === playerInstance) {
                    updateMediaPlayer = null
                }
            }
            mp.setOnErrorListener { playerInstance, _, _ ->
                playerInstance.release()
                if (updateMediaPlayer === playerInstance) {
                    updateMediaPlayer = null
                }
                true
            }
            mp.start()
        } catch (e: Exception) {
            Log.w(TAG, "Failed playing update sound: ${e.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        fullscreen = savedInstanceState?.getBoolean(KEY_FULLSCREEN, false) ?: false

        val cfg = resources.configuration
        wideLayout = cfg.screenWidthDp >= 600 || cfg.screenWidthDp > cfg.screenHeightDp

        player = ExoPlayer.Builder(this).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    runOnUiThread {
                        showError("${error.errorCodeName}\n${error.message ?: ""}")
                    }
                }

                override fun onPlaybackStateChanged(state: Int) {
                    runOnUiThread {
                        status.text = when (state) {
                            Player.STATE_BUFFERING -> "BUFFERING..."
                            Player.STATE_READY -> "NOW PLAYING"
                            Player.STATE_ENDED -> "PLAYBACK ENDED"
                            else -> status.text
                        }
                    }
                }
            })
        }

        createInterface()
        setupInsetsListener()
        if (fullscreen) {
            applyFullscreenUi(true)
        }

        if (prefs.getBoolean(PREF_ACTIVATED_KEY, false)) {
            openApplication()
        } else {
            showActivationDialog()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_FULLSCREEN, fullscreen)
        super.onSaveInstanceState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val newWide = newConfig.screenWidthDp >= 600 || newConfig.screenWidthDp > newConfig.screenHeightDp
        if (!fullscreen && newWide != wideLayout) {
            wideLayout = newWide
            val existingChannels = channels.toMutableList()
            createInterface()
            setupInsetsListener()
            if (existingChannels.isNotEmpty()) {
                setChannelsData(existingChannels)
            } else {
                updateLoadBannerState(loading = loadingPlaylist.get(), hasChannels = false)
            }
        }
    }

    private fun setupInsetsListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.statusBars() or
                        WindowInsets.Type.navigationBars() or
                        WindowInsets.Type.displayCutout()
                )
                leftInset = bars.left
                topInset = bars.top
                rightInset = bars.right
                bottomInset = bars.bottom
                applyRootPadding()
                insets
            }
            root.requestApplyInsets()
        } else {
            @Suppress("DEPRECATION")
            root.setOnApplyWindowInsetsListener { _, insets ->
                leftInset = insets.systemWindowInsetLeft
                topInset = insets.systemWindowInsetTop
                rightInset = insets.systemWindowInsetRight
                bottomInset = insets.systemWindowInsetBottom
                applyRootPadding()
                insets
            }
            root.requestApplyInsets()
        }
    }

    private fun applyRootPadding() {
        if (fullscreen) {
            root.setPadding(0, 0, 0, 0)
            return
        }
        val extraTop = dp(10)
        val extraBottom = dp(14)
        val sidePad = dp(12)
        root.setPadding(
            maxOf(sidePad, leftInset + dp(4)),
            topInset + extraTop,
            maxOf(sidePad, rightInset + dp(4)),
            bottomInset + extraBottom
        )
    }

    private fun rounded(color: Int, radius: Int = 12): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun bannerBackground(loading: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (loading) {
                intArrayOf(Color.rgb(0, 108, 212), Color.rgb(12, 152, 232))
            } else {
                intArrayOf(Color.rgb(0, 128, 238), Color.rgb(22, 168, 255))
            }
        ).apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.argb(120, 175, 224, 255))
        }

    private fun updateLoadBannerState(loading: Boolean, hasChannels: Boolean, textOverride: String? = null) {
        if (!::loadBannerButton.isInitialized) return
        if (loading) {
            loadBannerButton.visibility = View.VISIBLE
            loadBannerButton.isEnabled = false
            loadBannerButton.background = bannerBackground(true)
            loadBannerProgress.visibility = View.VISIBLE
            loadBannerLabel.text = textOverride ?: "LOADING CHANNELS..."
        } else if (!hasChannels) {
            loadBannerButton.visibility = View.VISIBLE
            loadBannerButton.isEnabled = true
            loadBannerButton.background = bannerBackground(false)
            loadBannerProgress.visibility = View.GONE
            loadBannerLabel.text = textOverride ?: "↻  LOAD CHANNELS FROM SERVER"
        } else {
            loadBannerButton.visibility = View.GONE
            loadBannerButton.isEnabled = true
            loadBannerProgress.visibility = View.GONE
        }
    }

    private fun setLoadingOverlay(
        visible: Boolean,
        titleText: String = "SYNCING PLAYLIST",
        countText: String = "0 channels",
        progressValue: Int? = null
    ) {
        if (!::loadingOverlay.isInitialized) return
        loadingOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            overlayTitle.text = titleText
            overlayCount.text = countText
            if (progressValue != null) {
                overlayProgress.isIndeterminate = false
                overlayProgress.progress = progressValue.coerceIn(0, 100)
            } else {
                overlayProgress.isIndeterminate = true
            }
        }
    }

    private fun exitFullscreenButtonBackground(): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.argb(210, 195, 38, 52))
            setStroke(dp(1), Color.argb(235, 255, 115, 128))
            cornerRadius = dp(7).toFloat()
        }

    private fun normalFullscreenButtonBackground(): GradientDrawable =
        rounded(Color.argb(175, 40, 40, 40), 8)

    private fun styleFullscreenButton(isFullscreen: Boolean) {
        val params = fullscreenButton.layoutParams as? FrameLayout.LayoutParams
        if (isFullscreen) {
            fullscreenButton.text = "×"
            fullscreenButton.textSize = 15f
            fullscreenButton.setPadding(0, 0, 0, 0)
            fullscreenButton.background = exitFullscreenButtonBackground()
            if (params != null) {
                params.width = dp(32)
                params.height = dp(28)
                params.gravity = Gravity.TOP or Gravity.END
                params.setMargins(0, dp(6), dp(6), 0)
                fullscreenButton.layoutParams = params
            }
        } else {
            fullscreenButton.text = "⛶"
            fullscreenButton.textSize = 23f
            fullscreenButton.setPadding(dp(6), dp(2), dp(6), dp(2))
            fullscreenButton.background = normalFullscreenButtonBackground()
            if (params != null) {
                params.width = dp(44)
                params.height = dp(40)
                params.gravity = Gravity.TOP or Gravity.END
                params.setMargins(0, dp(8), dp(8), 0)
                fullscreenButton.layoutParams = params
            }
        }
    }

    private fun extractInitials(channelName: String): String {
        val cleaned = channelName
            .replace(Regex("""[#•*_\-|:\[\]()]+"""), " ")
            .replace(Regex("""\b(FHD|UHD|4K|HD|SD|HEVC|VIP|RAW)\b""", RegexOption.IGNORE_CASE), " ")
            .trim()
        val tokens = cleaned.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return "TV"
        if (tokens.size == 1) {
            val word = tokens[0].filter { it.isLetterOrDigit() }
            return (if (word.isNotEmpty()) word else tokens[0]).take(2).uppercase()
        }
        val firstChar = tokens[0].firstOrNull { it.isLetterOrDigit() } ?: tokens[0].first()
        val secondToken = tokens.drop(1).firstOrNull { t -> t.any { it.isLetter() } } ?: tokens[1]
        val secondChar = secondToken.firstOrNull { it.isLetterOrDigit() } ?: secondToken.first()
        return "$firstChar$secondChar".uppercase()
    }

    private fun buildLetterBadgeDrawable(channelName: String): Drawable {
        val initials = extractInitials(channelName)
        val colorIndex = abs(channelName.lowercase().hashCode()) % BADGE_COLORS.size
        val key = "$initials|$colorIndex"

        badgeCache.get(key)?.let { cached ->
            return BitmapDrawable(resources, cached)
        }

        val size = dp(42).coerceAtLeast(32)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BADGE_COLORS[colorIndex]
        }
        canvas.drawRoundRect(rect, dp(9).toFloat(), dp(9).toFloat(), bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
            color = Color.argb(90, 255, 255, 255)
        }
        val borderRect = RectF(rect).apply { inset(0.5f, 0.5f) }
        canvas.drawRoundRect(borderRect, dp(9).toFloat(), dp(9).toFloat(), borderPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = if (initials.length == 1) size * 0.46f else size * 0.34f
        }
        val textY = rect.centerY() - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(initials, rect.centerX(), textY, textPaint)

        badgeCache.put(key, bitmap)
        return BitmapDrawable(resources, bitmap)
    }

    private fun openApplication() {
        val hasLocalCache = cacheFile.exists() || legacyCacheFile.exists()
        status.text = if (hasLocalCache) "READY" else "NO SAVED CHANNELS • TAP BANNER OR ↻ TO UPDATE"
        updateLoadBannerState(loading = false, hasChannels = hasLocalCache)
        ioExecutor.execute {
            val cached = readCachedChannels()
            runOnUiThread {
                if (cached.isNotEmpty()) {
                    setChannelsData(cached)
                    status.text = "SAVED CHANNELS (${cached.size})"
                    updateLoadBannerState(loading = false, hasChannels = true)
                } else {
                    updateStats()
                    status.text = "NO SAVED CHANNELS • TAP BANNER OR ↻ TO UPDATE"
                    updateLoadBannerState(loading = false, hasChannels = false)
                }
            }
        }
    }

    private fun openWhatsAppDirect() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP_URL)))
        } catch (e: Exception) {
            Log.w(TAG, "Failed opening WhatsApp link: ${e.message}")
            Toast.makeText(this, "Unable to open WhatsApp", Toast.LENGTH_SHORT).show()
        }
    }

    private fun normalizeBouquetName(raw: String): String =
        raw.uppercase()
            .replace(Regex("""\s*\|\s*"""), " | ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun matchBouquetExactOrPrefix(raw: String): String? {
        val norm = normalizeBouquetName(raw)
        if (norm.isBlank()) return null

        for (bouquet in PANEL_BOUQUETS) {
            if (norm == bouquet) return bouquet
        }

        if (norm.contains("PORTUG")) return "PORTUGAL"
        if (norm.contains("TURK") && !norm.startsWith("VOD") && !norm.startsWith("SRS")) return "TURKEY"
        if (norm.contains("ITAL")) return "ITALY"
        if (norm.contains("GERM") && !norm.startsWith("VOD") && !norm.startsWith("SRS")) return "GERMANY"
        if ((norm.contains("UK") || norm.contains("ENGL") || norm.contains("UNITED KINGDOM"))
            && !norm.startsWith("VOD") && !norm.startsWith("SRS")) return "UNITED KINGDOM"

        if (norm.startsWith("VOD")) {
            return when {
                norm.contains("ARAB") -> "VOD | ARABIC"
                norm.contains("FRENCH") || norm.contains("FRANCE") -> "VOD | FRENCH"
                norm.contains("SPAIN") || norm.contains("SPANISH") -> "VOD | SPAIN"
                norm.contains("GERM") -> "VOD | GERMANY"
                norm.contains("TURK") -> "VOD | TURKEY"
                norm.contains("ENG") -> "VOD | ENGLISH"
                else -> "Movies"
            }
        }
        if (norm.startsWith("SRS") || norm.contains("SERIES")) {
            return when {
                norm.contains("ARAB") -> "SRS | ARABIC"
                norm.contains("FRENCH") || norm.contains("FRANCE") -> "SRS | FRENCH"
                norm.contains("SPAIN") || norm.contains("SPANISH") -> "SRS | SPAIN"
                norm.contains("GERM") -> "SRS | GERMANY"
                norm.contains("TURK") -> "SRS | TURKEY"
                norm.contains("ENG") -> "SRS | ENGLISH"
                else -> "Series"
            }
        }

        for (bouquet in PANEL_BOUQUETS) {
            if (norm.startsWith(bouquet) || norm.endsWith(bouquet)) {
                return bouquet
            }
        }
        return null
    }

    private fun inferCategory(rawCategory: String, name: String, url: String, fromCache: Boolean): String {
        val cleaned = rawCategory.trim()
        if (cleaned.isNotBlank() && !cleaned.equals("Other", ignoreCase = true)) {
            matchBouquetExactOrPrefix(cleaned)?.let { return it }
            return normalizeBouquetName(cleaned)
        }

        if (fromCache) return "Other"

        val lowerUrl = url.lowercase()
        if (lowerUrl.contains("/series/")) return "Series"
        if (lowerUrl.contains("/movie/")) return "Movies"

        val upperName = name.uppercase()
        return when {
            upperName.startsWith("AR ") || upperName.startsWith("AR-") || upperName.startsWith("MA ") -> "ARABIC FULL"
            upperName.startsWith("ES ") || upperName.startsWith("ES-") -> "SPAIN"
            upperName.startsWith("FR ") || upperName.startsWith("FR-") -> "FRANCE"
            upperName.startsWith("DE ") || upperName.startsWith("DE-") -> "GERMANY"
            upperName.startsWith("UK ") || upperName.startsWith("EN ") -> "UNITED KINGDOM"
            upperName.startsWith("IT ") || upperName.startsWith("IT-") -> "ITALY"
            upperName.startsWith("PT ") || upperName.startsWith("PT-") -> "PORTUGAL"
            upperName.startsWith("TR ") || upperName.startsWith("TR-") -> "TURKEY"
            else -> "Other"
        }
    }

    private fun sortCategories(raw: Collection<String>): List<String> {
        val distinct = raw.filter { it.isNotBlank() && it != "All Channels" }.distinct()
        val ordered = mutableListOf("All Channels")
        for (p in PRIORITY_CATEGORIES) {
            if (p != "All Channels" && distinct.contains(p)) {
                ordered.add(p)
            }
        }
        val remaining = distinct.filterNot { ordered.contains(it) }.sorted()
        ordered.addAll(remaining)
        return ordered
    }

    private fun setChannelsData(list: MutableList<Channel>) {
        channels = list
        categoriesCache = sortCategories(channels.map { it.category })
        if (selectedCategory !in categoriesCache) {
            selectedCategory = "All Channels"
        }
        updateLoadBannerState(loading = loadingPlaylist.get(), hasChannels = channels.isNotEmpty())
        renderChannels()
    }

    private fun createInterface() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(28), dp(12), dp(24))
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.samir_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = rounded(blue, 12)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                }
            }
        }
        header.addView(logo, LinearLayout.LayoutParams(dp(45), dp(45)))

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }

        val title = TextView(this).apply {
            text = "SAMIR TV"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
        }

        val subtitle = TextView(this).apply {
            text = "YOUR ENTERTAINMENT"
            textSize = 9f
            letterSpacing = 0.15f
            setTextColor(muted)
        }

        brand.addView(title)
        brand.addView(subtitle)
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))

        val refreshButton = TextView(this).apply {
            text = "↻"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(white)
            background = rounded(itemColor, 12)
            setOnClickListener { confirmManualRefresh() }
        }
        header.addView(refreshButton, LinearLayout.LayoutParams(dp(45), dp(43)))

        root.addView(header, LinearLayout.LayoutParams(-1, dp(58)))

        status = TextView(this).apply {
            text = "STARTING..."
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(blue)
            setPadding(dp(8), dp(5), dp(8), dp(2))
        }
        root.addView(status)

        stats = TextView(this).apply {
            text = "CHANNELS: 0  |  CATEGORIES: 0"
            textSize = 11f
            setTextColor(muted)
            setPadding(dp(8), dp(2), dp(8), dp(7))
        }
        root.addView(stats)

        loadBannerButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = bannerBackground(false)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { loadPlaylist(SERVER_URL) }
        }

        loadBannerProgress = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        }
        loadBannerButton.addView(
            loadBannerProgress,
            LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                setMargins(0, 0, dp(10), 0)
            }
        )

        loadBannerLabel = TextView(this).apply {
            text = "↻  LOAD CHANNELS FROM SERVER"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        loadBannerButton.addView(loadBannerLabel)

        root.addView(
            loadBannerButton,
            LinearLayout.LayoutParams(-1, dp(48)).apply {
                setMargins(dp(2), dp(2), dp(2), dp(8))
            }
        )

        errorText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(255, 115, 115))
            setPadding(dp(8), dp(5), dp(8), dp(5))
            visibility = View.GONE
        }
        root.addView(errorText)

        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = true
            setBackgroundColor(Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            controllerShowTimeoutMs = 3500
        }

        fullscreenButton = TextView(this).apply {
            text = "⛶"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = normalFullscreenButtonBackground()
            setOnClickListener { toggleFullscreen() }
        }

        playerView.addView(
            fullscreenButton,
            FrameLayout.LayoutParams(dp(44), dp(40), Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(8), dp(8), 0)
            }
        )

        val playerParams = LinearLayout.LayoutParams(-1, 0, 1.15f).apply {
            setMargins(dp(2), dp(3), dp(2), dp(10))
        }
        root.addView(playerView, playerParams)

        contentContainer = FrameLayout(this)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(panel, 14)
            setPadding(dp(6), dp(6), dp(6), dp(10))
        }

        if (wideLayout) {
            val sidebar = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }

            val categoryTitle = TextView(this).apply {
                text = "CATEGORIES"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(muted)
                setPadding(dp(8), dp(8), dp(8), dp(12))
            }
            sidebar.addView(categoryTitle)

            val categoryScroll = ScrollView(this)
            categoryBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            categoryScroll.addView(categoryBar)

            sidebar.addView(categoryScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            content.addView(sidebar, LinearLayout.LayoutParams(dp(155), -1))

            val separator = View(this).apply { setBackgroundColor(Color.rgb(42, 56, 76)) }
            content.addView(separator, LinearLayout.LayoutParams(dp(1), -1))

            content.addView(createChannelPanel(false), LinearLayout.LayoutParams(0, -1, 1f))
        } else {
            content.orientation = LinearLayout.VERTICAL
            categoryBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

            val categoryScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(categoryBar)
            }
            content.addView(categoryScroll, LinearLayout.LayoutParams(-1, dp(49)))
            content.addView(createChannelPanel(true), LinearLayout.LayoutParams(-1, 0, 1f))
        }

        contentContainer.addView(content, FrameLayout.LayoutParams(-1, -1))
        contentContainer.addView(createLoadingOverlay(), FrameLayout.LayoutParams(-1, -1))

        root.addView(contentContainer, LinearLayout.LayoutParams(-1, 0, 1.8f))

        whatsappBanner = TextView(this).apply {
            visibility = View.VISIBLE
            text = WHATSAPP_LABEL
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(22, 128, 76))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.argb(160, 110, 231, 168))
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { openWhatsAppDirect() }
        }
        root.addView(
            whatsappBanner,
            LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(2), dp(6), dp(2), dp(2))
            }
        )

        setContentView(root)
    }

    private fun createLoadingOverlay(): LinearLayout {
        loadingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setBackgroundColor(Color.argb(225, 10, 15, 27))
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(22), dp(22), dp(22))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(140, 0, 145, 255))
            }
        }

        overlayTitle = TextView(this).apply {
            text = "SYNCING PLAYLIST"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(white)
            gravity = Gravity.CENTER
        }
        card.addView(overlayTitle)

        overlayCount = TextView(this).apply {
            text = "Preparing server stream..."
            textSize = 12f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(14))
        }
        card.addView(overlayCount)

        overlayProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            progressTintList = android.content.res.ColorStateList.valueOf(blue)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(itemColor)
        }
        card.addView(overlayProgress, LinearLayout.LayoutParams(-1, dp(8)))

        loadingOverlay.addView(card, LinearLayout.LayoutParams(-1, -2))
        return loadingOverlay
    }

    private fun confirmManualRefresh() {
        if (channels.isEmpty()) {
            loadPlaylist(SERVER_URL)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Update Channels")
            .setMessage("Download the latest playlist from the server now?")
            .setPositiveButton("UPDATE") { _, _ -> loadPlaylist(SERVER_URL) }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun toggleFullscreen() {
        fullscreen = !fullscreen
        applyFullscreenUi(fullscreen)
    }

    private fun applyFullscreenUi(enable: Boolean) {
        if (enable) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                child.visibility = if (child === playerView) View.VISIBLE else View.GONE
            }
            applyRootPadding()
            playerView.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            styleFullscreenButton(true)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            setSystemBarsVisible(false)
        } else {
            restoreNormalScreen()
        }
    }

    private fun restoreNormalScreen() {
        fullscreen = false
        applyRootPadding()
        for (i in 0 until root.childCount) {
            root.getChildAt(i).visibility = View.VISIBLE
        }
        if (::errorText.isInitialized && errorText.text.isNullOrBlank()) {
            errorText.visibility = View.GONE
        }
        updateLoadBannerState(loading = loadingPlaylist.get(), hasChannels = channels.isNotEmpty())
        playerView.layoutParams = LinearLayout.LayoutParams(-1, 0, 1.15f).apply {
            setMargins(dp(2), dp(3), dp(2), dp(10))
        }
        styleFullscreenButton(false)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        setSystemBarsVisible(true)
    }

    private fun setSystemBarsVisible(visible: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            if (visible) {
                controller.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            } else {
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            if (visible) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            } else {
                window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (fullscreen) restoreNormalScreen() else super.onBackPressed()
    }

    private fun showActivationDialog() {
        val input = EditText(this).apply {
            hint = "Enter activation code"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("SAMIR TV")
            .setMessage("Enter your activation code to continue.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("ACTIVATE", null)
            .setNegativeButton("EXIT") { _, _ -> finish() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (input.text.toString().trim() == ACTIVATION_CODE) {
                    prefs.edit().putBoolean(PREF_ACTIVATED_KEY, true).apply()
                    dialog.dismiss()
                    openApplication()
                } else {
                    input.error = "Incorrect activation code"
                }
            }
        }
        dialog.show()
    }

    private fun createChannelPanel(includeSearch: Boolean): LinearLayout {
        val panelLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(4), dp(5), dp(4))
        }

        if (includeSearch || wideLayout) {
            searchBox = EditText(this).apply {
                hint = "Search channels..."
                textSize = 13f
                setSingleLine(true)
                setTextColor(white)
                setHintTextColor(muted)
                setPadding(dp(12), 0, dp(12), 0)
                background = rounded(itemColor, 10)
                inputType = InputType.TYPE_CLASS_TEXT
                imeOptions = EditorInfo.IME_ACTION_NONE

                setOnEditorActionListener { _, _, _ ->
                    renderChannelItemsAsync()
                    true
                }

                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        searchQuery = s?.toString()?.trim() ?: ""
                        scheduleChannelFilter()
                    }
                    override fun afterTextChanged(s: Editable?) {}
                })
            }
            panelLayout.addView(searchBox, LinearLayout.LayoutParams(-1, dp(43)))
        }

        channelList = ListView(this).apply {
            dividerHeight = dp(4)
            divider = null
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            itemsCanFocus = false
            clipToPadding = false
            setPadding(0, dp(4), 0, dp(16))
        }

        channelAdapter = ChannelAdapter()
        channelList.adapter = channelAdapter
        channelList.setOnItemClickListener { _, _, position, _ ->
            channelsForDisplay.getOrNull(position)?.let { playChannel(it) }
        }

        panelLayout.addView(channelList, LinearLayout.LayoutParams(-1, 0, 1f))
        return panelLayout
    }

    private fun scheduleChannelFilter() {
        pendingSearchRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { renderChannelItemsAsync() }
        pendingSearchRunnable = runnable
        mainHandler.postDelayed(runnable, SEARCH_DEBOUNCE_MS)
    }

    private fun showError(message: String) {
        status.text = "CONNECTION ERROR"
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    private fun resolveHostViaDoh(host: String): String? {
        val endpoints = listOf(
            "https://dns.google/resolve?name=$host&type=A",
            "https://cloudflare-dns.com/dns-query?name=$host&type=A"
        )
        for (endpoint in endpoints) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/dns-json")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val match = Regex(""""data"\s*:\s*"(\d+\.\d+\.\d+\.\d+)"""").find(body)
                    if (match != null) return match.groupValues[1]
                }
            } catch (_: Exception) {
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun openPlaylistConnection(address: String): HttpURLConnection {
        val originalUrl = URL(address)
        val directConn = (originalUrl.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 90000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 SAMIR-TV/2.4")
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Accept-Encoding", "gzip")
        }
        try {
            directConn.connect()
            return directConn
        } catch (e: UnknownHostException) {
            directConn.disconnect()
            val host = originalUrl.host
            val resolvedIp = if (!host.isNullOrBlank()) resolveHostViaDoh(host) else null
                ?: throw e

            val portPart = if (originalUrl.port != -1) ":${originalUrl.port}" else ""
            val filePart = originalUrl.file ?: ""
            val ipUrl = URL("${originalUrl.protocol}://$resolvedIp$portPart$filePart")
            return (ipUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 90000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("Host", host)
                setRequestProperty("User-Agent", "Mozilla/5.0 SAMIR-TV/2.4")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "gzip")
                connect()
            }
        }
    }

    private fun loadPlaylist(address: String) {
        if (!loadingPlaylist.compareAndSet(false, true)) {
            Toast.makeText(this, "Already updating...", Toast.LENGTH_SHORT).show()
            return
        }

        playUpdateSound()

        status.text = "CONNECTING TO SERVER..."
        errorText.visibility = View.GONE
        updateLoadBannerState(loading = true, hasChannels = channels.isNotEmpty(), textOverride = "CONNECTING TO SERVER...")
        setLoadingOverlay(true, "CONNECTING TO SERVER", "Downloading M3U playlist...", null)

        ioExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = openPlaylistConnection(address)

                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IOException("HTTP $code: ${connection.responseMessage}")
                }

                val bufferedNet = BufferedInputStream(connection.inputStream, 131072)
                val decodedStream = if ("gzip".equals(connection.contentEncoding, ignoreCase = true)) {
                    GZIPInputStream(bufferedNet, 131072)
                } else {
                    bufferedNet
                }

                var reachedLimit = false
                val result = BufferedReader(InputStreamReader(decodedStream, Charsets.UTF_8), 131072).use { reader ->
                    parsePlaylist(reader, MAX_PARSE_CHANNELS) { count, capped ->
                        reachedLimit = capped
                        val pct = ((count.toFloat() / MAX_PARSE_CHANNELS) * 100f).toInt().coerceIn(5, 85)
                        runOnUiThread {
                            val msg = if (capped) "CAPPED AT $count CHANNELS" else "READING PLAYLIST: $count"
                            status.text = msg
                            updateLoadBannerState(
                                loading = true,
                                hasChannels = channels.isNotEmpty(),
                                textOverride = "LOADING... $count CHANNELS"
                            )
                            setLoadingOverlay(
                                true,
                                if (capped) "PLAYLIST CAPPED" else "READING CHANNELS",
                                "$count channels parsed",
                                pct
                            )
                        }
                    }
                }

                if (result.isEmpty()) {
                    throw IOException("No channels found in playlist.")
                }

                runOnUiThread {
                    updateLoadBannerState(
                        loading = true,
                        hasChannels = channels.isNotEmpty(),
                        textOverride = "SAVING CACHE..."
                    )
                    setLoadingOverlay(true, "SAVING CACHE", "Storing ${result.size} channels locally...", 94)
                }
                saveCachedChannels(result)

                runOnUiThread {
                    selectedCategory = "All Channels"
                    searchQuery = ""
                    if (::searchBox.isInitialized) searchBox.setText("")
                    setChannelsData(result)
                    errorText.visibility = View.GONE
                    val capNote = if (reachedLimit) " (CAPPED)" else ""
                    status.text = "SERVER CONNECTED • ${channels.size} CHANNELS$capNote"
                    loadingPlaylist.set(false)
                    updateLoadBannerState(loading = false, hasChannels = true)
                    setLoadingOverlay(false)
                }
            } catch (e: OutOfMemoryError) {
                runOnUiThread {
                    loadingPlaylist.set(false)
                    updateLoadBannerState(loading = false, hasChannels = channels.isNotEmpty())
                    setLoadingOverlay(false)
                    showError("OutOfMemoryError: Playlist exceeded device memory.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    loadingPlaylist.set(false)
                    updateLoadBannerState(loading = false, hasChannels = channels.isNotEmpty())
                    setLoadingOverlay(false)
                    showError("${e.javaClass.simpleName}: ${e.message}")
                }
            } finally {
                connection?.disconnect()
                loadingPlaylist.set(false)
            }
        }
    }

    private fun extractAttrFast(line: String, key: String): String {
        val marker = "$key=\""
        var start = line.indexOf(marker)
        if (start == -1) {
            val singleMarker = "$key='"
            start = line.indexOf(singleMarker)
            if (start == -1) return ""
            val valueStart = start + singleMarker.length
            val end = line.indexOf('\'', valueStart)
            return if (end != -1) line.substring(valueStart, end) else ""
        }
        val valueStart = start + marker.length
        val end = line.indexOf('"', valueStart)
        return if (end != -1) line.substring(valueStart, end) else ""
    }

    private fun parsePlaylist(
        reader: BufferedReader,
        maxChannels: Int,
        onProgress: (Int, Boolean) -> Unit
    ): MutableList<Channel> {
        val result = ArrayList<Channel>(minOf(maxChannels, 16384))
        var name = ""
        var logo = ""
        var rawCategory = ""
        var lineCount = 0
        var reachedLimit = false
        var lastUiMs = 0L

        for (line in reader.lineSequence()) {
            lineCount++
            val value = line.trim()

            if (value.startsWith("#EXTINF", true)) {
                val commaIdx = value.lastIndexOf(',')
                name = if (commaIdx != -1) value.substring(commaIdx + 1).trim() else "Unknown"
                logo = extractAttrFast(value, "tvg-logo")
                rawCategory = extractAttrFast(value, "group-title")
            } else if (value.startsWith("http://") || value.startsWith("https://")) {
                if (name.isNotBlank()) {
                    val category = inferCategory(rawCategory, name, value, fromCache = false)
                    result.add(Channel(name, logo, category, value))
                    if (result.size >= maxChannels) {
                        reachedLimit = true
                        break
                    }
                }
                name = ""
                logo = ""
                rawCategory = ""
            }

            if (lineCount % PROGRESS_STEP_LINES == 0) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastUiMs >= 400L) {
                    lastUiMs = now
                    onProgress(result.size, reachedLimit)
                }
            }
        }

        if (reachedLimit || result.isNotEmpty()) {
            onProgress(result.size, reachedLimit)
        }
        return result
    }

    private fun saveCachedChannels(list: List<Channel>) {
        try {
            val tempFile = File(filesDir, "samir_channels_cache.tmp")
            DataOutputStream(BufferedOutputStream(tempFile.outputStream(), 131072)).use { out ->
                val count = minOf(list.size, MAX_CACHE_CHANNELS)
                out.writeInt(count)
                for (i in 0 until count) {
                    val ch = list[i]
                    out.writeUTF(ch.name)
                    out.writeUTF(ch.logo)
                    out.writeUTF(ch.category)
                    out.writeUTF(ch.url)
                }
            }
            if (cacheFile.exists()) cacheFile.delete()
            tempFile.renameTo(cacheFile)
        } catch (_: Exception) {
        }
    }

    private fun readCachedChannels(): MutableList<Channel> {
        if (cacheFile.exists()) {
            try {
                DataInputStream(BufferedInputStream(cacheFile.inputStream(), 131072)).use { inp ->
                    val count = inp.readInt().coerceIn(0, MAX_CACHE_CHANNELS)
                    val result = ArrayList<Channel>(count)
                    for (i in 0 until count) {
                        val name = inp.readUTF()
                        val logo = inp.readUTF()
                        val category = inp.readUTF()
                        val url = inp.readUTF()
                        result.add(Channel(name, logo, category, url))
                    }
                    return result
                }
            } catch (_: Exception) {
                cacheFile.delete()
            }
        }

        val result = ArrayList<Channel>(2048)
        try {
            if (!legacyCacheFile.exists()) return result
            legacyCacheFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (result.size >= MAX_CACHE_CHANNELS) break
                    val parts = line.split('\t')
                    if (parts.size >= 4) {
                        val category = inferCategory(parts[2], parts[0], parts[3], fromCache = true)
                        result.add(Channel(parts[0], parts[1], category, parts[3]))
                    }
                }
            }
            if (result.isNotEmpty()) {
                saveCachedChannels(result)
                legacyCacheFile.delete()
            }
        } catch (_: Exception) {
            legacyCacheFile.delete()
        }
        return result
    }

    private fun renderChannels() {
        categoryBar.removeAllViews()

        val countsByCategory = channels.groupingBy { it.category }.eachCount()

        for (category in categoriesCache) {
            val count = if (category == "All Channels") channels.size else (countsByCategory[category] ?: 0)

            val button = TextView(this).apply {
                text = if (wideLayout) "$category\n$count channels" else "$category  ($count)"
                textSize = if (wideLayout) 12f else 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(white)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = rounded(if (selectedCategory == category) blue else itemColor, 10)
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    selectedCategory = category
                    renderChannels()
                }
            }

            val params = if (wideLayout) {
                LinearLayout.LayoutParams(-1, dp(53)).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) }
            } else {
                LinearLayout.LayoutParams(-2, -1).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }
            }
            categoryBar.addView(button, params)
        }

        renderChannelItemsAsync()
    }

    private fun renderChannelItemsAsync() {
        val snapshot = channels.toList()
        val category = selectedCategory
        val query = searchQuery.trim()
        val gen = filterGeneration.incrementAndGet()

        ioExecutor.execute {
            val filtered: List<Channel> = if (category == "All Channels" && query.isBlank()) {
                snapshot
            } else {
                ArrayList<Channel>(512).apply {
                    for (channel in snapshot) {
                        val catOk = category == "All Channels" || channel.category == category
                        if (!catOk) continue
                        val qOk = query.isBlank() ||
                            channel.name.contains(query, ignoreCase = true) ||
                            channel.category.contains(query, ignoreCase = true)
                        if (qOk) add(channel)
                    }
                }
            }

            runOnUiThread {
                if (gen != filterGeneration.get()) return@runOnUiThread
                channelsForDisplay = filtered
                channelAdapter.notifyDataSetChanged()
                updateStats()
            }
        }
    }

    private fun updateStats() {
        val categoryCount = (categoriesCache.size - 1).coerceAtLeast(0)
        stats.text =
            "TOTAL ${channels.size}   •   " +
            "CATEGORIES $categoryCount   •   " +
            "SHOWING ${channelsForDisplay.size}"
    }

    private fun decodeSampledBitmap(url: String, reqSize: Int): Bitmap? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 SAMIR-TV/2.4")
        }

        val bytes = try {
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(LOGO_TAG, "HTTP $code for $url")
                return null
            }
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }

        if (bytes.isEmpty()) return null

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            Log.w(LOGO_TAG, "Unsupported image format for $url")
            return null
        }

        var sample = 1
        while (boundsOpts.outWidth / sample > reqSize * 2 || boundsOpts.outHeight / sample > reqSize * 2) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun loadLogo(channel: Channel, imageView: ImageView) {
        val cleanUrl = channel.logo.trim()
        imageView.tag = cleanUrl

        val fallback = buildLetterBadgeDrawable(channel.name)
        imageView.setImageDrawable(fallback)

        if (cleanUrl.isBlank() || (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://"))) {
            return
        }

        logoCache.get(cleanUrl)?.let { cached ->
            if (!cached.isRecycled) {
                imageView.setImageBitmap(cached)
            }
            return
        }

        val targetSize = dp(42)
        logoExecutor.execute {
            try {
                val bitmap = decodeSampledBitmap(cleanUrl, targetSize) ?: return@execute
                logoCache.put(cleanUrl, bitmap)
                runOnUiThread {
                    if (imageView.tag == cleanUrl && !bitmap.isRecycled) {
                        imageView.setImageBitmap(bitmap)
                    }
                }
            } catch (e: Exception) {
                Log.w(LOGO_TAG, "Failed $cleanUrl: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private class ViewHolder(
        val image: ImageView,
        val name: TextView,
        val category: TextView
    )

    private inner class ChannelAdapter : BaseAdapter() {
        override fun getCount() = channelsForDisplay.size
        override fun getItem(position: Int) = channelsForDisplay[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row: LinearLayout
            val holder: ViewHolder

            if (convertView == null) {
                row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                    background = rounded(itemColor, 9)
                    isFocusable = false
                    isClickable = false
                }

                val image = ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(Color.TRANSPARENT)
                }
                row.addView(image, LinearLayout.LayoutParams(dp(42), dp(42)))

                val textPanel = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), 0, 0, 0)
                }

                val name = TextView(this@MainActivity).apply {
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(white)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }

                val category = TextView(this@MainActivity).apply {
                    textSize = 10f
                    setTextColor(muted)
                }

                textPanel.addView(name)
                textPanel.addView(category)
                row.addView(textPanel, LinearLayout.LayoutParams(0, -2, 1f))

                holder = ViewHolder(image, name, category)
                row.tag = holder
            } else {
                row = convertView as LinearLayout
                holder = row.tag as ViewHolder
            }

            val channel = getItem(position)
            holder.name.text = channel.name
            holder.category.text = channel.category
            loadLogo(channel, holder.image)
            return row
        }
    }

    private fun playChannel(channel: Channel) {
        try {
            errorText.visibility = View.GONE
            status.text = "OPENING: ${channel.name}"
            player?.apply {
                stop()
                setMediaItem(MediaItem.fromUri(Uri.parse(channel.url)))
                prepare()
                play()
            }
        } catch (e: Exception) {
            showError("Playback error: ${e.message}")
        }
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        pendingSearchRunnable?.let { mainHandler.removeCallbacks(it) }
        updateMediaPlayer?.release()
        updateMediaPlayer = null
        if (::playerView.isInitialized) playerView.player = null
        player?.release()
        player = null
        ioExecutor.shutdownNow()
        logoExecutor.shutdownNow()
        Log.d(TAG, "MainActivity destroyed")
        super.onDestroy()
    }
}
