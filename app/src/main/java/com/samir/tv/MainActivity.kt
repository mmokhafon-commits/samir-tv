
package com.samir.tv

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException
import java.io.BufferedReader
import java.io.File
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

        private const val SERVER_URL =
            "http://samirvtpi.xyz/get.php?username=EQMW7Q3&password=ZDQUPR0&type=m3u&output=mpegts"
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

    // Search runs away from the UI thread.
    private val searchExecutor = Executors.newSingleThreadExecutor()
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
        get() = File(filesDir, "samir_channels_cache.json")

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
                    showError("${error.errorCodeName}\n${error.message}")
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

    private fun rounded(color: Int, radius: Int = 12): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }
    }

    private fun openApplication() {
        val cached = readCachedChannels()

        if (cached.isNotEmpty()) {
            channels = cached
            renderChannels()
            status.text = "SAVED CHANNELS LOADED"
        } else {
            loadPlaylist(SERVER_URL)
        }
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
            text = "CHANNELS: 0  |  CATEGORIES: 0"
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
            setPadding(dp(8), dp(3), dp(8), dp(3))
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
                createChannelPanel(false),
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
                createChannelPanel(true),
                LinearLayout.LayoutParams(-1, 0, 1f)
            )
        }

        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1.8f))
        setContentView(root)
    }

    private fun toggleFullscreen() {
        fullscreen = !fullscreen

        if (fullscreen) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                child.visibility =
                    if (child === playerView) View.VISIBLE else View.GONE
            }

            playerView.layoutParams =
                LinearLayout.LayoutParams(-1, 0, 1f)

            fullscreenButton.text = "×"
            requestedOrientation =
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        } else {
            restoreNormalScreen()
        }
    }

    private fun restoreNormalScreen() {
        fullscreen = false

        for (i in 0 until root.childCount) {
            root.getChildAt(i).visibility = View.VISIBLE
        }

        playerView.layoutParams =
            LinearLayout.LayoutParams(-1, 0, 1.15f).apply {
                setMargins(dp(2), dp(3), dp(2), dp(10))
            }

        fullscreenButton.text = "⛶"
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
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
        }

        channelList = ListView(this).apply {
            dividerHeight = dp(4)
            divider = null
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            itemsCanFocus = false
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

    private fun showError(message: String) {
        status.text = "CONNECTION ERROR"
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    // SEARCH DEBOUNCE + BACKGROUND FILTER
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

                    channelsForDisplay = result.toMutableList()
                    channelAdapter.notifyDataSetChanged()
                    updateStats()
                }
            }
        }

        pendingSearch = task
        mainHandler.postDelayed(task, 350)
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
                connection.setRequestProperty("Accept", "*/*")

                val responseCode = connection.responseCode

                if (responseCode !in 200..299) {
                    throw IOException(
                        "HTTP $responseCode: ${connection.responseMessage}"
                    )
                }

                val result = connection.inputStream
                    .bufferedReader(Charsets.UTF_8)
                    .use { reader ->
                        parsePlaylist(reader) { count ->
                            runOnUiThread {
                                status.text = "READING PLAYLIST: $count"
                            }
                        }
                    }

                if (result.isEmpty()) {
                    throw IOException("No channels found in playlist.")
                }

                saveCachedChannels(result)

                runOnUiThread {
                    channels = result
                    selectedCategory = "All Channels"
                    searchQuery = ""

                    if (::searchBox.isInitialized) {
                        searchBox.setText("")
                    }

                    renderChannels()
                    errorText.visibility = View.GONE
                    status.text = "SERVER CONNECTED • ${channels.size} CHANNELS"
                    loadingPlaylist = false
                }

            } catch (e: Exception) {
                runOnUiThread {
                    showError("${e.javaClass.simpleName}: ${e.message}")
                    loadingPlaylist = false
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun parsePlaylist(
        reader: BufferedReader,
        onProgress: (Int) -> Unit
    ): MutableList<Channel> {
        val result = mutableListOf<Channel>()

        var name = ""
        var logo = ""
        var category = "Other"
        var lineCount = 0

        val logoRegex = Regex("""tvg-logo=["']([^"']*)["']""")
        val categoryRegex = Regex("""group-title=["']([^"']*)["']""")

        reader.forEachLine { line ->
            lineCount++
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

            if (lineCount % 5000 == 0) {
                onProgress(result.size)
            }
        }

        return result
    }

    private fun saveCachedChannels(list: List<Channel>) {
        try {
            val array = JSONArray()

            list.forEach { channel ->
                val item = JSONObject()
                item.put("name", channel.name)
                item.put("logo", channel.logo)
                item.put("category", channel.category)
                item.put("url", channel.url)
                array.put(item)
            }

            cacheFile.writeText(array.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun readCachedChannels(): MutableList<Channel> {
        val result = mutableListOf<Channel>()

        try {
            if (!cacheFile.exists()) return result

            val array = JSONArray(cacheFile.readText(Charsets.UTF_8))

            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)

                result.add(
                    Channel(
                        item.optString("name"),
                        item.optString("logo"),
                        item.optString("category", "Other"),
                        item.optString("url")
                    )
                )
            }
        } catch (_: Exception) {
            cacheFile.delete()
        }

        return result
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

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.instanceFollowRedirects = true

                val bitmap = connection.inputStream.use {
                    BitmapFactory.decodeStream(it)
                }

                if (bitmap != null) {
                    logoCache[url] = bitmap

                    runOnUiThread {
                        if (imageView.tag == url) {
                            imageView.setImageBitmap(bitmap)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private inner class ChannelAdapter : android.widget.BaseAdapter() {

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

            row.isFocusable = false
            row.isClickable = false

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

        if (::playerView.isInitialized) {
            playerView.player = null
        }

        player?.release()
        player = null

        super.onDestroy()
    }
}
