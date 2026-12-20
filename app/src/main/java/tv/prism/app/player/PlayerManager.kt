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
import tv.prism.app.data.Http
import tv.prism.app.data.Stream
import tv.prism.app.data.SubtitleFile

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

data class SubtitleAppearance(
    val size: SubtitleSize = SubtitleSize.Normal,
    val style: SubtitleStyle = SubtitleStyle.Boxed,
)

/**
 * One ExoPlayer for the whole app. Preview and fullscreen attach their PlayerView to it, so
 * going fullscreen is instant and never re-buffers.
 */
@OptIn(UnstableApi::class)
class PlayerManager(context: Context) {
    private val dataSource = OkHttpDataSource.Factory(Http.client)
    private val prefs = context.getSharedPreferences("prism_player", Context.MODE_PRIVATE)

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(
            // Fall back to a software decoder when the TV's hardware one can't handle a stream.
            DefaultRenderersFactory(context).setEnableDecoderFallback(true),
        )
        .setLoadControl(
            // Start after 1 s of data instead of 2.5 s: faster zapping. Capped buffer for 1 GB TVs.
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(8_000, 30_000, 1_000, 2_000)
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

    /** Subtitle and audio choices for what's playing now; empty until the stream's tracks are known. */
    private val _textTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val textTracks: StateFlow<List<TrackOption>> = _textTracks.asStateFlow()
    private val _audioTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val audioTracks: StateFlow<List<TrackOption>> = _audioTracks.asStateFlow()

    private val _subtitleAppearance = MutableStateFlow(
        SubtitleAppearance(
            size = SubtitleSize.entries.firstOrNull { it.name == prefs.getString("sub_size", null) } ?: SubtitleSize.Normal,
            style = SubtitleStyle.entries.firstOrNull { it.name == prefs.getString("sub_style", null) } ?: SubtitleStyle.Boxed,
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
        if (!retry) relinked = false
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

    /** Attach a downloaded subtitle file to the currently playing stream without losing position. */
    fun attachSubtitle(file: SubtitleFile) {
        val stream = current ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        val updated = stream.copy(subtitles = stream.subtitles.filterNot { it.url == file.url } + file)
        current = updated
        subtitlesOn = true
        file.language?.let { subtitleLanguage = it }
        start(updated.url, updated, startMs = pos, autoPlay = wasPlaying)
    }

    private fun start(url: String, stream: Stream, startMs: Long = 0, autoPlay: Boolean = true) {
        _error.value = null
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
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesOn)
            .setPreferredTextLanguage(subtitleLanguage)
            .setSelectUndeterminedTextLanguage(subtitlesOn)
            .setPreferredAudioLanguage(audioLanguage)
            .build()
        if (startMs > 0) player.setMediaItem(item, startMs) else player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = autoPlay
    }

    /** Turn subtitles off ([option] null) or show a specific track; remembered for later streams. */
    fun selectSubtitles(option: TrackOption?) {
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
        // Subtitles were on but nothing matched the remembered language: take the first track there is.
        if (!appliedPreference && _textTracks.value.isNotEmpty()) {
            appliedPreference = true
            if (subtitlesOn && _textTracks.value.none { it.selected }) selectSubtitles(_textTracks.value.first())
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
                Player.STATE_READY -> { _state.value = PlayState.Playing; retries = 0 }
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
