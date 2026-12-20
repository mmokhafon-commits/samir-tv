package com.samir.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    data class Channel(
        val name: String,
        val group: String,
        val url: String
    )

    companion object {
        private const val PREFS_NAME = "samir_tv_prefs"
        private const val KEY_ACTIVATED = "activated_v1"
        private const val ACTIVATION_CODE = "test1"

        private const val SERVER_HOST = "samirvtpi.xyz"
        private const val USERNAME = "EQMW7Q3"
        private const val PASSWORD = "ZDQUPR0"

        // سقف آمن لتفادي OutOfMemoryError مع القوائم الضخمة
        private const val MAX_PARSE_CHANNELS = 200_000
        private const val MAX_CACHE_CHANNELS = 200_000
        private const val MAX_DISPLAY_CHANNELS = 2_000
        private const val MAX_CATEGORIES = 50

        private const val CACHE_FILE_NAME = "samir_channels_cache.bin"
        private const val TMP_CACHE_FILE_NAME = "samir_channels_cache.tmp"

        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 180_000
        private const val MAX_RETRIES = 2

        private const val WHATSAPP_URL = "https://wa.me/212000000000"
    }

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val loadingPlaylist = AtomicBoolean(false)

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var bufferingBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var statsText: TextView
    private lateinit var errorText: TextView
    private lateinit var searchInput: EditText
    private lateinit var refreshButton: ImageButton
    private lateinit var categoriesRecycler: RecyclerView
    private lateinit var channelsRecycler: RecyclerView
    private lateinit var whatsappButton: Button

    private var allChannels: MutableList<Channel> = mutableListOf()
    private var displayedChannels: List<Channel> = emptyList()
    private var categories: List<String> = listOf("All Channels")
    private var selectedCategory: String = "All Channels"
    private var currentQuery: String = ""

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupLists()
        setupPlayer()
        setupActions()

        if (!isActivated()) {
            showActivationDialog()
        } else {
            bootstrapChannels()
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        bufferingBar = findViewById(R.id.bufferingBar)
        statusText = findViewById(R.id.statusText)
        statsText = findViewById(R.id.statsText)
        errorText = findViewById(R.id.errorText)
        searchInput = findViewById(R.id.searchInput)
        refreshButton = findViewById(R.id.refreshButton)
        categoriesRecycler = findViewById(R.id.categoriesRecycler)
        channelsRecycler = findViewById(R.id.channelsRecycler)
        whatsappButton = findViewById(R.id.whatsappButton)
    }

    private fun setupLists() {
        categoryAdapter = CategoryAdapter(categories, selectedCategory) { category ->
            selectedCategory = category
            categoryAdapter.updateSelected(category)
            applyFilter()
        }
        categoriesRecycler.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        categoriesRecycler.adapter = categoryAdapter

        channelAdapter = ChannelAdapter(emptyList()) { channel ->
            playChannel(channel)
        }
        channelsRecycler.layoutManager = LinearLayoutManager(this)
        channelsRecycler.adapter = channelAdapter
    }

    private fun setupPlayer() {
        player = ExoPlayer.Builder(this).build().also { exo ->
            playerView.player = exo
            exo.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_BUFFERING -> {
                            bufferingBar.visibility = View.VISIBLE
                            statusText.text = "BUFFERING..."
                        }
                        Player.STATE_READY -> {
                            bufferingBar.visibility = View.GONE
                            statusText.text = "NOW PLAYING"
                            errorText.visibility = View.GONE
                        }
                        Player.STATE_ENDED -> {
                            bufferingBar.visibility = View.GONE
                            statusText.text = "ENDED"
                        }
                        Player.STATE_IDLE -> {
                            bufferingBar.visibility = View.GONE
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    bufferingBar.visibility = View.GONE
                    statusText.text = "PLAYBACK ERROR"
                    errorText.visibility = View.VISIBLE
                    errorText.text = error.message ?: "Stream error"
                }
            })
        }
    }

    private fun setupActions() {
        refreshButton.setOnClickListener {
            loadPlaylist(forceNetwork = true)
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString()?.trim() ?: ""
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        whatsappButton.setOnClickListener {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP_URL)))
            }
        }
    }

    private fun isActivated(): Boolean =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ACTIVATED, false)

    private fun showActivationDialog() {
        val container = FrameLayout(this)
        val input = EditText(this).apply {
            hint = "Activation code"
        }
        val pad = (16 * resources.displayMetrics.density).toInt()
        container.setPadding(pad, pad, pad, pad)
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("SAMIR TV")
            .setMessage("Enter activation code")
            .setView(container)
            .setCancelable(false)
            .setPositiveButton("Activate") { _, _ ->
                if (input.text.toString().trim() == ACTIVATION_CODE) {
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_ACTIVATED, true)
                        .apply()
                    bootstrapChannels()
                } else {
                    Toast.makeText(this, "Invalid code", Toast.LENGTH_SHORT).show()
                    showActivationDialog()
                }
            }
            .show()
    }

    private fun bootstrapChannels() {
        ioExecutor.execute {
            val cached = loadCachedChannels()
            if (cached.isNotEmpty()) {
                runOnUiThread {
                    applyLoadedChannels(cached, status = "CACHE LOADED", error = null)
                }
            } else {
                loadPlaylist(forceNetwork = true)
            }
        }
    }

    private fun loadPlaylist(forceNetwork: Boolean) {
        if (!loadingPlaylist.compareAndSet(false, true)) return

        runOnUiThread {
            player?.stop()
            displayedChannels = emptyList()
            channelAdapter.submitList(emptyList())
            allChannels = mutableListOf()
            errorText.visibility = View.GONE
            statusText.text = "LOADING PLAYLIST..."
            refreshButton.isEnabled = false
        }

        System.gc()

        ioExecutor.execute {
            var lastError: String? = null
            var parsed: MutableList<Channel>? = null

            if (!forceNetwork) {
                val cached = loadCachedChannels()
                if (cached.isNotEmpty()) {
                    parsed = cached
                }
            }

            if (parsed == null) {
                for (attempt in 0..MAX_RETRIES) {
                    try {
                        val list = fetchAndParsePlaylistStream()
                        if (list.isNotEmpty()) {
                            saveCachedChannelsSafe(list)
                            parsed = list
                            lastError = null
                            break
                        } else {
                            lastError = "Empty playlist response"
                        }
                    } catch (_: OutOfMemoryError) {
                        lastError = "OutOfMemoryError: Playlist exceeded device memory."
                        parsed = null
                        System.gc()
                        break
                    } catch (e: SocketTimeoutException) {
                        lastError = "Timeout: ${e.message ?: "Read timed out"}"
                    } catch (e: IOException) {
                        lastError = "Connection error: ${e.message ?: "IO failure"}"
                    } catch (e: Exception) {
                        lastError = e.message ?: "Unexpected error"
                    }
                }
            }

            val fallbackCache = if (parsed == null) loadCachedChannels() else mutableListOf()

            runOnUiThread {
                refreshButton.isEnabled = true
                loadingPlaylist.set(false)

                when {
                    parsed != null && parsed.isNotEmpty() -> {
                        applyLoadedChannels(parsed, status = "SERVER CONNECTED", error = null)
                    }
                    fallbackCache.isNotEmpty() -> {
                        applyLoadedChannels(
                            fallbackCache,
                            status = "CONNECTION ERROR",
                            error = lastError ?: "Using cached channels"
                        )
                    }
                    else -> {
                        statsText.text = "TOTAL 0  •  CATEGORIES 0  •  SHOWING 0"
                        statusText.text = "CONNECTION ERROR"
                        errorText.visibility = View.VISIBLE
                        errorText.text = lastError ?: "Failed to load playlist"
                    }
                }
            }
        }
    }

    private fun buildPlaylistUrl(): String =
        "http://$SERVER_HOST/get.php?username=$USERNAME&password=$PASSWORD&type=m3u_plus&output=mpegts"

    private fun fetchAndParsePlaylistStream(): MutableList<Channel> {
        val urlString = buildPlaylistUrl()
        val conn = openConnectionWithHostFallback(urlString)
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            conn.inputStream.use { stream ->
                parseM3uStream(stream)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnectionWithHostFallback(urlString: String): HttpURLConnection {
        val primaryUrl = URL(urlString)
        val targetUrl = try {
            InetAddress.getByName(primaryUrl.host)
            primaryUrl
        } catch (_: Exception) {
            primaryUrl
        }

        return (targetUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "IPTVSmartersPro")
            setRequestProperty("Connection", "close")
        }
    }

    private fun parseM3uStream(inputStream: InputStream): MutableList<Channel> {
        val result = ArrayList<Channel>(16_384)
        val reader = BufferedInputStream(inputStream, 64 * 1024).bufferedReader(Charsets.UTF_8)

        var pendingName: String? = null
        var pendingGroup = "Other"

        reader.forEachLine { rawLine ->
            if (result.size >= MAX_PARSE_CHANNELS) return@forEachLine
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachLine

            if (line.startsWith("#EXTINF:")) {
                pendingGroup = extractGroupTitle(line) ?: "Other"
                pendingName = extractChannelName(line)
            } else if (!line.startsWith("#")) {
                val name = pendingName ?: "Channel"
                val lowerGroup = pendingGroup.lowercase()
                if (!lowerGroup.contains("vod") && !lowerGroup.contains("series")) {
                    result.add(Channel(name = name, group = pendingGroup, url = line))
                }
                pendingName = null
                pendingGroup = "Other"
            }
        }
        return result
    }

    private fun extractGroupTitle(extinf: String): String? {
        val key = "group-title=\""
        val start = extinf.indexOf(key)
        if (start == -1) return null
        val valueStart = start + key.length
        val end = extinf.indexOf('"', valueStart)
        if (end == -1) return null
        return extinf.substring(valueStart, end).trim().ifEmpty { null }
    }

    private fun extractChannelName(extinf: String): String {
        val comma = extinf.lastIndexOf(',')
        if (comma == -1) return "Channel"
        return extinf.substring(comma + 1).trim().ifEmpty { "Channel" }
    }

    private fun saveCachedChannelsSafe(channels: List<Channel>) {
        val cacheFile = File(filesDir, CACHE_FILE_NAME)
        val tmpFile = File(filesDir, TMP_CACHE_FILE_NAME)
        val limit = minOf(channels.size, MAX_CACHE_CHANNELS)

        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpFile), 64 * 1024)).use { out ->
                out.writeInt(limit)
                for (i in 0 until limit) {
                    val ch = channels[i]
                    out.writeUTF(ch.name)
                    out.writeUTF(ch.group)
                    out.writeUTF(ch.url)
                }
                out.flush()
            }
            if (cacheFile.exists() && !cacheFile.delete()) {
                tmpFile.delete()
                return
            }
            if (!tmpFile.renameTo(cacheFile)) {
                tmpFile.copyTo(cacheFile, overwrite = true)
                tmpFile.delete()
            }
        } catch (_: Exception) {
            tmpFile.delete()
        }
    }

    private fun loadCachedChannels(): MutableList<Channel> {
        val cacheFile = File(filesDir, CACHE_FILE_NAME)
        if (!cacheFile.exists()) return mutableListOf()

        return try {
            DataInputStream(BufferedInputStream(FileInputStream(cacheFile), 64 * 1024)).use { input ->
                val count = minOf(input.readInt(), MAX_CACHE_CHANNELS)
                val list = ArrayList<Channel>(count.coerceAtMost(16_384))
                for (i in 0 until count) {
                    val name = input.readUTF()
                    val group = input.readUTF()
                    val url = input.readUTF()
                    list.add(Channel(name, group, url))
                }
                list
            }
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun applyLoadedChannels(channels: MutableList<Channel>, status: String, error: String?) {
        allChannels = channels
        val groupSet = LinkedHashSet<String>()
        groupSet.add("All Channels")
        for (ch in channels) {
            if (ch.group.isNotBlank()) groupSet.add(ch.group)
            if (groupSet.size >= MAX_CATEGORIES) break
        }
        categories = groupSet.toList()
        if (!categories.contains(selectedCategory)) {
            selectedCategory = "All Channels"
        }
        categoryAdapter.updateCategories(categories, selectedCategory)

        statusText.text = status
        if (error != null) {
            errorText.visibility = View.VISIBLE
            errorText.text = error
        } else {
            errorText.visibility = View.GONE
        }

        applyFilter()
    }

    private fun applyFilter() {
        val q = currentQuery.lowercase()
        val filtered = allChannels.asSequence()
            .filter { ch ->
                val groupOk = selectedCategory == "All Channels" || ch.group == selectedCategory
                val queryOk = q.isEmpty() || ch.name.lowercase().startsWith(q)
                groupOk && queryOk
            }
            .take(MAX_DISPLAY_CHANNELS)
            .toList()

        displayedChannels = filtered
        channelAdapter.submitList(filtered)
        statsText.text =
            "TOTAL ${allChannels.size}  •  CATEGORIES ${categories.size}  •  SHOWING ${filtered.size}"
    }

    private fun playChannel(channel: Channel) {
        val exo = player ?: return
        statusText.text = "BUFFERING..."
        errorText.visibility = View.GONE
        bufferingBar.visibility = View.VISIBLE
        exo.setMediaItem(MediaItem.fromUri(channel.url))
        exo.prepare()
        exo.playWhenReady = true
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
        ioExecutor.shutdownNow()
    }

    private class CategoryAdapter(
        private var items: List<String>,
        private var selected: String,
        private val onClick: (String) -> Unit
    ) : RecyclerView.Adapter<CategoryAdapter.VH>() {

        class VH(val textView: TextView) : RecyclerView.ViewHolder(textView)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = LayoutInflater.from(parent.context)
                .inflate(android.R.layout.simple_list_item_1, parent, false) as TextView
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val category = items[position]
            holder.textView.text = category
            holder.textView.alpha = if (category == selected) 1.0f else 0.7f
            holder.textView.setOnClickListener { onClick(category) }
        }

        override fun getItemCount(): Int = items.size

        fun updateSelected(newSelected: String) {
            selected = newSelected
            notifyDataSetChanged()
        }

        fun updateCategories(newItems: List<String>, newSelected: String) {
            items = newItems
            selected = newSelected
            notifyDataSetChanged()
        }
    }

    private class ChannelAdapter(
        private var items: List<Channel>,
        private val onClick: (Channel) -> Unit
    ) : RecyclerView.Adapter<ChannelAdapter.VH>() {

        class VH(val view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(android.R.id.text1)
            val subtitle: TextView = view.findViewById(android.R.id.text2)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(android.R.layout.simple_list_item_2, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val channel = items[position]
            holder.title.text = channel.name
            holder.subtitle.text = channel.group
            holder.view.setOnClickListener { onClick(channel) }
        }

        override fun getItemCount(): Int = items.size

        fun submitList(newItems: List<Channel>) {
            items = newItems
            notifyDataSetChanged()
        }
    }
}
