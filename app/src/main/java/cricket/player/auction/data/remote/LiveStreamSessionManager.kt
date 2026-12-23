package cricket.player.auction.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.video.BitmapSource
import com.pedro.encoder.input.video.CameraHelper
import com.pedro.encoder.utils.gl.TranslateTo
import com.pedro.library.generic.GenericStream
import com.pedro.library.rtmp.RtmpCamera2
import com.pedro.library.view.OpenGlView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AuctionSoldSummary(
    val playerName: String,
    val teamShortCode: String,
    val soldPriceText: String
)

data class ScorebugBall(
    val label: String,
    val kind: String // "WICKET", "FOUR", "SIX", "DOT", "RUN", "EXTRA"
)

data class MatchScorebugSnapshot(
    val battingTeamName: String,
    val battingTeamShort: String,
    val bowlingTeamName: String,
    val bowlingTeamShort: String,
    val runs: Int,
    val wickets: Int,
    val oversStr: String,
    val totalOvers: Int,
    val currentInnings: Int,
    val targetRuns: Int,
    val needRuns: Int,
    val ballsRemaining: Int,
    val firstInningsSummary: String,
    val crr: String,
    val strikerName: String,
    val strikerRuns: Int,
    val strikerBalls: Int,
    val nonStrikerName: String,
    val nonStrikerRuns: Int,
    val nonStrikerBalls: Int,
    val overNumberDisplay: Int,
    val thisOverBalls: List<ScorebugBall>,
    val bowlerName: String,
    val bowlerFigures: String,
    val bowlerEcon: String,
    val matchTagLabel: String = "LEAGUE MATCH",
    val matchId: String = "",
    val totalBallCount: Int = 0,
    val lastBallEvent: String = "",
    val lastBallBatsmanName: String = "",
    val rrr: String = "0.00",
    val topBatterStat: String = "",
    val topBowlerStat: String = "",
    val matchStatus: String = "",
    val winnerTeamName: String = "",
    val resultSummary: String = ""
)

enum class BroadcastAnimKind {
    FOUR, SIX, WICKET, FIFTY, HUNDRED, TARGET_CHASE, VICTORY
}

enum class StreamQuality(
    val label: String,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val ytResolution: String
) {
    HD_720("720p HD", 1280, 720, 2800 * 1000, "720p"),
    FHD_1080("1080p Full HD", 1920, 1080, 6000 * 1000, "1080p")
}

enum class StreamOrientation(val label: String) {
    VERTICAL("Vertical (9:16)"),
    HORIZONTAL("Horizontal (16:9)")
}

data class BroadcastAnimState(
    val kind: BroadcastAnimKind,
    val title: String,
    val subtitle: String,
    val startTimeMs: Long,
    val durationMs: Long = 3800L
)

data class AuctionBroadcastSnapshot(
    val tournamentName: String,
    val playerName: String,
    val playerSet: String,
    val playerRole: String,
    val playerCountry: String,
    val basePriceText: String,
    val currentBidText: String,
    val timerSeconds: Int,
    val hasBid: Boolean,
    val biddingTeamName: String,
    val biddingTeamShort: String,
    val biddingTeamPurseText: String,
    val biddingTeamSquadText: String,
    val biddingTeamColorHex: String,
    val lastThreeSold: List<AuctionSoldSummary>
)

object LiveStreamSessionManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var rtmpCamera: RtmpCamera2? = null
    private var auctionStream: GenericStream? = null
    private var auctionGraphicFilter: ImageObjectFilterRender? = null
    private var monitorJob: Job? = null
    private var animJob: Job? = null
    private var carouselJob: Job? = null
    private var overlayFilter: ImageObjectFilterRender? = null
    private var lastOverlayLines: List<String> = emptyList()
    private var lastMatchScorebug: MatchScorebugSnapshot? = null
    private var showOverlay: Boolean = true
    private var activeAnim: BroadcastAnimState? = null
    private var statsCarouselIndex: Int = 0

    private var prevMatchId: String = ""
    private var prevBallCount: Int = -1
    private var prevInnings: Int = 1
    private val celebratedMilestones = mutableSetOf<String>()
    private val celebratedTargets = mutableSetOf<String>()
    private val celebratedVictories = mutableSetOf<String>()

    private val _isAuctionBroadcastActive = MutableStateFlow(false)
    val isAuctionBroadcastActive: StateFlow<Boolean> = _isAuctionBroadcastActive.asStateFlow()

    private val _activeBroadcast = MutableStateFlow<YouTubeBroadcastResult?>(null)
    val activeBroadcast: StateFlow<YouTubeBroadcastResult?> = _activeBroadcast.asStateFlow()

    private val _isRtmpStreaming = MutableStateFlow(false)
    val isRtmpStreaming: StateFlow<Boolean> = _isRtmpStreaming.asStateFlow()

    private val _isYouTubeLive = MutableStateFlow(false)
    val isYouTubeLive: StateFlow<Boolean> = _isYouTubeLive.asStateFlow()

    private val _streamStatusText = MutableStateFlow("DIRECT STREAM STUDIO")
    val streamStatusText: StateFlow<String> = _streamStatusText.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _useFrontCamera = MutableStateFlow(false)
    val useFrontCamera: StateFlow<Boolean> = _useFrontCamera.asStateFlow()

    private val _isMicMuted = MutableStateFlow(false)
    val isMicMuted: StateFlow<Boolean> = _isMicMuted.asStateFlow()

    private val _streamQuality = MutableStateFlow(StreamQuality.FHD_1080)
    val streamQuality: StateFlow<StreamQuality> = _streamQuality.asStateFlow()

    private val _streamOrientation = MutableStateFlow(StreamOrientation.VERTICAL)
    val streamOrientation: StateFlow<StreamOrientation> = _streamOrientation.asStateFlow()

    private val connectChecker = object : ConnectChecker {
        override fun onConnectionStarted(url: String) {
            mainHandler.post { _streamStatusText.value = "Connecting RTMP to YouTube..." }
        }

        override fun onConnectionSuccess() {
            mainHandler.post {
                _isRtmpStreaming.value = true
                _errorMessage.value = null
                if (!_isYouTubeLive.value) {
                    _streamStatusText.value = "RTMP Connected • Going LIVE on YouTube..."
                }
            }
        }

        override fun onConnectionFailed(reason: String) {
            mainHandler.post {
                _isRtmpStreaming.value = false
                _isYouTubeLive.value = false
                _isAuctionBroadcastActive.value = false
                _errorMessage.value = "RTMP failed: $reason"
                _streamStatusText.value = "RTMP Connection Failed"
                runCatching { rtmpCamera?.stopStream() }
                runCatching { auctionStream?.stopStream() }
            }
        }

        override fun onNewBitrate(bitrate: Long) {}

        override fun onDisconnect() {
            mainHandler.post {
                _isRtmpStreaming.value = false
                _isYouTubeLive.value = false
                _isAuctionBroadcastActive.value = false
                if (_activeBroadcast.value == null) {
                    _streamStatusText.value = "DIRECT STREAM STUDIO"
                }
            }
        }

        override fun onAuthError() {
            mainHandler.post { _errorMessage.value = "YouTube RTMP Auth Error" }
        }

        override fun onAuthSuccess() {}
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun setStatusText(text: String) {
        _streamStatusText.value = text
    }

    fun setError(text: String?) {
        _errorMessage.value = text
    }

    fun setBroadcastResult(res: YouTubeBroadcastResult?) {
        _activeBroadcast.value = res
    }

    fun updateLiveState(isLive: Boolean, statusText: String) {
        _isYouTubeLive.value = isLive
        _streamStatusText.value = statusText
    }

    fun setMonitorJob(job: Job?) {
        monitorJob?.cancel()
        monitorJob = job
    }

    private fun startCameraPreviewWithFallback(cam: RtmpCamera2, quality: StreamQuality) {
        val facing = if (_useFrontCamera.value) CameraHelper.Facing.FRONT else CameraHelper.Facing.BACK
        val startedSelected = runCatching {
            cam.startPreview(facing, quality.width, quality.height)
            true
        }.getOrDefault(false)
        if (!startedSelected && quality != StreamQuality.HD_720) {
            cam.startPreview(facing, StreamQuality.HD_720.width, StreamQuality.HD_720.height)
        }
    }

    fun setStreamQuality(quality: StreamQuality) {
        _streamQuality.value = quality
        val cam = rtmpCamera
        if (cam != null && !cam.isStreaming) {
            runCatching {
                if (cam.isOnPreview) cam.stopPreview()
                startCameraPreviewWithFallback(cam, quality)
                overlayFilter = null
                applyOverlayToCamera(cam)
            }
        }
    }

    fun setStreamOrientation(orientation: StreamOrientation) {
        _streamOrientation.value = orientation
        val cam = rtmpCamera
        if (cam != null) {
            runCatching { applyOverlayToCamera(cam) }
        }
    }

    fun attachOpenGlView(openGlView: OpenGlView, context: Context) {
        val existing = rtmpCamera
        val quality = _streamQuality.value
        if (existing != null) {
            runCatching {
                existing.replaceView(openGlView)
                if (!existing.isOnPreview) {
                    startCameraPreviewWithFallback(existing, quality)
                }
                overlayFilter = null
                applyOverlayToCamera(existing)
                mainHandler.postDelayed({ applyOverlayToCamera(existing) }, 200L)
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to attach camera preview"
            }
            return
        }

        val cam = RtmpCamera2(openGlView, connectChecker)
        rtmpCamera = cam
        runCatching {
            if (!cam.isOnPreview) {
                startCameraPreviewWithFallback(cam, quality)
            }
            overlayFilter = null
            applyOverlayToCamera(cam)
            mainHandler.postDelayed({ applyOverlayToCamera(cam) }, 200L)
        }.onFailure { err ->
            _errorMessage.value = err.localizedMessage ?: "Camera preview failed"
        }
    }

    fun detachOpenGlView(context: Context) {
        val cam = rtmpCamera ?: return
        if (cam.isStreaming) {
            // Keep RTMP stream + OpenGL score overlay running offscreen in background!
            runCatching {
                cam.replaceView(context.applicationContext)
                overlayFilter = null
                applyOverlayToCamera(cam)
                mainHandler.postDelayed({ applyOverlayToCamera(cam) }, 200L)
            }
        } else {
            runCatching {
                if (cam.isOnPreview) cam.stopPreview()
            }
            rtmpCamera = null
            overlayFilter = null
        }
    }

    fun startRtmpStream(context: Context, res: YouTubeBroadcastResult, hasAudioPermission: Boolean): Boolean {
        val cam = rtmpCamera
        if (cam == null || res.ingestionAddress.isBlank() || res.streamKey.isBlank()) {
            _errorMessage.value = "Camera or RTMP ingestion info not ready."
            return false
        }
        return try {
            if (!cam.isStreaming) {
                if (hasAudioPermission) {
                    runCatching {
                        if (!cam.prepareAudio(128 * 1000, 44100, true)) {
                            cam.prepareAudio()
                        }
                    }
                }
                val rotation = if (_streamOrientation.value == StreamOrientation.HORIZONTAL) {
                    0
                } else {
                    runCatching { CameraHelper.getCameraOrientation(context) }.getOrDefault(0)
                }
                val q = _streamQuality.value
                val videoOk = (q == StreamQuality.FHD_1080 && cam.prepareVideo(q.width, q.height, 30, q.bitrateBps, rotation)) ||
                    cam.prepareVideo(StreamQuality.HD_720.width, StreamQuality.HD_720.height, 30, StreamQuality.HD_720.bitrateBps, rotation) ||
                    cam.prepareVideo(640, 480, 30, 1200 * 1000, rotation)
                if (!videoOk) {
                    _errorMessage.value = "Could not initialize camera video encoder for RTMP stream."
                    return false
                }
                val base = res.ingestionAddress.trimEnd('/')
                cam.startStream("$base/${res.streamKey}")
                if (_isMicMuted.value) {
                    runCatching { cam.disableAudio() }
                }
            }
            _activeBroadcast.value = res
            _isRtmpStreaming.value = true
            _streamStatusText.value = "Connecting RTMP to YouTube..."
            applyOverlayToCamera(cam)
            ensureCarouselTickerRunning()
            true
        } catch (e: Exception) {
            _errorMessage.value = "RTMP start error: ${e.localizedMessage}"
            false
        }
    }

    fun switchCamera() {
        _useFrontCamera.value = !_useFrontCamera.value
        runCatching { rtmpCamera?.switchCamera() }
    }

    fun setMicMuted(context: Context, muted: Boolean) {
        _isMicMuted.value = muted
        rtmpCamera?.let { cam ->
            runCatching {
                if (muted) cam.disableAudio() else cam.enableAudio()
            }
        }
        auctionStream?.let { stream ->
            val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            runCatching {
                stream.changeAudioSource(if (muted || !hasMic) NoAudioSource() else MicrophoneSource())
            }
        }
    }

    fun toggleMicMuted(context: Context) {
        setMicMuted(context, !_isMicMuted.value)
    }

    fun stopStreamAndRelease(stopPreviewIfIdle: Boolean = false) {
        monitorJob?.cancel()
        monitorJob = null
        animJob?.cancel()
        animJob = null
        carouselJob?.cancel()
        carouselJob = null
        activeAnim = null
        val cam = rtmpCamera
        if (cam != null) {
            runCatching {
                if (cam.isStreaming) cam.stopStream()
                if (stopPreviewIfIdle && cam.isOnPreview) cam.stopPreview()
            }
            if (stopPreviewIfIdle) {
                rtmpCamera = null
                overlayFilter = null
            }
        }
        val aStream = auctionStream
        if (aStream != null) {
            runCatching {
                if (aStream.isStreaming) aStream.stopStream()
                aStream.release()
            }
            auctionStream = null
            auctionGraphicFilter = null
        }
        _isAuctionBroadcastActive.value = false
        _isRtmpStreaming.value = false
        _isYouTubeLive.value = false
        _activeBroadcast.value = null
        _streamStatusText.value = "DIRECT STREAM STUDIO"
    }

    /**
     * Starts a camera-free 1280x720 Auction Broadcast graphic stream to YouTube RTMP.
     * Continues running offscreen while the admin navigates back to the Auction area.
     */
    fun startAuctionGraphicStream(
        context: Context,
        res: YouTubeBroadcastResult,
        hasAudioPermission: Boolean,
        initialSnapshot: AuctionBroadcastSnapshot
    ): Boolean {
        if (res.ingestionAddress.isBlank() || res.streamKey.isBlank()) {
            _errorMessage.value = "YouTube RTMP ingestion info not ready."
            return false
        }
        return try {
            // Stop any previous camera or auction stream cleanly
            runCatching {
                if (rtmpCamera?.isStreaming == true) rtmpCamera?.stopStream()
                if (auctionStream?.isStreaming == true) auctionStream?.stopStream()
                auctionStream?.release()
            }

            val bgBmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.rgb(9, 16, 34))
            }
            val bmpSource = BitmapSource(bgBmp)
            val audioSource = if (hasAudioPermission && !_isMicMuted.value) MicrophoneSource() else NoAudioSource()
            val stream = GenericStream(context.applicationContext, connectChecker, bmpSource, audioSource)

            val q = _streamQuality.value
            val videoOk = (q == StreamQuality.FHD_1080 && stream.prepareVideo(1920, 1080, 5000 * 1000)) ||
                stream.prepareVideo(1280, 720, 2500 * 1000) ||
                stream.prepareVideo(854, 480, 1500 * 1000)
            if (!videoOk) {
                _errorMessage.value = "Could not initialize video encoder for Auction Live Stream."
                return false
            }
            val audioOk = runCatching {
                stream.prepareAudio(44100, true, 128 * 1000)
            }.getOrDefault(false)
            if (!audioOk) {
                _errorMessage.value = "Could not initialize audio encoder for Auction Live Stream."
                return false
            }

            val filter = ImageObjectFilterRender().also {
                stream.getGlInterface().setFilter(it)
                it.setImage(buildAuctionBroadcastBitmap(initialSnapshot))
                it.setScale(100f, 100f)
                it.setPosition(TranslateTo.CENTER)
            }

            val base = res.ingestionAddress.trimEnd('/')
            stream.startStream("$base/${res.streamKey}")

            auctionStream = stream
            auctionGraphicFilter = filter
            _activeBroadcast.value = res
            _isAuctionBroadcastActive.value = true
            _isRtmpStreaming.value = true
            _streamStatusText.value = "Connecting Auction Broadcast to YouTube..."
            true
        } catch (e: Exception) {
            _errorMessage.value = "Auction stream start error: ${e.localizedMessage}"
            false
        }
    }

    fun updateAuctionBroadcastFrame(snapshot: AuctionBroadcastSnapshot) {
        val filter = auctionGraphicFilter ?: return
        if (auctionStream?.isStreaming != true && !_isAuctionBroadcastActive.value) return
        runCatching {
            val bmp = buildAuctionBroadcastBitmap(snapshot)
            filter.setImage(bmp)
        }
    }

    private fun buildAuctionBroadcastBitmap(s: AuctionBroadcastSnapshot): Bitmap {
        val w = 1280
        val h = 720
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Deep stadium navy background
        canvas.drawColor(android.graphics.Color.rgb(9, 16, 34))

        val accentColor = runCatching {
            android.graphics.Color.parseColor(s.biddingTeamColorHex)
        }.getOrDefault(android.graphics.Color.rgb(245, 158, 11))

        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val normal = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)

        // ---------------- TOP BAR: LAST BIDDING TEAM & PURSE ----------------
        val topRect = RectF(24f, 18f, w - 24f, 134f)
        val topBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(17, 29, 58)
            style = Paint.Style.FILL
        }
        val topBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(topRect, 20f, 20f, topBg)
        canvas.drawRoundRect(topRect, 20f, 20f, topBorder)

        // LIVE pill
        val livePillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(220, 38, 38)
        }
        canvas.drawRoundRect(RectF(44f, 34f, 152f, 70f), 10f, 10f, livePillPaint)
        val liveTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 20f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("● LIVE", 98f, 59f, liveTextPaint)

        val tourneyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 22f
            typeface = bold
        }
        canvas.drawText(s.tournamentName.uppercase().take(36), 170f, 59f, tourneyPaint)

        val teamLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 18f
            typeface = bold
        }
        val teamTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            typeface = bold
        }
        if (s.hasBid) {
            canvas.drawText("LAST BIDDING TEAM", 44f, 94f, teamLabelPaint)
            canvas.drawText("${s.biddingTeamShort} • ${s.biddingTeamName.take(26)}", 44f, 122f, teamTitlePaint)
        } else {
            canvas.drawText("BIDDING STATUS", 44f, 94f, teamLabelPaint)
            canvas.drawText("OPEN FOR BIDS • NO BIDS YET", 44f, 122f, teamTitlePaint)
        }

        // Purse box on right side of top bar
        val purseBox = RectF(w - 430f, 30f, w - 42f, 122f)
        val purseBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(10, 20, 42)
        }
        val purseBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(34, 197, 94)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(purseBox, 14f, 14f, purseBg)
        canvas.drawRoundRect(purseBox, 14f, 14f, purseBorder)

        val purseLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(134, 239, 172)
            textSize = 16f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        val purseValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(74, 222, 128)
            textSize = 32f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        val squadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(203, 213, 225)
            textSize = 16f
            typeface = normal
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(if (s.hasBid) "BIDDING TEAM PURSE LEFT" else "WAITING FOR BID", w - 60f, 56f, purseLabel)
        canvas.drawText(s.biddingTeamPurseText, w - 60f, 92f, purseValue)
        canvas.drawText(s.biddingTeamSquadText, w - 60f, 114f, squadPaint)

        // ---------------- CENTRE: CURRENT PLAYER SET & LIVE BIDDING ----------------
        val centerRect = RectF(24f, 152f, w - 24f, 526f)
        val centerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(15, 25, 50)
        }
        val centerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(245, 158, 11)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(centerRect, 24f, 24f, centerBg)
        canvas.drawRoundRect(centerRect, 24f, 24f, centerBorder)

        // Current Set pill
        val setPill = RectF(52f, 174f, 540f, 220f)
        val setPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(45, 56, 189, 248)
        }
        val setPillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(setPill, 12f, 12f, setPillPaint)
        canvas.drawRoundRect(setPill, 12f, 12f, setPillBorder)
        val setTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(125, 211, 252)
            textSize = 22f
            typeface = bold
        }
        canvas.drawText("SET: ${s.playerSet.uppercase().take(28)}", 72f, 205f, setTextPaint)

        // Timer badge on top-right of center stage
        val timerRect = RectF(w - 220f, 172f, w - 52f, 224f)
        val timerColor = if (s.timerSeconds <= 5) android.graphics.Color.rgb(239, 68, 68) else android.graphics.Color.rgb(56, 189, 248)
        val timerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = timerColor }
        canvas.drawRoundRect(timerRect, 14f, 14f, timerBg)
        val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("⏱ ${s.timerSeconds}s", w - 136f, 207f, timerPaint)

        // Player Name
        val playerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 56f
            typeface = bold
        }
        canvas.drawText(s.playerName.take(26), 52f, 296f, playerPaint)

        // Role • Country • Base Price
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(203, 213, 225)
            textSize = 26f
            typeface = bold
        }
        canvas.drawText("${s.playerRole}  •  ${s.playerCountry}  •  Base: ${s.basePriceText}", 52f, 342f, metaPaint)

        // Live Bidding Highlight Panel inside center
        val bidPanel = RectF(52f, 372f, w - 52f, 502f)
        val bidPanelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(11, 34, 48)
        }
        val bidPanelBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (s.hasBid) android.graphics.Color.rgb(34, 197, 94) else android.graphics.Color.rgb(250, 204, 21)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(bidPanel, 18f, 18f, bidPanelBg)
        canvas.drawRoundRect(bidPanel, 18f, 18f, bidPanelBorder)

        val bidLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 20f
            typeface = bold
        }
        val bidAmountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (s.hasBid) android.graphics.Color.rgb(74, 222, 128) else android.graphics.Color.rgb(250, 204, 21)
            textSize = 54f
            typeface = bold
        }
        canvas.drawText(if (s.hasBid) "CURRENT LIVE BID" else "BASE PRICE", 80f, 408f, bidLabelPaint)
        canvas.drawText(s.currentBidText, 80f, 474f, bidAmountPaint)

        val leadingLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 20f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        val leadingTeamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 42f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("LEADING TEAM", w - 80f, 408f, leadingLabelPaint)
        canvas.drawText(
            if (s.hasBid) "${s.biddingTeamShort} (${s.biddingTeamName.take(18)})" else "NO BIDS YET",
            w - 80f,
            468f,
            leadingTeamPaint
        )

        // ---------------- BOTTOM BAR: LAST 3 PLAYERS SOLD ----------------
        val bottomHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 20f
            typeface = bold
        }
        canvas.drawText("LAST 3 PLAYERS SOLD", 28f, 558f, bottomHeaderPaint)

        val soldList = s.lastThreeSold.take(3)
        val cardGap = 16f
        val cardWidth = (w - 48f - cardGap * 2) / 3f
        val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(20, 32, 60)
        }
        val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(51, 65, 85)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val soldNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 24f
            typeface = bold
        }
        val soldMetaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(74, 222, 128)
            textSize = 22f
            typeface = bold
        }

        for (i in 0 until 3) {
            val left = 24f + i * (cardWidth + cardGap)
            val cardRect = RectF(left, 572f, left + cardWidth, 696f)
            canvas.drawRoundRect(cardRect, 16f, 16f, cardBg)
            canvas.drawRoundRect(cardRect, 16f, 16f, cardBorder)
            val item = soldList.getOrNull(i)
            if (item != null) {
                canvas.drawText(item.playerName.take(22), left + 18f, 616f, soldNamePaint)
                canvas.drawText("SOLD TO ${item.teamShortCode}  •  ${item.soldPriceText}", left + 18f, 660f, soldMetaPaint)
            } else {
                canvas.drawText("Awaiting Sale #${i + 1}", left + 18f, 642f, teamLabelPaint)
            }
        }
        return bmp
    }

    fun updateOverlay(lines: List<String>, visible: Boolean = showOverlay) {
        lastOverlayLines = lines
        showOverlay = visible
        val cam = rtmpCamera ?: return
        applyOverlayToCamera(cam)
    }

    fun updateMatchScorebug(snapshot: MatchScorebugSnapshot, visible: Boolean = showOverlay) {
        lastMatchScorebug = snapshot
        showOverlay = visible

        if (snapshot.matchId.isNotBlank()) {
            if (snapshot.matchId != prevMatchId) {
                prevMatchId = snapshot.matchId
                prevBallCount = snapshot.totalBallCount
                prevInnings = snapshot.currentInnings
            } else {
                // Victory animation when target chased down, overs completed, all out, or result declared
                if (snapshot.matchStatus == "COMPLETED" &&
                    celebratedVictories.add("${snapshot.matchId}:${snapshot.resultSummary}")
                ) {
                    val winTitle = if (snapshot.winnerTeamName.isNotBlank()) {
                        "🏆  VICTORY! ${snapshot.winnerTeamName.uppercase()}"
                    } else {
                        "🏆  MATCH CONCLUDED!"
                    }
                    triggerBroadcastAnimation(
                        kind = BroadcastAnimKind.VICTORY,
                        title = winTitle,
                        subtitle = snapshot.resultSummary.ifBlank { "CHAMPION CROWNED!" }.uppercase()
                    )
                } else if (snapshot.currentInnings == 2 &&
                    (prevInnings == 1 || (snapshot.runs == 0 && snapshot.wickets == 0 && snapshot.oversStr == "0.0")) &&
                    celebratedTargets.add("${snapshot.matchId}:${snapshot.targetRuns}")
                ) {
                    triggerBroadcastAnimation(
                        kind = BroadcastAnimKind.TARGET_CHASE,
                        title = "🎯 TARGET ${snapshot.targetRuns} RUNS",
                        subtitle = "${snapshot.battingTeamShort} NEED ${snapshot.targetRuns} IN ${snapshot.totalOvers} OV  •  RRR ${snapshot.rrr}"
                    )
                } else if (snapshot.strikerRuns >= 100 &&
                    celebratedMilestones.add("${snapshot.matchId}:${snapshot.strikerName}:100")
                ) {
                    triggerBroadcastAnimation(
                        kind = BroadcastAnimKind.HUNDRED,
                        title = "💯  100 CENTURY!",
                        subtitle = "${snapshot.strikerName.uppercase()}  •  ${snapshot.strikerRuns}* (${snapshot.strikerBalls}B)"
                    )
                } else if (snapshot.nonStrikerRuns >= 100 &&
                    celebratedMilestones.add("${snapshot.matchId}:${snapshot.nonStrikerName}:100")
                ) {
                    triggerBroadcastAnimation(
                        kind = BroadcastAnimKind.HUNDRED,
                        title = "💯  100 CENTURY!",
                        subtitle = "${snapshot.nonStrikerName.uppercase()}  •  ${snapshot.nonStrikerRuns}* (${snapshot.nonStrikerBalls}B)"
                    )
                } else if (snapshot.strikerRuns in 50..99 &&
                    celebratedMilestones.add("${snapshot.matchId}:${snapshot.strikerName}:50")
                ) {
                    triggerBroadcastAnimation(
                        kind = BroadcastAnimKind.FIFTY,
                        title = "🌟  50 HALF-CENTURY!",
                        subtitle = "${snapshot.strikerName.uppercase()}  •  ${snapshot.strikerRuns}* (${snapshot.strikerBalls}B)"
                    )
                } else if (snapshot.nonStrikerRuns in 50..99 &&
                    celebratedMilestones.add("${snapshot.matchId}:${snapshot.nonStrikerName}:50")
                ) {
                    triggerBroadcastAnimation(
                        kind = BroadcastAnimKind.FIFTY,
                        title = "🌟  50 HALF-CENTURY!",
                        subtitle = "${snapshot.nonStrikerName.uppercase()}  •  ${snapshot.nonStrikerRuns}* (${snapshot.nonStrikerBalls}B)"
                    )
                } else if (snapshot.totalBallCount > prevBallCount) {
                    val batsName = snapshot.lastBallBatsmanName.ifBlank { snapshot.strikerName }.uppercase()
                    when (snapshot.lastBallEvent) {
                        "WICKET" -> triggerBroadcastAnimation(
                            kind = BroadcastAnimKind.WICKET,
                            title = "☝️  WICKET!  OUT!",
                            subtitle = "${snapshot.bowlerName.uppercase()} STRIKES  •  ${snapshot.battingTeamShort} ${snapshot.runs}/${snapshot.wickets}"
                        )
                        "SIX" -> triggerBroadcastAnimation(
                            kind = BroadcastAnimKind.SIX,
                            title = "6️⃣  MAXIMUM SIX!",
                            subtitle = "$batsName  •  OUT OF THE PARK!"
                        )
                        "FOUR" -> triggerBroadcastAnimation(
                            kind = BroadcastAnimKind.FOUR,
                            title = "4️⃣  CRACKING FOUR!",
                            subtitle = "$batsName  •  BOUNDARY!"
                        )
                    }
                }
                prevBallCount = snapshot.totalBallCount
                prevInnings = snapshot.currentInnings
            }
        }

        val cam = rtmpCamera ?: return
        applyOverlayToCamera(cam)
        ensureCarouselTickerRunning()
    }

    private fun triggerBroadcastAnimation(kind: BroadcastAnimKind, title: String, subtitle: String) {
        val start = System.currentTimeMillis()
        val duration = when (kind) {
            BroadcastAnimKind.VICTORY -> 6500L
            BroadcastAnimKind.TARGET_CHASE -> 4500L
            else -> 3600L
        }
        activeAnim = BroadcastAnimState(kind, title, subtitle, start, duration)
        animJob?.cancel()
        animJob = managerScope.launch {
            while (isActive) {
                val elapsed = System.currentTimeMillis() - start
                if (elapsed >= duration) break
                rtmpCamera?.let { cam ->
                    if (showOverlay) applyOverlayToCamera(cam)
                }
                delay(55L)
            }
            activeAnim = null
            rtmpCamera?.let { cam ->
                if (showOverlay) applyOverlayToCamera(cam)
            }
        }
    }

    private fun ensureCarouselTickerRunning() {
        if (carouselJob?.isActive == true) return
        carouselJob = managerScope.launch {
            while (isActive) {
                delay(5000L)
                if (!_isRtmpStreaming.value) break
                statsCarouselIndex = (statsCarouselIndex + 1) % 3
                if (activeAnim == null && showOverlay) {
                    rtmpCamera?.let { cam -> applyOverlayToCamera(cam) }
                }
            }
        }
    }

    private fun applyOverlayToCamera(cam: RtmpCamera2) {
        runCatching {
            val filter = overlayFilter ?: ImageObjectFilterRender().also {
                overlayFilter = it
                cam.glInterface.setFilter(it)
            }
            val matchBug = lastMatchScorebug
            if (showOverlay && matchBug != null) {
                if (_streamOrientation.value == StreamOrientation.HORIZONTAL) {
                    filter.setImage(buildHorizontalMatchScorebugBitmap(matchBug, activeAnim, statsCarouselIndex))
                    filter.setScale(98f, 28f)
                    filter.setPosition(TranslateTo.BOTTOM)
                } else {
                    filter.setImage(buildMatchScorebugBitmap(matchBug, activeAnim, statsCarouselIndex))
                    filter.setScale(98f, 44f)
                    filter.setPosition(TranslateTo.BOTTOM)
                }
            } else {
                val bmp = if (showOverlay && lastOverlayLines.isNotEmpty()) {
                    buildBroadcastOverlayBitmap(lastOverlayLines)
                } else {
                    Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                }
                filter.setImage(bmp)
                filter.setScale(92f, 17f)
                filter.setPosition(TranslateTo.BOTTOM)
            }
        }
    }

    private fun buildHorizontalMatchScorebugBitmap(
        s: MatchScorebugSnapshot,
        anim: BroadcastAnimState? = null,
        carouselIdx: Int = 0
    ): Bitmap {
        val w = 1280
        val h = 320
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val boldItalic = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)

        // 1. Optional Animated Pop-up Banner at Top (y = 4..86)
        if (anim != null) {
            val elapsed = (System.currentTimeMillis() - anim.startTimeMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / anim.durationMs.toFloat()).coerceIn(0f, 1f)
            val alphaFactor = when {
                progress < 0.14f -> (progress / 0.14f)
                progress > 0.84f -> ((1f - progress) / 0.16f)
                else -> 1f
            }.coerceIn(0f, 1f)
            val slideY = when {
                progress < 0.14f -> (1f - progress / 0.14f) * 20f
                progress > 0.84f -> ((progress - 0.84f) / 0.16f) * 16f
                else -> 0f
            }
            val (bgRgb, accentRgb) = when (anim.kind) {
                BroadcastAnimKind.FOUR -> Triple(15, 36, 92) to Triple(56, 189, 248)
                BroadcastAnimKind.SIX -> Triple(76, 29, 8) to Triple(250, 204, 21)
                BroadcastAnimKind.WICKET -> Triple(88, 12, 24) to Triple(248, 113, 113)
                BroadcastAnimKind.FIFTY -> Triple(14, 58, 42) to Triple(74, 222, 128)
                BroadcastAnimKind.HUNDRED -> Triple(68, 44, 6) to Triple(253, 224, 71)
                BroadcastAnimKind.TARGET_CHASE -> Triple(15, 48, 66) to Triple(45, 212, 191)
                BroadcastAnimKind.VICTORY -> Triple(12, 54, 34) to Triple(250, 204, 21)
            }
            val bAlpha = (alphaFactor * 245).toInt().coerceIn(0, 255)
            val bRect = RectF(180f, 4f + slideY, w - 180f, 84f + slideY)
            canvas.drawRoundRect(bRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(bAlpha, bgRgb.first, bgRgb.second, bgRgb.third)
            })
            canvas.drawRoundRect(bRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(bAlpha, accentRgb.first, accentRgb.second, accentRgb.third)
                style = Paint.Style.STROKE
                strokeWidth = 3f
            })
            canvas.drawText(anim.title, w / 2f, 40f + slideY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(bAlpha, accentRgb.first, accentRgb.second, accentRgb.third)
                textSize = 28f
                typeface = bold
                textAlign = Paint.Align.CENTER
            })
            canvas.drawText(anim.subtitle, w / 2f, 70f + slideY, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(bAlpha, 255, 255, 255)
                textSize = 18f
                typeface = bold
                textAlign = Paint.Align.CENTER
            })
        }

        // 2. 5-Second Key Stats Carousel Strip (y = 92..124)
        val (badgeTxt, badgeCol, statTxt) = when (carouselIdx % 3) {
            0 -> Triple("🏏 TOP BATTER", android.graphics.Color.rgb(37, 99, 235), "HIGHEST RUNS: ${s.topBatterStat.ifBlank { "${s.strikerName.uppercase()} • ${s.strikerRuns} (${s.strikerBalls}B)" }}")
            1 -> Triple("🎯 TOP BOWLER", android.graphics.Color.rgb(190, 18, 60), "HIGHEST WICKETS: ${s.topBowlerStat.ifBlank { "${s.bowlerName.uppercase()} • ${s.bowlerFigures}" }}")
            else -> if (s.currentInnings == 2) {
                Triple("🔥 CHASE", android.graphics.Color.rgb(217, 119, 6), "TARGET ${s.targetRuns} • NEED ${s.needRuns} IN ${s.ballsRemaining}B • RRR ${s.rrr}")
            } else {
                Triple("📊 LIVE STATS", android.graphics.Color.rgb(22, 163, 74), "${s.matchTagLabel.uppercase()} • ${s.battingTeamShort} ${s.runs}/${s.wickets} (${s.oversStr}/${s.totalOvers}) • CRR ${s.crr}")
            }
        }
        canvas.drawRoundRect(RectF(140f, 92f, w - 140f, 122f), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(228, 12, 22, 46)
        })
        canvas.drawRoundRect(RectF(146f, 95f, 310f, 119f), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeCol })
        canvas.drawText(badgeTxt, 228f, 112f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; textSize = 14f; typeface = bold; textAlign = Paint.Align.CENTER
        })
        canvas.drawText(statTxt.take(78), 324f, 113f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21); textSize = 15f; typeface = bold
        })

        // 3. CricHeroes-Style Horizontal Scorebug (y = 132..308)
        // Top Row: Striker Wing | Center Score Pod | Non-Striker Wing
        val wingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(245, 166, 35) }
        val darkWingText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(17, 24, 39); textSize = 24f; typeface = bold }
        val darkWingScore = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(17, 24, 39); textSize = 24f; typeface = bold; textAlign = Paint.Align.RIGHT }

        // Left Striker Wing
        canvas.drawRoundRect(RectF(16f, 134f, 430f, 192f), 10f, 10f, wingPaint)
        canvas.drawText("▸ ${s.strikerName.uppercase().take(15)}", 30f, 172f, darkWingText)
        canvas.drawText("${s.strikerRuns} (${s.strikerBalls})*", 416f, 172f, darkWingScore)

        // Right Non-Striker Wing
        canvas.drawRoundRect(RectF(850f, 134f, w - 16f, 192f), 10f, 10f, wingPaint)
        if (s.nonStrikerName.startsWith("NO NON-STRIKER")) {
            canvas.drawText("⚡ SOLO (LAST MAN)", 866f, 172f, darkWingText)
        } else if (s.nonStrikerName.isNotBlank()) {
            canvas.drawText(s.nonStrikerName.uppercase().take(15), 866f, 172f, darkWingText)
            canvas.drawText("${s.nonStrikerRuns} (${s.nonStrikerBalls})", w - 30f, 172f, darkWingScore)
        }

        // Center Score Pod (White pill flanked by Team Short badges)
        canvas.drawRoundRect(RectF(424f, 134f, 856f, 206f), 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(234, 88, 12)
        })
        canvas.drawText(s.battingTeamShort.uppercase().take(4), 454f, 178f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; textSize = 22f; typeface = bold; textAlign = Paint.Align.CENTER
        })
        canvas.drawText(s.bowlingTeamShort.uppercase().take(4), 826f, 178f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; textSize = 22f; typeface = bold; textAlign = Paint.Align.CENTER
        })
        canvas.drawRoundRect(RectF(486f, 138f, 794f, 200f), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
        })
        canvas.drawText("${s.runs}-${s.wickets} / ${s.oversStr} (${s.totalOvers})", 640f, 180f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(15, 23, 42); textSize = 30f; typeface = bold; textAlign = Paint.Align.CENTER
        })

        // Bottom Strip (y = 206..268): This Over | CRR/Target Pod | Bowler
        canvas.drawRoundRect(RectF(16f, 206f, w - 16f, 270f), 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(242, 241, 245, 249)
        })
        canvas.drawRoundRect(RectF(16f, 270f, w - 16f, 286f), 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(234, 88, 12)
        })

        // Left: This Over + 6 balls
        canvas.drawText("This Over", 30f, 246f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(30, 41, 59); textSize = 21f; typeface = bold
        })
        val ballsToDraw = s.thisOverBalls.takeLast(6)
        for (i in 0 until 6) {
            val cx = 166f + i * 44f
            val cy = 238f
            val b = ballsToDraw.getOrNull(i)
            val fillCol = when (b?.kind) {
                "WICKET" -> android.graphics.Color.rgb(220, 38, 38)
                "FOUR" -> android.graphics.Color.rgb(37, 99, 235)
                "SIX" -> android.graphics.Color.rgb(217, 119, 6)
                "EXTRA" -> android.graphics.Color.rgb(147, 51, 234)
                "RUN" -> android.graphics.Color.rgb(51, 65, 85)
                "DOT" -> android.graphics.Color.rgb(100, 116, 139)
                else -> android.graphics.Color.rgb(203, 213, 225)
            }
            canvas.drawCircle(cx, cy, 17f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillCol })
            canvas.drawText(b?.label ?: "", cx, cy + 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE; textSize = 15f; typeface = bold; textAlign = Paint.Align.CENTER
            })
        }

        // Center CRR / Target Pod
        canvas.drawRoundRect(RectF(460f, 208f, 820f, 266f), 10f, 10f, wingPaint)
        val centerInfo = if (s.currentInnings == 2) {
            "TARGET ${s.targetRuns} • NEED ${s.needRuns} • RRR ${s.rrr}"
        } else {
            "CRR: ${s.crr}  •  ${s.matchTagLabel.uppercase()}"
        }
        canvas.drawText(centerInfo.take(36), 640f, 245f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(17, 24, 39); textSize = 19f; typeface = bold; textAlign = Paint.Align.CENTER
        })

        // Right: Bowler + Figures
        canvas.drawText(s.bowlerName.uppercase().take(18), 850f, 246f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(15, 23, 42); textSize = 22f; typeface = boldItalic
        })
        canvas.drawText("${s.bowlerFigures} (${s.bowlerEcon})", w - 30f, 246f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(15, 23, 42); textSize = 21f; typeface = bold; textAlign = Paint.Align.RIGHT
        })

        return bmp
    }

    private fun buildMatchScorebugBitmap(
        s: MatchScorebugSnapshot,
        anim: BroadcastAnimState? = null,
        carouselIdx: Int = 0
    ): Bitmap {
        val w = 1280
        val h = 500
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val boldItalic = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)

        // ---------------- ANIMATED POP-UP BANNER (4, 6, WICKET, 50, 100, 2ND INNINGS TARGET) ----------------
        if (anim != null) {
            val elapsed = (System.currentTimeMillis() - anim.startTimeMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / anim.durationMs.toFloat()).coerceIn(0f, 1f)
            val alphaFactor = when {
                progress < 0.14f -> (progress / 0.14f)
                progress > 0.84f -> ((1f - progress) / 0.16f)
                else -> 1f
            }.coerceIn(0f, 1f)
            val slideY = when {
                progress < 0.14f -> (1f - progress / 0.14f) * 32f
                progress > 0.84f -> ((progress - 0.84f) / 0.16f) * 24f
                else -> 0f
            }
            val pulse = 0.5f + 0.5f * kotlin.math.sin(elapsed / 120.0).toFloat()

            val (bgRgb, accentRgb) = when (anim.kind) {
                BroadcastAnimKind.FOUR -> Triple(15, 36, 92) to Triple(56, 189, 248)
                BroadcastAnimKind.SIX -> Triple(76, 29, 8) to Triple(250, 204, 21)
                BroadcastAnimKind.WICKET -> Triple(88, 12, 24) to Triple(248, 113, 113)
                BroadcastAnimKind.FIFTY -> Triple(14, 58, 42) to Triple(74, 222, 128)
                BroadcastAnimKind.HUNDRED -> Triple(68, 44, 6) to Triple(253, 224, 71)
                BroadcastAnimKind.TARGET_CHASE -> Triple(15, 48, 66) to Triple(45, 212, 191)
                BroadcastAnimKind.VICTORY -> Triple(12, 54, 34) to Triple(250, 204, 21)
            }
            val bannerAlpha = (alphaFactor * 245).toInt().coerceIn(0, 255)
            val bannerRect = RectF(100f, 10f + slideY, w - 100f, 112f + slideY)
            val bannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(bannerAlpha, bgRgb.first, bgRgb.second, bgRgb.third)
            }
            val borderAlpha = (alphaFactor * (180 + (75 * pulse).toInt())).toInt().coerceIn(0, 255)
            val bannerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(borderAlpha, accentRgb.first, accentRgb.second, accentRgb.third)
                style = Paint.Style.STROKE
                strokeWidth = 4f + 2f * pulse
            }
            canvas.drawRoundRect(bannerRect, 20f, 20f, bannerBg)
            canvas.drawRoundRect(bannerRect, 20f, 20f, bannerBorder)

            val animTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb((alphaFactor * 255).toInt(), accentRgb.first, accentRgb.second, accentRgb.third)
                textSize = 38f
                typeface = bold
                textAlign = Paint.Align.CENTER
            }
            val animSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb((alphaFactor * 255).toInt(), 255, 255, 255)
                textSize = 22f
                typeface = bold
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(anim.title, w / 2f, 56f + slideY, animTitlePaint)
            canvas.drawText(anim.subtitle, w / 2f, 92f + slideY, animSubPaint)
            if (anim.kind == BroadcastAnimKind.VICTORY || anim.kind == BroadcastAnimKind.HUNDRED || anim.kind == BroadcastAnimKind.FIFTY) {
                val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb((alphaFactor * 220).toInt(), 250, 204, 21)
                }
                val offset = (pulse * 14f)
                canvas.drawCircle(140f + offset, 36f + slideY, 6f, sparkPaint)
                canvas.drawCircle(w - 140f - offset, 36f + slideY, 6f, sparkPaint)
                canvas.drawCircle(165f - offset, 82f + slideY, 4f, sparkPaint)
                canvas.drawCircle(w - 165f + offset, 82f + slideY, 4f, sparkPaint)
            }
        }

        // ---------------- 5-SECOND KEY STATS CAROUSEL STRIP ----------------
        val tickerRect = RectF(24f, 122f, w - 24f, 156f)
        val tickerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(235, 12, 22, 46)
        }
        val tickerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(245, 158, 11)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(tickerRect, 10f, 10f, tickerBg)
        canvas.drawRoundRect(tickerRect, 10f, 10f, tickerBorder)

        val (badgeTxt, badgeCol, statTxt) = when (carouselIdx % 3) {
            0 -> Triple(
                "🏏 TOP BATTER",
                android.graphics.Color.rgb(37, 99, 235),
                "HIGHEST RUNS: ${s.topBatterStat.ifBlank { "${s.strikerName.uppercase()} • ${s.strikerRuns} (${s.strikerBalls}B)" }}"
            )
            1 -> Triple(
                "🎯 TOP BOWLER",
                android.graphics.Color.rgb(190, 18, 60),
                "HIGHEST WICKETS: ${s.topBowlerStat.ifBlank { "${s.bowlerName.uppercase()} • ${s.bowlerFigures}" }}"
            )
            else -> if (s.currentInnings == 2) {
                Triple(
                    "🔥 CHASE",
                    android.graphics.Color.rgb(217, 119, 6),
                    "TARGET ${s.targetRuns}  •  NEED ${s.needRuns} IN ${s.ballsRemaining}B  •  RRR ${s.rrr}  •  CRR ${s.crr}"
                )
            } else {
                Triple(
                    "📊 LIVE STATS",
                    android.graphics.Color.rgb(22, 163, 74),
                    "${s.matchTagLabel.uppercase()}  •  ${s.battingTeamShort} ${s.runs}/${s.wickets} (${s.oversStr}/${s.totalOvers})  •  CRR ${s.crr}"
                )
            }
        }
        val tickerBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeCol }
        canvas.drawRoundRect(RectF(30f, 126f, 210f, 152f), 7f, 7f, tickerBadgePaint)
        val tickerBadgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 15f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(badgeTxt, 120f, 144f, tickerBadgeTextPaint)

        val tickerStatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 17f
            typeface = bold
        }
        canvas.drawText(statTxt.take(86), 226f, 145f, tickerStatPaint)

        // ---------------- SCOREBUG (TRANSLATED DOWN BY 160px) ----------------
        canvas.save()
        canvas.translate(0f, 160f)
        val scorebugH = 340

        // Outer broadcast container (dark maroon/charcoal)
        val outerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(242, 22, 12, 18)
        }
        val outerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(75, 42, 54)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(6f, 6f, w - 6f, scorebugH - 6f), 16f, 16f, outerBg)
        canvas.drawRoundRect(RectF(6f, 6f, w - 6f, scorebugH - 6f), 16f, 16f, outerBorder)

        // ---------------- ROW 1: BATSMEN (LEFT) + SCORE/TARGET (RIGHT) ----------------
        val row1Divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(80, 45, 58)
            strokeWidth = 2f
        }
        canvas.drawLine(14f, 134f, w - 14f, 134f, row1Divider)
        canvas.drawLine(630f, 12f, 630f, 134f, row1Divider)

        // Batting team pill
        val batPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(29, 78, 216)
        }
        canvas.drawRoundRect(RectF(20f, 16f, 220f, 44f), 6f, 6f, batPillPaint)
        val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 18f
            typeface = bold
        }
        canvas.drawText(s.battingTeamName.uppercase().take(16), 30f, 37f, pillText)

        val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(203, 213, 225)
            textSize = 16f
            typeface = bold
        }
        canvas.drawText("BATTING  •  ${s.ballsRemaining} BALLS LEFT", 232f, 36f, subHeaderPaint)

        // Striker & Non-Striker
        val strikerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 28f
            typeface = bold
        }
        val nonStrikerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(203, 213, 225)
            textSize = 24f
            typeface = bold
        }
        val batScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 25f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("▸ ${s.strikerName.uppercase().take(18)}", 24f, 80f, strikerPaint)
        canvas.drawText("${s.strikerRuns} (${s.strikerBalls})", 612f, 80f, batScorePaint)
        if (s.nonStrikerName.startsWith("NO NON-STRIKER")) {
            canvas.drawText("  ⚡ SOLO BATTING (LAST MAN)", 24f, 118f, nonStrikerPaint)
        } else if (s.nonStrikerName.isNotBlank()) {
            canvas.drawText("  ${s.nonStrikerName.uppercase().take(18)}", 24f, 118f, nonStrikerPaint)
            canvas.drawText("${s.nonStrikerRuns} (${s.nonStrikerBalls})", 612f, 118f, batScorePaint)
        }

        // Right header strip: Team A vs Team B
        val bowlPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(190, 18, 60)
        }
        canvas.drawRoundRect(RectF(646f, 16f, 830f, 44f), 6f, 6f, batPillPaint)
        canvas.drawText("${s.battingTeamShort} ${s.runs}/${s.wickets}", 656f, 37f, pillText)

        val vsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 15f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("VS", 856f, 36f, vsPaint)

        canvas.drawRoundRect(RectF(882f, 16f, 1260f, 44f), 6f, 6f, bowlPillPaint)
        val rightPillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 17f
            typeface = bold
        }
        canvas.drawText("${s.bowlingTeamName.uppercase().take(16)}  ${s.firstInningsSummary}", 894f, 37f, rightPillText)

        // Big Score (22/0)
        val bigScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 54f
            typeface = bold
        }
        canvas.drawText("${s.runs}/${s.wickets}", 648f, 102f, bigScorePaint)

        // Target / CRR info on far right
        val targetLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(248, 113, 113)
            textSize = 16f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        val targetBigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 30f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        val ovRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(203, 213, 225)
            textSize = 18f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        if (s.currentInnings == 2) {
            canvas.drawText("TARGET ${s.targetRuns} RUNS", 1256f, 68f, targetLabelPaint)
            canvas.drawText("NEED ${s.needRuns} IN ${s.ballsRemaining}B", 1256f, 100f, targetBigPaint)
        } else {
            canvas.drawText("1ST INNINGS • CRR ${s.crr}", 1256f, 68f, targetLabelPaint)
            canvas.drawText("OV ${s.oversStr}/${s.totalOvers}.0", 1256f, 102f, targetBigPaint)
        }
        canvas.drawText("OVERS: ${s.oversStr}/${s.totalOvers}.0  •  CRR: ${s.crr}", 1256f, 126f, ovRightPaint)

        // ---------------- ROW 2: ONGOING OVER & 6 NUMBERED BALL CIRCLES ----------------
        val overHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 20f
            typeface = bold
        }
        canvas.drawText("OVER ${s.overNumberDisplay}", 24f, 162f, overHeaderPaint)
        canvas.drawText("${s.runs}/${s.wickets} SCORE", 280f, 162f, subHeaderPaint)
        canvas.drawText("${s.oversStr} OVERS", 560f, 162f, subHeaderPaint)
        canvas.drawText("${s.ballsRemaining} BALLS REM", 820f, 162f, subHeaderPaint)

        canvas.drawRoundRect(RectF(1080f, 140f, 1260f, 168f), 6f, 6f, bowlPillPaint)
        canvas.drawText(s.bowlingTeamShort.uppercase().take(12), 1094f, 160f, pillText)

        val circleRadius = 28f
        val startX = 210f
        val gap = 170f
        val cy = 212f
        val circleNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 18f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        val ballTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 24f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        val ballsToDraw = s.thisOverBalls.takeLast(6)
        for (i in 0 until 6) {
            val cx = startX + i * gap
            val b = ballsToDraw.getOrNull(i)
            val fillCol = when (b?.kind) {
                "WICKET" -> android.graphics.Color.rgb(220, 38, 38)
                "FOUR" -> android.graphics.Color.rgb(37, 99, 235)
                "SIX" -> android.graphics.Color.rgb(217, 119, 6)
                "EXTRA" -> android.graphics.Color.rgb(147, 51, 234)
                "RUN" -> android.graphics.Color.rgb(100, 116, 139)
                "DOT" -> android.graphics.Color.rgb(51, 65, 85)
                else -> android.graphics.Color.rgb(30, 41, 59)
            }
            val cPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillCol }
            val cBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(148, 163, 184)
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }
            canvas.drawCircle(cx, cy, circleRadius, cPaint)
            canvas.drawCircle(cx, cy, circleRadius, cBorder)
            canvas.drawText(b?.label ?: "", cx, cy + 8f, ballTextPaint)
            canvas.drawText("${i + 1}", cx, cy + 50f, circleNumPaint)
        }

        // ---------------- ROW 3: BOWLER FIGURES, ECON & BOWLER NAME ----------------
        canvas.drawLine(14f, 272f, w - 14f, 272f, row1Divider)
        val figLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 15f
            typeface = bold
        }
        val figValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            typeface = bold
        }
        canvas.drawText("FIGURES", 28f, 294f, figLabelPaint)
        canvas.drawText(s.bowlerFigures, 28f, 324f, figValPaint)

        canvas.drawText("ECON", 180f, 294f, figLabelPaint)
        canvas.drawText(s.bowlerEcon, 180f, 324f, figValPaint)

        val tagBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(245, 158, 11)
        }
        val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 15f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        canvas.drawRoundRect(RectF(420f, 280f, 860f, 324f), 10f, 10f, tagBg)
        canvas.drawText(s.matchTagLabel.uppercase().take(24), 640f, 308f, tagText)

        val bowlerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 16f
            typeface = bold
            textAlign = Paint.Align.RIGHT
        }
        val bowlerNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 32f
            typeface = boldItalic
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("BOWLER", 1252f, 294f, bowlerLabelPaint)
        canvas.drawText(s.bowlerName.uppercase().take(22), 1252f, 326f, bowlerNamePaint)

        canvas.restore()
        return bmp
    }

    private fun buildBroadcastOverlayBitmap(lines: List<String>): Bitmap {
        val width = 1080
        val height = 190
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (lines.isEmpty()) return bmp

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(232, 15, 23, 42)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(245, 158, 11)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val rect = RectF(6f, 6f, width - 6f, height - 6f)
        canvas.drawRoundRect(rect, 22f, 22f, bgPaint)
        canvas.drawRoundRect(rect, 22f, 22f, borderPaint)

        val liveBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(220, 38, 38)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(24f, 22f, 128f, 68f), 12f, 12f, liveBg)

        val liveText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("LIVE", 76f, 54f, liveText)

        val line1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val line2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(250, 204, 21)
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val line3Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(148, 163, 184)
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        canvas.drawText(lines.getOrNull(0).orEmpty().take(58), 148f, 58f, line1Paint)
        if (lines.size > 1) {
            canvas.drawText(lines[1].take(72), 28f, 114f, line2Paint)
        }
        if (lines.size > 2) {
            canvas.drawText(lines[2].take(80), 28f, 158f, line3Paint)
        }
        return bmp
    }
}
