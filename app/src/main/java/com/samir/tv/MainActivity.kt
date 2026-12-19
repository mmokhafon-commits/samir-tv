
package com.samir.tv

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.widget.*
import android.text.InputType
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.io.IOException

data class Channel(
    val name: String,
    val logo: String,
    val category: String,
    val url: String
)

class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private lateinit var channelList: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var errorText: TextView
    private var player: ExoPlayer? = null
    private var channels = mutableListOf<Channel>()
    private var selectedCategory = "All Channels"

    private val prefs by lazy {
        getSharedPreferences("samir_tv", MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = ExoPlayer.Builder(this).build()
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
            setPadding(16, 16, 16, 16)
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
            textSize = 15f
            setTextColor(Color.LTGRAY)
            setPadding(8, 8, 8, 8)
        }
        root.addView(status)

        errorText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(255, 120, 120))
            setPadding(8, 8, 8, 8)
            visibility = android.view.View.GONE
        }
        root.addView(errorText)

        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = true
        }

        root.addView(
            playerView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 220
            )
        )

        val categoryScroll = HorizontalScrollView(this)
        val categoryBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        categoryScroll.addView(categoryBar)
        root.addView(categoryScroll)

        val channelsScroll = ScrollView(this)
        channelList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        channelsScroll.addView(channelList)

        root.addView(
            channelsScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        val settings = Button(this).apply {
            text = "Change IPTV Server"
            setOnClickListener { showServerDialog() }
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
                    prefs.edit().putString("playlist_url", address).apply()
                    loadPlaylist(address)
                } else {
                    showError("Invalid URL. Enter a valid HTTP or HTTPS link.")
                    showServerDialog()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showError(message: String) {
        errorText.text = "ERROR DETAILS:\n$message"
        errorText.visibility = android.view.View.VISIBLE
        status.text = "Connection failed"
    }

    private fun loadPlaylist(address: String) {
        status.text = "Connecting to server..."
        errorText.visibility = android.view.View.GONE

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection = URL(address).openConnection()
                    as HttpURLConnection

                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.requestMethod = "GET"
                connection.setRequestProperty(
                    "User-Agent", "SAMIR-TV/1.0"
                )

                val responseCode = connection.responseCode

                if (responseCode !in 200..299) {
                    throw IOException(
                        "HTTP $responseCode: ${connection.responseMessage}"
                    )
                }

                val content = connection.inputStream
                    .bufferedReader()
                    .use { it.readText() }

                val result = parsePlaylist(content)

                runOnUiThread {
                    channels = result

                    if (channels.isEmpty()) {
                        showError(
                            "Server responded successfully, but no channels " +
                            "were found. The playlist may not be valid M3U."
                        )
                    } else {
                        errorText.visibility = android.view.View.GONE
                        status.text =
                            "Connected: ${channels.size} channels"
                        renderChannels()
                    }
                }

            } catch (e: Exception) {
                val detail = when (e) {
                    is UnknownHostException ->
                        "UnknownHostException: Cannot find server address."

                    is SocketTimeoutException ->
                        "SocketTimeoutException: Server took too long to respond."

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

    private fun parsePlaylist(content: String): MutableList<Channel> {
        val result = mutableListOf<Channel>()
        var name = ""
        var logo = ""
        var category = "Other"

        for (line in content.lines()) {
            val value = line.trim()

            if (value.startsWith("#EXTINF", true)) {
                name = value.substringAfterLast(",", "Unknown").trim()

                logo = Regex("""tvg-logo=["']([^"']*)["']""")
                    .find(value)?.groupValues?.get(1) ?: ""

                category = Regex("""group-title=["']([^"']*)["']""")
                    .find(value)?.groupValues?.get(1) ?: "Other"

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

    private fun renderChannels() {
        channelList.removeAllViews()

        val categories = listOf("All Channels") +
            channels.map { it.category }.distinct()

        val categoryBar = (root.getChildAt(4) as HorizontalScrollView)
            .getChildAt(0) as LinearLayout

        categoryBar.removeAllViews()

        for (category in categories) {
            val button = Button(this).apply {
                text = category
                setOnClickListener {
                    selectedCategory = category
                    renderChannelItems()
                }
            }
            categoryBar.addView(button)
        }

        renderChannelItems()
    }

    private fun renderChannelItems() {
        channelList.removeAllViews()

        val filtered = if (selectedCategory == "All Channels") {
            channels
        } else {
            channels.filter { it.category == selectedCategory }
        }

        for (channel in filtered) {
            val item = TextView(this).apply {
                text = "▶   ${channel.name}"
                textSize = 17f
                setTextColor(Color.WHITE)
                setPadding(18, 18, 18, 18)
                isFocusable = true
                setBackgroundColor(Color.rgb(32, 45, 68))
                setOnClickListener { playChannel(channel) }
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(3, 4, 3, 4)
            channelList.addView(item, params)
        }
    }

    private fun playChannel(channel: Channel) {
        player?.setMediaItem(
            androidx.media3.common.MediaItem.fromUri(
                Uri.parse(channel.url)
            )
        )
        player?.prepare()
        player?.play()
        status.text = "Playing: ${channel.name}"
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        super.onDestroy()
    }
}
