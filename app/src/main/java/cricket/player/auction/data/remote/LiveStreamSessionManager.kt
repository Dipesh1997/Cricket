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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AuctionSoldSummary(
    val playerName: String,
    val teamShortCode: String,
    val soldPriceText: String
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

    private var rtmpCamera: RtmpCamera2? = null
    private var auctionStream: GenericStream? = null
    private var auctionGraphicFilter: ImageObjectFilterRender? = null
    private var monitorJob: Job? = null
    private var overlayFilter: ImageObjectFilterRender? = null
    private var lastOverlayLines: List<String> = emptyList()
    private var showOverlay: Boolean = true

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

    fun attachOpenGlView(openGlView: OpenGlView, context: Context) {
        val existing = rtmpCamera
        if (existing != null) {
            runCatching {
                existing.replaceView(openGlView)
                if (!existing.isOnPreview) {
                    existing.startPreview(
                        if (_useFrontCamera.value) CameraHelper.Facing.FRONT else CameraHelper.Facing.BACK,
                        1280,
                        720
                    )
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
                cam.startPreview(
                    if (_useFrontCamera.value) CameraHelper.Facing.FRONT else CameraHelper.Facing.BACK,
                    1280,
                    720
                )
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
                val rotation = runCatching { CameraHelper.getCameraOrientation(context) }.getOrDefault(0)
                val videoOk = cam.prepareVideo(1280, 720, 30, 2500 * 1000, rotation) ||
                    cam.prepareVideo(640, 480, 30, 1200 * 1000, rotation)
                if (!videoOk) {
                    _errorMessage.value = "Could not initialize camera video encoder for RTMP stream."
                    return false
                }
                val base = res.ingestionAddress.trimEnd('/')
                cam.startStream("$base/${res.streamKey}")
            }
            _activeBroadcast.value = res
            _isRtmpStreaming.value = true
            _streamStatusText.value = "Connecting RTMP to YouTube..."
            applyOverlayToCamera(cam)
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

    fun stopStreamAndRelease(stopPreviewIfIdle: Boolean = false) {
        monitorJob?.cancel()
        monitorJob = null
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
            val audioSource = if (hasAudioPermission) MicrophoneSource() else NoAudioSource()
            val stream = GenericStream(context.applicationContext, connectChecker, bmpSource, audioSource)

            val videoOk = stream.prepareVideo(1280, 720, 2500 * 1000) ||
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

    private fun applyOverlayToCamera(cam: RtmpCamera2) {
        runCatching {
            val filter = overlayFilter ?: ImageObjectFilterRender().also {
                overlayFilter = it
                cam.glInterface.setFilter(it)
            }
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
