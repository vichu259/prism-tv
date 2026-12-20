package tv.prism.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tv.prism.app.data.ExternalSubtitleTrack
import tv.prism.app.data.Http
import tv.prism.app.data.Stream
import tv.prism.app.data.SubtitleFile
import tv.prism.app.data.SubtitleSearch

/** One subtitle or audio choice offered by the current stream. */
data class TrackOption(
    val label: String,
    val language: String?,
    val selected: Boolean,
    internal val group: Tracks.Group,
    internal val index: Int,
)

enum class PlayState { Idle, Loading, Playing, Error }

enum class SubtitleSize(val label: String, val scale: Float) {
    Small("Small", 0.85f),
    Normal("Normal", 1.15f),
    Large("Large", 1.45f),
    ExtraLarge("Extra Large", 1.80f),
}

enum class SubtitleStyle(val label: String) {
    Boxed("White on dark box"),
    Outline("White · black outline"),
    Yellow("Yellow · shadow"),
    Shadow("White · shadow"),
    HighContrast("Yellow on black box"),
}

enum class SubtitlePosition(val label: String, val bottomPaddingDp: Int, val bottomFraction: Float) {
    Low("Low", 32, 0.04f),
    Medium("Medium", 56, 0.08f),
    High("High", 112, 0.16f),
}

enum class AspectMode(val label: String) {
    Fit("Fit (original)"),
    Zoom("Zoom (crop bars)"),
    Fill("Stretch to fill"),
}

/** Optional manual speed override when a subtitle's FPS tag is wrong or missing. */
enum class SubtitleSpeed(val label: String, val fixedScale: Double?) {
    Auto("Auto", null),
    PalToFilm("25→23.98 (slower)", 25.0 / 23.976),
    FilmToPal("23.98→25 (faster)", 23.976 / 25.0),
}

data class SubtitleAppearance(
    val size: SubtitleSize = SubtitleSize.Normal,
    val style: SubtitleStyle = SubtitleStyle.Boxed,
    val position: SubtitlePosition = SubtitlePosition.Low,
)

/** Technical details of the currently playing video (resolution, FPS, duration, filename). */
data class VideoInfo(
    val width: Int,
    val height: Int,
    val fps: Float,
    val durationMs: Long,
    val filename: String?,
) {
    fun summary(): String = listOfNotNull(
        if (width > 0 && height > 0) "${height}p (${width}×${height})" else null,
        if (fps > 0f) "%.2f fps".format(java.util.Locale.US, fps).removeSuffix(".00 fps").let { if (it.endsWith("fps")) it else "$it fps" } else null,
        durationMs.takeIf { it > 0L }?.let { ms ->
            val min = (ms / 60_000L).toInt()
            if (min >= 60) "${min / 60}h ${min % 60}m" else "${min}m"
        },
        filename?.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")
}

/**
 * One ExoPlayer for the whole app. Preview and fullscreen attach their PlayerView to it, so
 * going fullscreen is instant and never re-buffers.
 */
@OptIn(UnstableApi::class)
class PlayerManager(context: Context) {
    private val appContext = context.applicationContext
    private val dataSource = OkHttpDataSource.Factory(Http.mediaClient)
    private val prefs = context.getSharedPreferences("prism_player", Context.MODE_PRIVATE)

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(
            // Fall back to a software decoder when the TV's hardware one can't handle a stream.
            DefaultRenderersFactory(context).setEnableDecoderFallback(true),
        )
        .setLoadControl(
            // Fast 1.5 s start for live zapping, generous 25–60 s ahead buffer (prioritizing time over
            // ExoPlayer's small 13 MB default byte cap) so bursty 1080p/4K IPTV VOD streams don't stall-loop,
            // plus a 10 s back-buffer for instant −10 s rewinds.
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(25_000, 60_000, 1_500, 5_000)
                .setBackBuffer(10_000, false)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build(),
        )
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, dataSource)))
        .build()
        .apply {
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            addListener(listener())
        }

    private val _state = MutableStateFlow(PlayState.Idle)
    val state: StateFlow<PlayState> = _state.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _ended = MutableStateFlow(false)
    val ended: StateFlow<Boolean> = _ended.asStateFlow()

    private val _aspectMode = MutableStateFlow(
        AspectMode.entries.firstOrNull { it.name == prefs.getString("aspect_mode", null) } ?: AspectMode.Fit,
    )
    val aspectMode: StateFlow<AspectMode> = _aspectMode.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    fun cycleAspectMode() {
        val modes = AspectMode.entries
        val next = modes[(modes.indexOf(_aspectMode.value) + 1) % modes.size]
        prefs.edit().putString("aspect_mode", next.name).apply()
        _aspectMode.value = next
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f)
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - _playbackSpeed.value) < 0.05f }
        val next = speeds[(idx + 1) % speeds.size]
        _playbackSpeed.value = next
        player.setPlaybackSpeed(next)
    }

    fun resetPlaybackSpeed() {
        if (_playbackSpeed.value != 1.0f) {
            _playbackSpeed.value = 1.0f
            player.setPlaybackSpeed(1.0f)
        }
    }

    /** Subtitle and audio choices for what's playing now; empty until the stream's tracks are known. */
    private val _textTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val textTracks: StateFlow<List<TrackOption>> = _textTracks.asStateFlow()
    private val _audioTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val audioTracks: StateFlow<List<TrackOption>> = _audioTracks.asStateFlow()

    private val _subtitleAppearance = MutableStateFlow(
        SubtitleAppearance(
            size = SubtitleSize.entries.firstOrNull { it.name == prefs.getString("sub_size", null) } ?: SubtitleSize.Normal,
            style = SubtitleStyle.entries.firstOrNull { it.name == prefs.getString("sub_style", null) } ?: SubtitleStyle.Boxed,
            position = SubtitlePosition.entries.firstOrNull { it.name == prefs.getString("sub_pos", null) } ?: SubtitlePosition.Low,
        ),
    )
    val subtitleAppearance: StateFlow<SubtitleAppearance> = _subtitleAppearance.asStateFlow()

    fun cycleSubtitleSize() {
        val sizes = SubtitleSize.entries
        val next = sizes[(sizes.indexOf(_subtitleAppearance.value.size) + 1) % sizes.size]
        prefs.edit().putString("sub_size", next.name).apply()
        _subtitleAppearance.value = _subtitleAppearance.value.copy(size = next)
    }

    fun cycleSubtitleStyle() {
        val styles = SubtitleStyle.entries
        val next = styles[(styles.indexOf(_subtitleAppearance.value.style) + 1) % styles.size]
        prefs.edit().putString("sub_style", next.name).apply()
        _subtitleAppearance.value = _subtitleAppearance.value.copy(style = next)
    }

    fun cycleSubtitlePosition() {
        val positions = SubtitlePosition.entries
        val next = positions[(positions.indexOf(_subtitleAppearance.value.position) + 1) % positions.size]
        prefs.edit().putString("sub_pos", next.name).apply()
        _subtitleAppearance.value = _subtitleAppearance.value.copy(position = next)
    }

    private val _externalSubtitles = MutableStateFlow<List<ExternalSubtitleTrack>>(emptyList())
    val externalSubtitles: StateFlow<List<ExternalSubtitleTrack>> = _externalSubtitles.asStateFlow()

    private val _activeExternalSubId = MutableStateFlow<String?>(null)
    val activeExternalSubId: StateFlow<String?> = _activeExternalSubId.asStateFlow()

    private val _subtitleOffsetMs = MutableStateFlow(0L)
    val subtitleOffsetMs: StateFlow<Long> = _subtitleOffsetMs.asStateFlow()

    private val _subtitleSpeed = MutableStateFlow(SubtitleSpeed.Auto)
    val subtitleSpeed: StateFlow<SubtitleSpeed> = _subtitleSpeed.asStateFlow()

    /** Effective FPS scale for the active external subtitle (manual override or Auto FPS). */
    fun effectiveFpsScale(subFps: Float): Double {
        _subtitleSpeed.value.fixedScale?.let { return it }
        val vFps = player.videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
        return SubtitleSearch.fpsScale(subFps, vFps)
    }

    /** Cycle speed mode while keeping the current subtitle line anchored at the current playback position. */
    fun cycleSubtitleSpeed() {
        val id = _activeExternalSubId.value ?: return
        val track = _externalSubtitles.value.firstOrNull { it.id == id } ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val oldScale = effectiveFpsScale(track.fps)
        val oldOffset = _subtitleOffsetMs.value
        val modes = SubtitleSpeed.entries
        val nextMode = modes[(modes.indexOf(_subtitleSpeed.value) + 1) % modes.size]
        _subtitleSpeed.value = nextMode
        saveSpeed(id, nextMode)
        val newScale = effectiveFpsScale(track.fps)
        if (oldScale != newScale && pos > 0L) {
            val srtTime = (pos - oldOffset) / oldScale
            val anchored = (pos - (srtTime * newScale).toLong()).coerceIn(-300_000L, 300_000L)
            _subtitleOffsetMs.value = anchored
            saveSync(id, anchored)
        }
    }

    /** Technical details of the active video (resolution, FPS, duration) to help pick matching subtitles. */
    fun currentVideoInfo(): VideoInfo? {
        val vf = player.videoFormat
        val dur = player.duration.coerceAtLeast(0L)
        val rawFile = current?.url?.substringBefore('?')?.substringAfterLast('/')
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: it }
            ?.takeIf { it.contains('.') && it.any(Char::isLetter) }
        if (vf == null && dur <= 0L && rawFile == null) return null
        return VideoInfo(
            width = vf?.width?.coerceAtLeast(0) ?: 0,
            height = vf?.height?.coerceAtLeast(0) ?: 0,
            fps = vf?.frameRate?.takeIf { it > 0f } ?: 0f,
            durationMs = dur,
            filename = rawFile,
        )
    }

    /** True when a downloaded .srt subtitle is active and can be shifted live. */
    fun canSyncSubtitles(): Boolean = _activeExternalSubId.value != null

    /** Shift the active downloaded .srt subtitle earlier (negative) or later (positive) — live, zero reload. */
    fun shiftSubtitleSync(deltaMs: Long) {
        val id = _activeExternalSubId.value ?: return
        val next = (_subtitleOffsetMs.value + deltaMs).coerceIn(-300_000L, 300_000L)
        _subtitleOffsetMs.value = next
        saveSync(id, next)
    }

    /** Set an exact sync offset (e.g., snapping a dialogue line to the current video timestamp). */
    fun setSubtitleSync(offsetMs: Long) {
        val id = _activeExternalSubId.value ?: return
        val clamped = offsetMs.coerceIn(-300_000L, 300_000L)
        _subtitleOffsetMs.value = clamped
        saveSync(id, clamped)
    }

    fun resetSubtitleSync() {
        val id = _activeExternalSubId.value
        _subtitleOffsetMs.value = 0L
        _subtitleSpeed.value = SubtitleSpeed.Auto
        if (id != null) {
            saveSync(id, 0L)
            saveSpeed(id, SubtitleSpeed.Auto)
        }
    }

    private fun syncKey(id: String) = "sync_$id"
    private fun speedKey(id: String) = "speed_$id"

    private fun loadSavedSync(id: String): Long = prefs.getLong(syncKey(id), 0L)

    private fun loadSavedSpeed(id: String): SubtitleSpeed =
        SubtitleSpeed.entries.firstOrNull { it.name == prefs.getString(speedKey(id), null) } ?: SubtitleSpeed.Auto

    private fun saveSync(id: String, offsetMs: Long) {
        prefs.edit().apply {
            if (offsetMs == 0L) remove(syncKey(id)) else putLong(syncKey(id), offsetMs)
        }.apply()
    }

    private fun saveSpeed(id: String, speed: SubtitleSpeed) {
        prefs.edit().apply {
            if (speed == SubtitleSpeed.Auto) remove(speedKey(id)) else putString(speedKey(id), speed.name)
        }.apply()
    }

    /** Load cached downloaded subtitles for a VOD stream without touching ExoPlayer's MediaSource. */
    fun setExternalSubtitles(tracks: List<ExternalSubtitleTrack>) {
        _externalSubtitles.value = tracks
        if (subtitlesOn && tracks.isNotEmpty()) {
            val pick = tracks.firstOrNull { it.language == subtitleLanguage } ?: tracks.first()
            _activeExternalSubId.value = pick.id
            _subtitleOffsetMs.value = loadSavedSync(pick.id)
            _subtitleSpeed.value = loadSavedSpeed(pick.id)
            disableEmbeddedText()
        } else {
            _activeExternalSubId.value = null
            _subtitleOffsetMs.value = 0L
            _subtitleSpeed.value = SubtitleSpeed.Auto
        }
    }

    /** Attach and immediately display a newly downloaded .srt track — zero ExoPlayer reload. */
    fun addAndSelectExternalSubtitle(track: ExternalSubtitleTrack) {
        val list = listOf(track) + _externalSubtitles.value.filterNot { it.id == track.id }
        _externalSubtitles.value = list
        _activeExternalSubId.value = track.id
        _subtitleOffsetMs.value = loadSavedSync(track.id)
        _subtitleSpeed.value = loadSavedSpeed(track.id)
        subtitlesOn = true
        subtitleLanguage = track.language
        disableEmbeddedText()
    }

    /** Switch to an already-downloaded .srt track — instant, zero ExoPlayer reload. */
    fun selectExternalSubtitle(id: String) {
        val track = _externalSubtitles.value.firstOrNull { it.id == id } ?: return
        _activeExternalSubId.value = track.id
        _subtitleOffsetMs.value = loadSavedSync(track.id)
        _subtitleSpeed.value = loadSavedSpeed(track.id)
        subtitlesOn = true
        subtitleLanguage = track.language
        disableEmbeddedText()
    }

    /** Delete a downloaded .srt track from disk and memory without interrupting playback. */
    fun removeExternalSubtitle(id: String) {
        SubtitleSearch.deleteCached(appContext, id)
        saveSync(id, 0L)
        saveSpeed(id, SubtitleSpeed.Auto)
        _externalSubtitles.value = _externalSubtitles.value.filterNot { it.id == id }
        if (_activeExternalSubId.value == id) {
            _activeExternalSubId.value = null
            _subtitleOffsetMs.value = 0L
            _subtitleSpeed.value = SubtitleSpeed.Auto
        }
    }

    private fun disableEmbeddedText() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
    }
    /** Remembered across streams: subtitles on/off and the language last picked. */
    private var subtitlesOn: Boolean
        get() = prefs.getBoolean("subs_on", false)
        set(v) = prefs.edit().putBoolean("subs_on", v).apply()
    private var subtitleLanguage: String?
        get() = prefs.getString("subs_lang", null)
        set(v) = prefs.edit().putString("subs_lang", v).apply()
    private var audioLanguage: String?
        get() = prefs.getString("audio_lang", null)
        set(v) = prefs.edit().putString("audio_lang", v).apply()
    /** Whether the remembered subtitle choice has been applied to the current stream yet. */
    private var appliedPreference = false

    /**
     * Called once when the server rejects a link with 403/404/410: provider links are short-lived
     * and sometimes point at a dead node, so the owner may fetch a fresh one and call [play] again
     * with retry = true. Not called a second time for the same stream.
     */
    var onLinkRejected: (() -> Unit)? = null
    private var relinked = false

    private var current: Stream? = null
    private var triedFallback = false
    private var retries = 0

    /** [startMs] > 0 resumes a movie part-way through; live channels always start at the live edge. */
    fun play(stream: Stream, startMs: Long = 0, retry: Boolean = false) {
        if (!retry) {
            relinked = false
            if (_activeExternalSubId.value == null) _subtitleOffsetMs.value = 0L
        }
        current = stream
        triedFallback = false
        retries = 0
        start(stream.url, stream, startMs)
    }

    fun seekBy(deltaMs: Long) {
        val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, dur))
    }

    fun togglePause() {
        player.playWhenReady = !player.playWhenReady
    }

    /** Remember to turn subtitles on for the next stream (e.g. after downloading from movie details). */
    fun preferSubtitles(language: String?) {
        subtitlesOn = true
        language?.let { subtitleLanguage = it }
    }

    private fun start(url: String, stream: Stream, startMs: Long = 0) {
        _error.value = null
        _ended.value = false
        _state.value = PlayState.Loading
        dataSource.setDefaultRequestProperties(stream.headers)
        dataSource.setUserAgent(stream.headers["User-Agent"])
        val item = MediaItem.Builder()
            .setUri(url)
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(6_000).build())
            .setSubtitleConfigurations(stream.subtitles.mapNotNull(::subtitleConfig))
            .build()
        // Overrides point at the previous stream's tracks; start fresh and let preferences pick.
        appliedPreference = false
        _textTracks.value = emptyList()
        _audioTracks.value = emptyList()
        val extActive = _activeExternalSubId.value != null
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesOn || extActive)
            .setPreferredTextLanguage(subtitleLanguage)
            .setSelectUndeterminedTextLanguage(subtitlesOn && !extActive)
            .setPreferredAudioLanguage(audioLanguage)
            .build()
        if (startMs > 0) player.setMediaItem(item, startMs) else player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
    }

    /** Turn subtitles off ([option] null) or show a specific embedded track; remembered for later streams. */
    fun selectSubtitles(option: TrackOption?) {
        _activeExternalSubId.value = null
        _subtitleOffsetMs.value = 0L
        val b = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            subtitlesOn = false
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT)
        } else {
            subtitlesOn = true
            option.language?.let { subtitleLanguage = it }
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
        }
        player.trackSelectionParameters = b.build()
    }

    fun selectAudio(option: TrackOption) {
        option.language?.let { audioLanguage = it }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
            .build()
    }

    private fun subtitleConfig(f: SubtitleFile): MediaItem.SubtitleConfiguration? {
        val ext = f.url.substringBefore('?').substringAfterLast('.', "").lowercase()
        val mime = when (ext) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "vtt", "webvtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "ttml", "dfxp", "xml" -> MimeTypes.APPLICATION_TTML
            else -> return null
        }
        return MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(f.url))
            .setMimeType(mime).setLanguage(f.language).setLabel(f.label).build()
    }

    private fun refreshTracks(tracks: Tracks) {
        _textTracks.value = options(tracks, C.TRACK_TYPE_TEXT)
        _audioTracks.value = options(tracks, C.TRACK_TYPE_AUDIO)
        // Subtitles were on (and no external SRT is active) but nothing matched the remembered language: take the first track there is.
        if (!appliedPreference && _textTracks.value.isNotEmpty()) {
            appliedPreference = true
            if (subtitlesOn && _activeExternalSubId.value == null && _textTracks.value.none { it.selected }) {
                selectSubtitles(_textTracks.value.first())
            }
        }
    }

    private fun options(tracks: Tracks, type: Int): List<TrackOption> {
        var n = 0
        return tracks.groups.filter { it.type == type }.flatMap { g ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { i ->
                val f = g.getTrackFormat(i)
                n++
                TrackOption(trackLabel(f, type, n), f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }, g.isTrackSelected(i), g, i)
            }
        }
    }

    private fun trackLabel(f: Format, type: Int, n: Int): String {
        val lang = f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED && it.isNotBlank() }
            ?.let { java.util.Locale(it).displayLanguage.replaceFirstChar(Char::uppercase) }
        val cc = f.sampleMimeType == MimeTypes.APPLICATION_CEA608 || f.sampleMimeType == MimeTypes.APPLICATION_CEA708
        val base = f.label?.takeIf { it.isNotBlank() } ?: lang ?: if (type == C.TRACK_TYPE_TEXT) "Subtitles $n" else "Audio $n"
        return when {
            cc -> "Closed captions" + (lang?.let { " · $it" } ?: "")
            type == C.TRACK_TYPE_AUDIO && f.channelCount >= 6 -> "$base · 5.1"
            else -> base
        }
    }

    /**
     * App went to the background: stop() frees the decoder and network but keeps the media item and
     * position, so [resume] can pick up (movies at the same spot, live channels at the live edge).
     */
    fun suspend() {
        if (player.mediaItemCount == 0) return
        player.playWhenReady = false
        player.stop()
    }

    fun resume() {
        if (player.mediaItemCount == 0 || current == null) return
        player.prepare()
        player.playWhenReady = true
    }

    fun stop() {
        current = null
        onLinkRejected = null
        _ended.value = false
        _externalSubtitles.value = emptyList()
        _activeExternalSubId.value = null
        _subtitleOffsetMs.value = 0L
        resetPlaybackSpeed()
        player.stop()
        player.clearMediaItems()
        _state.value = PlayState.Idle
    }

    fun release() = player.release()

    private fun listener() = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) = refreshTracks(tracks)

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> if (_state.value != PlayState.Error) _state.value = PlayState.Loading
                Player.STATE_READY -> { _state.value = PlayState.Playing; _ended.value = false; retries = 0 }
                Player.STATE_ENDED -> { _ended.value = true }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val stream = current ?: return
            when {
                // Live streams fall behind the window after a stall: jump back to the live edge.
                error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    player.seekToDefaultPosition(); player.prepare()
                }
                !triedFallback && stream.fallbackUrl != null -> {
                    triedFallback = true
                    start(stream.fallbackUrl, stream)
                }
                retries < 2 && error.errorCode in RETRYABLE -> {
                    retries++
                    player.prepare()
                }
                !relinked && onLinkRejected != null && httpStatus(error) in setOf(403, 404, 410) -> {
                    relinked = true
                    _state.value = PlayState.Loading
                    onLinkRejected?.invoke()
                }
                else -> {
                    _state.value = PlayState.Error
                    _error.value = describe(error)
                }
            }
        }
    }

    private fun httpStatus(e: PlaybackException): Int? =
        (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode

    private fun describe(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> when (val code = httpStatus(e)) {
            404, 410 -> "This channel isn't available right now: the provider's server doesn't have it (HTTP $code)"
            401, 403 -> "The provider refused this stream (HTTP $code). Your plan may not include it, or another device is using your account."
            429 -> "The provider is limiting requests. Wait a few minutes."
            in 500..599 -> "The provider's server had a problem (HTTP $code). Try again in a moment."
            else -> "The stream couldn't be opened (HTTP $code)"
        }
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Can't reach the stream: check your connection"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "This stream format isn't supported"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> "This TV can't decode this channel"
        else -> "Playback failed (${e.errorCodeName})"
    }

    private companion object {
        val RETRYABLE = setOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        )
    }
}
