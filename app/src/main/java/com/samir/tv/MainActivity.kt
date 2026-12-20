
package com.samir.tv

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.Editable
import android.graphics.drawable.GradientDrawable
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.ui.PlayerView
import java.net.HttpURLConnection
import java.net.URL
import java.io.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class Channel(
    val name: String,
    val logo: String,
    val category: String,
    val url: String
)

class MainActivity : Activity() {

    companion object {
        private const val ACTIVATION_CODE = "test1"

        // ضع رابط السيرفر الحالي مكان النص التالي
        private const val SERVER_URL = "ضع_رابط_السيرفر_الحالي_هنا"

        private const val CACHE_MAGIC = 20261220
    }

    private lateinit var root: LinearLayout
    private lateinit var categoryBar: LinearLayout
    private lateinit var channelList: ListView
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var errorText: TextView
    private lateinit var searchBox: EditText
    private lateinit var channelAdapter: ChannelAdapter
    private lateinit var fullscreenButton: TextView

    private var player: ExoPlayer? = null
    private var channels = mutableListOf<Channel>()
    private var channelsForDisplay = mutableListOf<Channel>()

    private var selectedCategory = "All Channels"
    private var searchQuery = ""
    private var wideLayout = false
    private var fullscreen = false
    private var loadingPlaylist = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val searchExecutor = Executors.newSingleThreadExecutor()
    private val logoExecutor = Executors.newFixedThreadPool(3)
    private val searchGeneration = AtomicInteger(0)

    private var pendingSearch: Runnable? = null

    private val logoCache = ConcurrentHashMap<String, Bitmap>()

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
        get() = File(filesDir, "samir_channels.bin")

    private val temporaryCacheFile: File
        get() = File(filesDir, "samir_channels.tmp")

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        wideLayout =
            resources.configuration.screenWidthDp >= 600 ||
            resources.configuration.screenWidthDp >
            resources.configuration.screenHeightDp

        player = ExoPlayer.Builder(this).build()

        player?.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                runOnUiThread {
                    showError("${error.errorCodeName}: ${error.message}")
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                runOnUiThread {
                    when (state) {
                        Player.STATE_BUFFERING ->
                            status.text = "BUFFERING..."

                        Player.STATE_READY ->
                            status.text = "NOW PLAYING"

                        Player.STATE_ENDED ->
                            status.text = "PLAYBACK ENDED"
                    }
                }
            }
        })

        createInterface()

        if (prefs.getBoolean("activated", false)) {
            openApplication()
        } else {
            showActivationDialog()
        }
    }

    // لا نعيد إنشاء النشاط عند تدوير الهاتف
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        if (fullscreen) {
            applyImmersiveMode()
        }
    }

    private fun rounded(color: Int, radius: Int = 12): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }
    }

    private fun openApplication() {
        status.text = "LOADING SAVED CHANNELS..."

        Thread {
            val cached = readCachedChannels()

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread

                if (cached.isNotEmpty()) {
                    channels = cached
                    renderChannels()
                    status.text = "SAVED CHANNELS LOADED"
                } else {
                    loadPlaylist(SERVER_URL)
                }
            }
        }.start()
    }

    private fun createInterface() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(8))
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        val logo = TextView(this).apply {
            text = "S"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(white)
            background = rounded(blue, 12)
        }

        header.addView(logo, LinearLayout.LayoutParams(dp(43), dp(43)))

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
            setOnClickListener {
                loadPlaylist(SERVER_URL)
            }
        }

        header.addView(
            refreshButton,
            LinearLayout.LayoutParams(dp(45), dp(43))
        )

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
            text = "CHANNELS: 0"
            textSize = 11f
            setTextColor(muted)
            setPadding(dp(8), dp(2), dp(8), dp(7))
        }
        root.addView(stats)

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
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(40, 40, 40), 8)
            setOnClickListener {
                toggleFullscreen()
            }
        }

        playerView.addView(
            fullscreenButton,
            android.widget.FrameLayout.LayoutParams(
                dp(48), dp(43), Gravity.TOP or Gravity.END
            ).apply {
                setMargins(0, dp(8), dp(8), 0)
            }
        )

        root.addView(
            playerView,
            LinearLayout.LayoutParams(-1, 0, 1.15f).apply {
                setMargins(dp(2), dp(3), dp(2), dp(10))
            }
        )

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(panel, 14)
            setPadding(dp(6), dp(6), dp(6), dp(6))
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
            categoryBar = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            categoryScroll.addView(categoryBar)

            sidebar.addView(
                categoryScroll,
                LinearLayout.LayoutParams(-1, 0, 1f)
            )

            content.addView(
                sidebar,
                LinearLayout.LayoutParams(dp(155), -1)
            )

            val separator = View(this).apply {
                setBackgroundColor(Color.rgb(42, 56, 76))
            }
            content.addView(separator, LinearLayout.LayoutParams(dp(1), -1))

            content.addView(
                createChannelPanel(),
                LinearLayout.LayoutParams(0, -1, 1f)
            )
        } else {
            content.orientation = LinearLayout.VERTICAL

            categoryBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            val categoryScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(categoryBar)
            }

            content.addView(
                categoryScroll,
                LinearLayout.LayoutParams(-1, dp(49))
            )

            content.addView(
                createChannelPanel(),
                LinearLayout.LayoutParams(-1, 0, 1f)
            )
        }

        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1.8f))
        setContentView(root)
    }

    private fun createChannelPanel(): LinearLayout {
        val panelLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(4), dp(5), dp(4))
        }

        searchBox = EditText(this).apply {
            hint = "Search channels..."
            textSize = 13f
            setSingleLine(true)
            setTextColor(white)
            setHintTextColor(muted)
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded(itemColor, 10)
            inputType = InputType.TYPE_CLASS_TEXT

            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int, after: Int
                ) {}

                override fun onTextChanged(
                    s: CharSequence?, start: Int, before: Int, count: Int
                ) {
                    searchQuery = s?.toString()?.trim() ?: ""
                    scheduleChannelFilter()
                }

                override fun afterTextChanged(s: Editable?) {}
            })
        }

        panelLayout.addView(
            searchBox,
            LinearLayout.LayoutParams(-1, dp(43))
        )

        channelList = ListView(this).apply {
            dividerHeight = dp(4)
            divider = null
            setBackgroundColor(Color.TRANSPARENT)
        }

        channelAdapter = ChannelAdapter()
        channelList.adapter = channelAdapter

        channelList.setOnItemClickListener { _, _, position, _ ->
            if (position in channelsForDisplay.indices) {
                playChannel(channelsForDisplay[position])
            }
        }

        panelLayout.addView(
            channelList,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        return panelLayout
    }

    // نظام ملء الشاشة بضغطة واحدة
    private fun toggleFullscreen() {
        if (fullscreen) {
            restoreNormalScreen()
            return
        }

        fullscreen = true

        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            child.visibility =
                if (child === playerView) View.VISIBLE else View.GONE
        }

        root.setPadding(0, 0, 0, 0)

        playerView.layoutParams =
            LinearLayout.LayoutParams(-1, -1)

        fullscreenButton.text = "×"

        applyImmersiveMode()

        requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun applyImmersiveMode() {
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)

        window.addFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )
    }

    private fun restoreNormalScreen() {
        fullscreen = false

        requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_VISIBLE

        window.clearFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )

        root.setPadding(dp(12), dp(6), dp(12), dp(8))

        for (i in 0 until root.childCount) {
            root.getChildAt(i).visibility = View.VISIBLE
        }

        playerView.layoutParams =
            LinearLayout.LayoutParams(-1, 0, 1.15f).apply {
                setMargins(dp(2), dp(3), dp(2), dp(10))
            }

        fullscreenButton.text = "⛶"
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus && fullscreen) {
            applyImmersiveMode()
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (fullscreen) {
            restoreNormalScreen()
        } else {
            super.onBackPressed()
        }
    }

    private fun showActivationDialog() {
        val input = EditText(this).apply {
            hint = "Enter activation code"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD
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
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    if (input.text.toString().trim() == ACTIVATION_CODE) {
                        prefs.edit().putBoolean("activated", true).apply()
                        dialog.dismiss()
                        openApplication()
                    } else {
                        input.error = "Incorrect activation code"
                    }
                }
        }

        dialog.show()
    }

    private fun showError(message: String) {
        status.text = "CONNECTION ERROR"
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    private fun loadPlaylist(address: String) {
        if (loadingPlaylist) {
            Toast.makeText(this, "Already updating...", Toast.LENGTH_SHORT).show()
            return
        }

        loadingPlaylist = true
        status.text = "CONNECTING TO SERVER..."
        errorText.visibility = View.GONE

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = URL(address).openConnection() as HttpURLConnection
                connection.connectTimeout = 30000
                connection.readTimeout = 120000
                connection.instanceFollowRedirects = true
                connection.requestMethod = "GET"
                connection.setRequestProperty(
                    "User-Agent", "Mozilla/5.0 SAMIR-TV/1.0"
                )

                val responseCode = connection.responseCode

                if (responseCode !in 200..299) {
                    throw IOException("HTTP $responseCode")
                }

                val result = connection.inputStream
                    .bufferedReader(Charsets.UTF_8)
                    .use { reader -> parsePlaylist(reader) }

                if (result.isEmpty()) {
                    throw IOException("No channels found.")
                }

                saveCachedChannels(result)

                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread

                    channels = result
                    selectedCategory = "All Channels"
                    searchQuery = ""
                    searchBox.setText("")
                    renderChannels()

                    errorText.visibility = View.GONE
                    status.text = "SERVER CONNECTED • ${channels.size} CHANNELS"
                    loadingPlaylist = false
                }

            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        showError("${e.javaClass.simpleName}: ${e.message}")
                    }
                    loadingPlaylist = false
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun parsePlaylist(reader: BufferedReader): MutableList<Channel> {
        val result = mutableListOf<Channel>()

        var name = ""
        var logo = ""
        var category = "Other"

        val logoRegex = Regex("""tvg-logo=["']([^"']*)["']""")
        val categoryRegex = Regex("""group-title=["']([^"']*)["']""")

        reader.forEachLine { line ->
            val value = line.trim()

            if (value.startsWith("#EXTINF", true)) {
                name = value.substringAfterLast(",", "Unknown").trim()
                logo = logoRegex.find(value)?.groupValues?.get(1) ?: ""
                category =
                    categoryRegex.find(value)?.groupValues?.get(1) ?: "Other"

                if (category.isBlank()) category = "Other"

            } else if (
                value.startsWith("http://") ||
                value.startsWith("https://")
            ) {
                if (name.isNotBlank()) {
                    result.add(Channel(name, logo, category, value))
                }

                name = ""
                logo = ""
                category = "Other"
            }
        }

        return result
    }

    private fun writeString(output: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        output.writeInt(bytes.size)
        output.write(bytes)
    }

    private fun readString(input: DataInputStream): String {
        val size = input.readInt()

        if (size < 0 || size > 5_000_000) {
            throw IOException("Invalid cache data")
        }

        val bytes = ByteArray(size)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun saveCachedChannels(list: List<Channel>) {
        try {
            DataOutputStream(
                BufferedOutputStream(FileOutputStream(temporaryCacheFile))
            ).use { output ->
                output.writeInt(CACHE_MAGIC)
                output.writeInt(list.size)

                for (channel in list) {
                    writeString(output, channel.name)
                    writeString(output, channel.logo)
                    writeString(output, channel.category)
                    writeString(output, channel.url)
                }
            }

            if (cacheFile.exists()) {
                cacheFile.delete()
            }

            if (!temporaryCacheFile.renameTo(cacheFile)) {
                throw IOException("Could not replace channel cache")
            }
        } catch (e: Exception) {
            temporaryCacheFile.delete()
            throw e
        }
    }

    private fun readCachedChannels(): MutableList<Channel> {
        val result = mutableListOf<Channel>()

        if (!cacheFile.exists()) return result

        try {
            DataInputStream(
                BufferedInputStream(FileInputStream(cacheFile))
            ).use { input ->
                if (input.readInt() != CACHE_MAGIC) {
                    throw IOException("Invalid cache version")
                }

                val count = input.readInt()

                if (count < 0 || count > 1_000_000) {
                    throw IOException("Invalid channel count")
                }

                repeat(count) {
                    val name = readString(input)
                    val logo = readString(input)
                    val category = readString(input)
                    val url = readString(input)

                    result.add(Channel(name, logo, category, url))
                }
            }
        } catch (_: Exception) {
            result.clear()
            cacheFile.delete()
        }

        return result
    }

    private fun scheduleChannelFilter() {
        pendingSearch?.let { mainHandler.removeCallbacks(it) }

        val generation = searchGeneration.incrementAndGet()
        val query = searchQuery
        val category = selectedCategory

        val task = Runnable {
            searchExecutor.execute {
                val result = channels.filter { channel ->
                    val categoryMatch =
                        category == "All Channels" ||
                        channel.category == category

                    val searchMatch =
                        query.isBlank() ||
                        channel.name.contains(query, ignoreCase = true)

                    categoryMatch && searchMatch
                }

                mainHandler.post {
                    if (generation != searchGeneration.get()) return@post
                    if (isFinishing || isDestroyed) return@post

                    channelsForDisplay = result.toMutableList()
                    channelAdapter.notifyDataSetChanged()
                    updateStats()
                }
            }
        }

        pendingSearch = task
        mainHandler.postDelayed(task, 350)
    }

    private fun getCategories(): List<String> {
        return listOf("All Channels") +
            channels.map { it.category }.distinct().sorted()
    }

    private fun renderChannels() {
        categoryBar.removeAllViews()

        for (category in getCategories()) {
            val count = if (category == "All Channels") {
                channels.size
            } else {
                channels.count { it.category == category }
            }

            val button = TextView(this).apply {
                text = if (wideLayout) {
                    "$category\n$count channels"
                } else {
                    "$category  ($count)"
                }

                textSize = if (wideLayout) 12f else 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(white)
                setPadding(dp(12), dp(9), dp(12), dp(9))

                background = rounded(
                    if (selectedCategory == category) blue else itemColor,
                    10
                )

                isFocusable = true
                isClickable = true

                setOnClickListener {
                    selectedCategory = category
                    renderChannels()
                }
            }

            val params = if (wideLayout) {
                LinearLayout.LayoutParams(-1, dp(53)).apply {
                    setMargins(dp(2), dp(3), dp(2), dp(3))
                }
            } else {
                LinearLayout.LayoutParams(-2, -1).apply {
                    setMargins(dp(3), dp(2), dp(3), dp(2))
                }
            }

            categoryBar.addView(button, params)
        }

        scheduleChannelFilter()
    }

    private fun updateStats() {
        val categoryCount = channels.map { it.category }.distinct().size

        stats.text =
            "TOTAL ${channels.size}   •   " +
            "CATEGORIES $categoryCount   •   " +
            "SHOWING ${channelsForDisplay.size}"
    }

    private fun loadLogo(url: String, imageView: ImageView) {
        if (url.isBlank()) {
            imageView.setImageDrawable(null)
            return
        }

        imageView.tag = url

        val cached = logoCache[url]
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }

        imageView.setImageDrawable(null)

        logoExecutor.execute {
            var connection: HttpURLConnection? = null

            try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 7000
                connection.readTimeout = 7000
                connection.instanceFollowRedirects = true

                val bitmap = connection.inputStream.use {
                    BitmapFactory.decodeStream(it)
                }

                if (bitmap != null) {
                    if (logoCache.size > 100) {
                        logoCache.clear()
                    }

                    logoCache[url] = bitmap

                    runOnUiThread {
                        if (!isFinishing && imageView.tag == url) {
                            imageView.setImageBitmap(bitmap)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                connection?.disconnect()
            }
        }
    }

    private inner class ChannelAdapter : BaseAdapter() {
        override fun getCount() = channelsForDisplay.size

        override fun getItem(position: Int) = channelsForDisplay[position]

        override fun getItemId(position: Int) = position.toLong()

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup?
        ): View {
            val channel = getItem(position)

            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = rounded(itemColor, 9)
            }

            val image = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.TRANSPARENT)
            }

            row.addView(
                image,
                LinearLayout.LayoutParams(dp(42), dp(42))
            )

            val textPanel = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, 0, 0)
            }

            val name = TextView(this@MainActivity).apply {
                text = channel.name
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(white)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }

            val category = TextView(this@MainActivity).apply {
                text = channel.category
                textSize = 10f
                setTextColor(muted)
            }

            textPanel.addView(name)
            textPanel.addView(category)

            row.addView(
                textPanel,
                LinearLayout.LayoutParams(0, -2, 1f)
            )

            loadLogo(channel.logo, image)

            return row
        }
    }

    private fun playChannel(channel: Channel) {
        try {
            errorText.visibility = View.GONE
            status.text = "OPENING: ${channel.name}"

            player?.stop()
            player?.setMediaItem(
                MediaItem.fromUri(Uri.parse(channel.url))
            )
            player?.prepare()
            player?.play()

        } catch (e: Exception) {
            showError("Playback error: ${e.message}")
        }
    }

    override fun onDestroy() {
        pendingSearch?.let { mainHandler.removeCallbacks(it) }
        searchGeneration.incrementAndGet()

        searchExecutor.shutdownNow()
        logoExecutor.shutdownNow()

        if (::playerView.isInitialized) {
            playerView.player = null
        }

        player?.release()
        player = null

        super.onDestroy()
    }
}
