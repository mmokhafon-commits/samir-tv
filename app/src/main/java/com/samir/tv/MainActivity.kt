
package com.samir.tv

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.text.InputType
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.MediaItem
import androidx.media3.ui.PlayerView
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.io.IOException
import java.io.BufferedReader

data class Channel(
    val name: String,
    val logo: String,
    val category: String,
    val url: String
)

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var channelList: ListView
    private lateinit var categoryBar: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var errorText: TextView
    private lateinit var searchBox: EditText
    private lateinit var channelAdapter: ChannelAdapter

    private var player: ExoPlayer? = null
    private var channels = mutableListOf<Channel>()
    private var channelsForDisplay = mutableListOf<Channel>()
    private var selectedCategory = "All Channels"
    private var searchQuery = ""

    private val prefs by lazy {
        getSharedPreferences("samir_tv", MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = ExoPlayer.Builder(this).build()

        player?.addListener(object : Player.Listener {

            override fun onPlayerError(error: PlaybackException) {
                runOnUiThread {
                    showError(
                        "Playback failed: ${error.errorCodeName}\n${error.message}"
                    )
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                runOnUiThread {
                    when (state) {
                        Player.STATE_BUFFERING ->
                            status.text = "Buffering video..."

                        Player.STATE_READY ->
                            status.text = "Video ready"

                        Player.STATE_ENDED ->
                            status.text = "Playback ended"
                    }
                }
            }
        })

        createInterface()

        val savedUrl = prefs.getString("playlist_url", null)

        if (savedUrl.isNullOrBlank()) {
            showServerDialog()
        } else {
            loadPlaylist(savedUrl)
        }
    }

    private fun createInterface() {

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 12)
            setBackgroundColor(Color.rgb(13, 18, 30))
        }

        val title = TextView(this).apply {
            text = "SAMIR TV"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(10, 12, 10, 12)
        }

        root.addView(title)

        status = TextView(this).apply {
            text = "Connect your IPTV server"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(8, 8, 8, 8)
        }

        root.addView(status)

        errorText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(255, 120, 120))
            setPadding(8, 8, 8, 8)
            visibility = View.GONE
        }

        root.addView(errorText)

        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = true
            setBackgroundColor(Color.BLACK)
        }

        root.addView(
            playerView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                220
            )
        )

        searchBox = EditText(this).apply {
            hint = "Search channels..."
            setSingleLine(true)
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setPadding(12, 8, 12, 8)
            setBackgroundColor(Color.rgb(32, 45, 68))
            inputType = InputType.TYPE_CLASS_TEXT

            addTextChangedListener(
                object : android.text.TextWatcher {
                    override fun beforeTextChanged(
                        s: CharSequence?, start: Int,
                        count: Int, after: Int
                    ) {}

                    override fun onTextChanged(
                        s: CharSequence?, start: Int,
                        before: Int, count: Int
                    ) {
                        searchQuery = s?.toString()?.trim() ?: ""
                        renderChannelItems()
                    }

                    override fun afterTextChanged(
                        s: android.text.Editable?
                    ) {}
                }
            )
        }

        root.addView(
            searchBox,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                52
            )
        )

        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }

        categoryBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        categoryScroll.addView(categoryBar)

        root.addView(
            categoryScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                55
            )
        )

        channelList = ListView(this).apply {
            dividerHeight = 3
            setBackgroundColor(Color.rgb(13, 18, 30))
            isClickable = true
            isFocusable = true
        }

        channelAdapter = ChannelAdapter()
        channelList.adapter = channelAdapter

        root.addView(
            channelList,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val settings = Button(this).apply {
            text = "Change IPTV Server"
            setOnClickListener {
                showServerDialog()
            }
        }

        root.addView(settings)

        setContentView(root)
    }

    private fun showServerDialog() {

        val input = EditText(this).apply {
            hint = "Paste your M3U playlist URL"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setText(prefs.getString("playlist_url", ""))
        }

        AlertDialog.Builder(this)
            .setTitle("Connect IPTV Server")
            .setMessage("Enter your M3U playlist link")
            .setView(input)
            .setPositiveButton("Connect") { _, _ ->

                val address = input.text.toString().trim()

                if (address.startsWith("http://") ||
                    address.startsWith("https://")) {

                    prefs.edit()
                        .putString("playlist_url", address)
                        .apply()

                    loadPlaylist(address)

                } else {
                    showError("Please enter a valid URL.")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showError(message: String) {
        status.text = "An error occurred"
        errorText.text = "ERROR DETAILS:\n$message"
        errorText.visibility = View.VISIBLE
    }

    private fun loadPlaylist(address: String) {

        runOnUiThread {
            status.text = "Connecting to server..."
            errorText.visibility = View.GONE
        }

        Thread {

            var connection: HttpURLConnection? = null

            try {

                connection = URL(address).openConnection()
                    as HttpURLConnection

                connection.connectTimeout = 30000
                connection.readTimeout = 120000
                connection.instanceFollowRedirects = true
                connection.requestMethod = "GET"

                connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 SAMIR-TV/1.0"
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
                                status.text =
                                    "Reading playlist... $count channels"
                            }
                        }
                    }

                runOnUiThread {

                    channels = result
                    selectedCategory = "All Channels"
                    searchBox.setText("")

                    if (channels.isEmpty()) {
                        showError("No valid M3U channels found.")
                    } else {
                        errorText.visibility = View.GONE
                        status.text =
                            "Connected: ${channels.size} channels"

                        renderChannels()
                    }
                }

            } catch (e: Exception) {

                val detail = when (e) {
                    is UnknownHostException ->
                        "Cannot find server."

                    is SocketTimeoutException ->
                        "Server response took too long."

                    is IOException ->
                        "IOException: ${e.message}"

                    else ->
                        "${e.javaClass.simpleName}: ${e.message}"
                }

                runOnUiThread {
                    showError(detail)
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

        val logoRegex =
            Regex("""tvg-logo=["']([^"']*)["']""")

        val categoryRegex =
            Regex("""group-title=["']([^"']*)["']""")

        reader.forEachLine { line ->

            lineCount++

            val value = line.trim()

            if (value.startsWith("#EXTINF", true)) {

                name = value.substringAfterLast(",", "Unknown").trim()

                logo = logoRegex
                    .find(value)?.groupValues?.get(1) ?: ""

                category = categoryRegex
                    .find(value)?.groupValues?.get(1) ?: "Other"

                if (category.isBlank()) {
                    category = "Other"
                }

            } else if (
                value.startsWith("http://") ||
                value.startsWith("https://")
            ) {

                if (name.isNotBlank()) {
                    result.add(
                        Channel(name, logo, category, value)
                    )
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

    private fun renderChannels() {

        categoryBar.removeAllViews()

        val categories = listOf("All Channels") +
            channels.map { it.category }
                .distinct()
                .sorted()

        for (category in categories) {

            val count = if (category == "All Channels") {
                channels.size
            } else {
                channels.count { it.category == category }
            }

            val button = Button(this).apply {

                text = "$category ($count)"
                isFocusable = true

                setOnClickListener {
                    selectedCategory = category
                    renderChannelItems()
                }

                setTextColor(Color.WHITE)
                setBackgroundColor(
                    if (selectedCategory == category)
                        Color.rgb(0, 130, 220)
                    else
                        Color.rgb(32, 45, 68)
                )
            }

            categoryBar.addView(
                button,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply {
                    setMargins(3, 3, 3, 3)
                }
            )
        }

        renderChannelItems()
    }

    private fun renderChannelItems() {

        channelsForDisplay = channels.filter { channel ->

            val matchesCategory =
                selectedCategory == "All Channels" ||
                channel.category == selectedCategory

            val matchesSearch =
                searchQuery.isBlank() ||
                channel.name.contains(searchQuery, true)

            matchesCategory && matchesSearch

        }.toMutableList()

        channelAdapter.notifyDataSetChanged()

        status.text =
            "${channelsForDisplay.size} channels displayed"
    }

    private inner class ChannelAdapter : android.widget.BaseAdapter() {

        override fun getCount(): Int {
            return channelsForDisplay.size
        }

        override fun getItem(position: Int): Channel {
            return channelsForDisplay[position]
        }

        override fun getItemId(position: Int): Long {
            return position.toLong()
        }

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup?
        ): View {

            val item = convertView as? TextView
                ?: TextView(this@MainActivity)

            val channel = getItem(position)

            item.text = "▶   ${channel.name}"
            item.textSize = 16f
            item.setTextColor(Color.WHITE)
            item.gravity = Gravity.CENTER_VERTICAL
            item.setPadding(18, 18, 18, 18)

            item.isFocusable = true
            item.isClickable = true

            item.setBackgroundColor(
                Color.rgb(32, 45, 68)
            )

            // Handle channel click directly.
            item.setOnClickListener {
                playChannel(channel)
            }

            return item
        }
    }

    private fun playChannel(channel: Channel) {

        try {

            errorText.visibility = View.GONE
            status.text = "Opening: ${channel.name}"

            player?.stop()

            player?.setMediaItem(
                MediaItem.fromUri(Uri.parse(channel.url))
            )

            player?.prepare()
            player?.play()

        } catch (e: Exception) {

            showError(
                "Playback error: ${e.message}"
            )
        }
    }

    override fun onDestroy() {

        playerView.player = null

        player?.release()
        player = null

        super.onDestroy()
    }
}
