package com.dwixlabs.remotecontroller.core.webrtc

import android.content.Context
import android.media.AudioManager
import com.dwixlabs.remotecontroller.BuildConfig
import com.dwixlabs.remotecontroller.core.network.protocol.IceServerDto
import com.dwixlabs.remotecontroller.core.network.protocol.RelayProtocol
import com.dwixlabs.remotecontroller.domain.model.WebRtcStatsSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DwixWebRtcClient @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    interface Listener {
        fun onLocalSdpCreated(type: SessionDescription.Type, sdp: String)
        fun onLocalIceCandidate(candidate: IceCandidate)
        fun onIceConnectionStateChanged(state: PeerConnection.IceConnectionState)
        fun onRemoteVideoTrackChanged(available: Boolean)
        fun onRemoteAudioTrackChanged(available: Boolean)
        fun onError(message: String)
    }

    private var eglBase: EglBase? = null
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null
    private var attachedRenderer: SurfaceViewRenderer? = null
    private val audioManager: AudioManager? by lazy { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    private var previousAudioMode: Int? = null
    private var previousSpeakerphoneOn: Boolean? = null
    private var listener: Listener? = null

    // Setiap PeerConnection punya "generasi". Callback dari PeerConnection lama (mis. CLOSED setelah close())
    // diabaikan supaya tidak menghapus/menutup sesi baru atau memicu cleanup berulang.
    @Volatile private var generation = 0
    // close()/dispose() TIDAK boleh dijalankan di thread callback WebRTC sendiri (native crash), jadi dipindah ke sini.
    private val releaseExecutor = Executors.newSingleThreadExecutor()
    private var previousBytesReceived: Long = 0L
    private var previousStatsTimestampMs: Long = 0L

    val eglContext: EglBase.Context
        get() = getOrCreateEglBase().eglBaseContext

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun startPeerConnection(iceServersDto: List<IceServerDto>) {
        releasePeerConnection()
        val myGeneration = ++generation
        enableLiveAudioPlaybackRouting()
        val factory = getOrCreateFactory()
        val rtcIceServers = if (iceServersDto.isEmpty()) {
            buildList {
                add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
                add(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())
                if (BuildConfig.TURN_URL.isNotBlank()) {
                    add(
                        PeerConnection.IceServer.builder(RelayProtocol.normalizeIceUrl(BuildConfig.TURN_URL)).apply {
                            if (BuildConfig.TURN_USERNAME.isNotBlank()) setUsername(BuildConfig.TURN_USERNAME)
                            if (BuildConfig.TURN_CREDENTIAL.isNotBlank()) setPassword(BuildConfig.TURN_CREDENTIAL)
                        }.createIceServer(),
                    )
                }
            }
        } else {
            iceServersDto.map { dto ->
                PeerConnection.IceServer.builder(dto.urls.map { RelayProtocol.normalizeIceUrl(it) }).apply {
                    if (!dto.username.isNullOrBlank()) setUsername(dto.username)
                    if (!dto.credential.isNullOrBlank()) setPassword(dto.credential)
                }.createIceServer()
            }
        }

        val config = PeerConnection.RTCConfiguration(rtcIceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = factory.createPeerConnection(
            config,
            object : PeerConnection.Observer {
                override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                    if (myGeneration != generation) return
                    if (newState != null) {
                        listener?.onIceConnectionStateChanged(newState)
                    }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (myGeneration != generation) return
                    if (candidate != null) {
                        listener?.onLocalIceCandidate(candidate)
                    }
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                override fun onAddStream(stream: MediaStream?) = Unit
                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(channel: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit

                override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                    if (myGeneration != generation) return
                    when (val track = receiver?.track()) {
                        is VideoTrack -> {
                            remoteVideoTrack = track
                            attachedRenderer?.let { renderer -> track.addSink(renderer) }
                            listener?.onRemoteVideoTrackChanged(true)
                        }
                        is AudioTrack -> {
                            remoteAudioTrack = track
                            track.setEnabled(true)
                            listener?.onRemoteAudioTrackChanged(true)
                        }
                        else -> Unit
                    }
                }
            },
        )
    }

    fun applyRemoteOfferAndCreateAnswer(sdp: String) {
        val pc = peerConnection ?: return
        val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, sdp)
        pc.setRemoteDescription(
            simpleSdpObserver(
                onSetSuccess = {
                    val constraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    }
                    pc.createAnswer(
                        simpleSdpObserver(
                            onCreateSuccess = { answer ->
                                pc.setLocalDescription(
                                    simpleSdpObserver(
                                        onSetSuccess = {
                                            listener?.onLocalSdpCreated(answer.type, answer.description)
                                        },
                                        onFailure = { err -> listener?.onError(err) },
                                    ),
                                    answer,
                                )
                            },
                            onFailure = { err -> listener?.onError(err) },
                        ),
                        constraints,
                    )
                },
                onFailure = { err -> listener?.onError(err) },
            ),
            remoteOffer,
        )
    }

    fun applyRemoteAnswer(sdp: String) {
        val pc = peerConnection ?: return
        val remoteAnswer = SessionDescription(SessionDescription.Type.ANSWER, sdp)
        pc.setRemoteDescription(
            simpleSdpObserver(
                onFailure = { err -> listener?.onError(err) },
            ),
            remoteAnswer,
        )
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun attachRenderer(renderer: SurfaceViewRenderer) {
        attachedRenderer = renderer
        remoteVideoTrack?.addSink(renderer)
    }

    fun detachRenderer(renderer: SurfaceViewRenderer) {
        remoteVideoTrack?.removeSink(renderer)
        if (attachedRenderer == renderer) {
            attachedRenderer = null
        }
    }

    fun collectStats(onStats: (WebRtcStatsSnapshot) -> Unit) {
        val pc = peerConnection ?: return
        pc.getStats { report ->
            var bytesReceived = 0L
            var fps = 0
            var packetsLost = 0L
            var packetsReceived = 0L
            var width = 0
            var height = 0
            var rttMs = 0

            report.statsMap.values.forEach { stats ->
                when (stats.type) {
                    "inbound-rtp" -> {
                        val kind = stats.members["kind"] as? String ?: stats.members["mediaType"] as? String
                        if (kind == "video") {
                            bytesReceived = (stats.members["bytesReceived"] as? Number)?.toLong() ?: 0L
                            fps = (stats.members["framesPerSecond"] as? Number)?.toInt() ?: 0
                            packetsLost = (stats.members["packetsLost"] as? Number)?.toLong() ?: 0L
                            packetsReceived = (stats.members["packetsReceived"] as? Number)?.toLong() ?: 0L
                            width = (stats.members["frameWidth"] as? Number)?.toInt() ?: 0
                            height = (stats.members["frameHeight"] as? Number)?.toInt() ?: 0
                        } else if (kind == "audio" && remoteVideoTrack == null) {
                            // Sesi audio-only (live mic): tidak ada dimensi/fps, tapi tetap tampilkan bitrate & packet loss.
                            bytesReceived = (stats.members["bytesReceived"] as? Number)?.toLong() ?: 0L
                            packetsLost = (stats.members["packetsLost"] as? Number)?.toLong() ?: 0L
                            packetsReceived = (stats.members["packetsReceived"] as? Number)?.toLong() ?: 0L
                        }
                    }
                    "candidate-pair" -> {
                        val nominated = stats.members["nominated"] as? Boolean ?: false
                        if (nominated) {
                            val rttSec = (stats.members["currentRoundTripTime"] as? Number)?.toDouble() ?: 0.0
                            rttMs = (rttSec * 1000.0).toInt()
                        }
                    }
                }
            }

            val now = System.currentTimeMillis()
            val bitrateKbps = if (previousStatsTimestampMs > 0 && now > previousStatsTimestampMs && bytesReceived >= previousBytesReceived) {
                val deltaBytes = bytesReceived - previousBytesReceived
                val deltaSec = (now - previousStatsTimestampMs) / 1000.0
                ((deltaBytes * 8.0) / deltaSec / 1000.0).toInt()
            } else {
                0
            }
            previousBytesReceived = bytesReceived
            previousStatsTimestampMs = now

            val totalPackets = packetsReceived + packetsLost
            val lossPct = if (totalPackets > 0) (packetsLost * 100f) / totalPackets else 0f
            val quality = when {
                rttMs == 0 && bitrateKbps == 0 -> "Measuring"
                rttMs < 120 && lossPct < 2f -> "Excellent"
                rttMs < 250 && lossPct < 5f -> "Good"
                else -> "Degraded"
            }

            onStats(
                WebRtcStatsSnapshot(
                    bitrateKbps = bitrateKbps,
                    fps = fps,
                    rttMs = rttMs,
                    packetLossPercent = lossPct,
                    resolution = when {
                        width > 0 && height > 0 -> "${width}x${height}"
                        remoteVideoTrack == null && remoteAudioTrack != null -> "Audio only"
                        else -> "Negotiating"
                    },
                    connectionQuality = quality,
                ),
            )
        }
    }

    /** Mute/unmute pemutaran audio live di speaker HP Controller. Tidak memengaruhi mic di sisi DWIX Camera. */
    fun setRemoteAudioMuted(muted: Boolean) {
        remoteAudioTrack?.setEnabled(!muted)
    }

    fun releasePeerConnection() {
        generation++ // mulai sekarang semua callback dari PeerConnection ini diabaikan
        val pc = peerConnection
        peerConnection = null
        attachedRenderer?.let { renderer -> runCatching { remoteVideoTrack?.removeSink(renderer) } }
        remoteVideoTrack = null
        remoteAudioTrack = null
        previousBytesReceived = 0L
        previousStatsTimestampMs = 0L
        restoreAudioPlaybackRouting()
        if (pc != null) {
            releaseExecutor.execute {
                runCatching { pc.close() }
                runCatching { pc.dispose() }
            }
        }
    }

    /** Live audio dari baby monitor harus terdengar jelas lewat speaker, bukan earpiece seperti panggilan telepon biasa. */
    private fun enableLiveAudioPlaybackRouting() {
        val manager = audioManager ?: return
        if (previousAudioMode == null) previousAudioMode = manager.mode
        if (previousSpeakerphoneOn == null) previousSpeakerphoneOn = manager.isSpeakerphoneOn
        manager.mode = AudioManager.MODE_NORMAL
        manager.isSpeakerphoneOn = true
    }

    private fun restoreAudioPlaybackRouting() {
        val manager = audioManager ?: return
        previousAudioMode?.let { manager.mode = it }
        previousSpeakerphoneOn?.let { manager.isSpeakerphoneOn = it }
        previousAudioMode = null
        previousSpeakerphoneOn = null
    }

    private fun getOrCreateEglBase(): EglBase {
        return eglBase ?: EglBase.create().also { eglBase = it }
    }

    private fun getOrCreateFactory(): PeerConnectionFactory {
        peerConnectionFactory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context)
                .createInitializationOptions(),
        )
        val egl = getOrCreateEglBase()
        return PeerConnectionFactory.builder()
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .createPeerConnectionFactory()
            .also { peerConnectionFactory = it }
    }

    private fun simpleSdpObserver(
        onCreateSuccess: ((SessionDescription) -> Unit)? = null,
        onSetSuccess: (() -> Unit)? = null,
        onFailure: ((String) -> Unit)? = null,
    ) = object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {
            if (desc != null) onCreateSuccess?.invoke(desc)
        }

        override fun onSetSuccess() {
            onSetSuccess?.invoke()
        }

        override fun onCreateFailure(error: String?) {
            onFailure?.invoke(error ?: "SDP creation failed")
        }

        override fun onSetFailure(error: String?) {
            onFailure?.invoke(error ?: "SDP application failed")
        }
    }
}
