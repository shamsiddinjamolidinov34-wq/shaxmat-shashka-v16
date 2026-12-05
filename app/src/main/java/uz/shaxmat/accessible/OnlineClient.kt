package uz.shaxmat.accessible

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random

data class TimeConfig(
    val clockEnabled: Boolean,
    val initialSeconds: Int,
    val incrementEnabled: Boolean,
    val incrementSeconds: Int,
    val incrementStartMove: Int
)

class OnlineClient(
    private val onConnectionChanged: (Boolean, String?) -> Unit,
    private val onRoomCreated: (roomId: String) -> Unit,
    private val onGameStart: (roomId: String, color: Char, timeConfig: TimeConfig?) -> Unit,
    private val onOpponentMove: (fromR: Int, fromC: Int, toR: Int, toC: Int, promotion: Char?) -> Unit,
    private val onOpponentResigned: () -> Unit,
    private val onOpponentDisconnected: () -> Unit,
    private val onError: (String) -> Unit,
    private val onCustomOpponentMove: ((String) -> Unit)? = null
) {
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build()

    private val senderId = "u_" + UUID.randomUUID().toString().take(8)
    private var ws: WebSocket? = null
    private var isMqttMode = false
    private var pendingTimeConfig: TimeConfig? = null
    private var isHost = false
    private var packetId = 1

    private val pingExecutor = Executors.newSingleThreadScheduledExecutor()
    private var pingFuture: ScheduledFuture<*>? = null

    var connected = false
        private set
    var roomId: String? = null
        private set
    var micActive = false
        private set

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var micThread: Thread? = null

    fun connect(url: String) {
        disconnect()
        val cleanUrl = url.trim()
        isMqttMode = cleanUrl.contains("mqtt", ignoreCase = true)

        val reqBuilder = Request.Builder().url(cleanUrl)
        if (isMqttMode) {
            reqBuilder.header("Sec-WebSocket-Protocol", "mqtt")
        }

        ws = client.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (isMqttMode) {
                    sendMqttConnect()
                } else {
                    connected = true
                    onConnectionChanged(true, null)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!isMqttMode) handleJson(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (isMqttMode) handleMqttBytes(bytes.toByteArray())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                stopPing()
                stopMic()
                onConnectionChanged(false, t.message ?: "Ulanishda xatolik")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                stopPing()
                stopMic()
                onConnectionChanged(false, null)
            }
        })
    }

    fun disconnect() {
        stopPing()
        stopMic()
        ws?.close(1000, "Client closed")
        ws = null
        connected = false
        roomId = null
        isHost = false
    }

    fun createRoom(tc: TimeConfig) {
        if (isMqttMode) {
            val code = generateRoomCode()
            roomId = code
            isHost = true
            pendingTimeConfig = tc
            mqttSubscribe("shaxmat/room/$code")
            onRoomCreated(code)
            return
        }

        val json = JSONObject().apply {
            put("type", "create_room")
            put("timeConfig", timeConfigToJson(tc))
        }
        ws?.send(json.toString())
    }

    fun joinRoom(code: String) {
        val cleanCode = code.trim().uppercase()
        if (isMqttMode) {
            roomId = cleanCode
            isHost = false
            mqttSubscribe("shaxmat/room/$cleanCode")
            val joinMsg = JSONObject().apply {
                put("type", "join_req")
                put("senderId", senderId)
                put("roomId", cleanCode)
            }
            mqttPublish("shaxmat/room/$cleanCode", joinMsg.toString())
            return
        }

        val json = JSONObject().apply {
            put("type", "join_room")
            put("roomId", cleanCode)
        }
        ws?.send(json.toString())
    }

    fun sendMove(fromR: Int, fromC: Int, toR: Int, toC: Int, promotion: Char?) {
        val json = JSONObject().apply {
            put("type", if (isMqttMode) "opponent_move" else "move")
            put("senderId", senderId)
            put("roomId", roomId)
            put("move", JSONObject().apply {
                put("fromR", fromR)
                put("fromC", fromC)
                put("toR", toR)
                put("toC", toC)
                if (promotion != null) put("promotion", promotion.toString())
            })
        }
        sendPayload(json)
    }

    fun sendCustomMove(moveJson: String) {
        val json = JSONObject().apply {
            put("type", if (isMqttMode) "opponent_move" else "move")
            put("senderId", senderId)
            put("roomId", roomId)
            put("customMove", moveJson)
        }
        sendPayload(json)
    }

    fun sendResign() {
        val json = JSONObject().apply {
            put("type", if (isMqttMode) "opponent_resigned" else "resign")
            put("senderId", senderId)
            put("roomId", roomId)
        }
        sendPayload(json)
    }

    private fun sendPayload(json: JSONObject) {
        if (isMqttMode) {
            val rId = roomId ?: return
            mqttPublish("shaxmat/room/$rId", json.toString())
        } else {
            ws?.send(json.toString())
        }
    }

    private fun timeConfigToJson(tc: TimeConfig): JSONObject = JSONObject().apply {
        put("clockEnabled", tc.clockEnabled)
        put("initialSeconds", tc.initialSeconds)
        put("incrementEnabled", tc.incrementEnabled)
        put("incrementSeconds", tc.incrementSeconds)
        put("incrementStartMove", tc.incrementStartMove)
    }

    private fun parseTimeConfig(tcObj: JSONObject?): TimeConfig? = tcObj?.let {
        TimeConfig(
            clockEnabled = it.optBoolean("clockEnabled", true),
            initialSeconds = it.optInt("initialSeconds", 600),
            incrementEnabled = it.optBoolean("incrementEnabled", true),
            incrementSeconds = it.optInt("incrementSeconds", 0),
            incrementStartMove = it.optInt("incrementStartMove", 1)
        )
    }

    private fun handleJson(raw: String) {
        val obj = try { JSONObject(raw) } catch (_: Exception) { return }
        if (obj.optString("senderId") == senderId) return

        when (obj.optString("type")) {
            "room_created" -> {
                roomId = obj.optString("roomId")
                onRoomCreated(roomId!!)
            }
            "join_req" -> {
                if (isMqttMode && isHost && roomId != null) {
                    val tc = pendingTimeConfig ?: TimeConfig(true, 600, false, 0, 1)
                    val startMsg = JSONObject().apply {
                        put("type", "game_start")
                        put("senderId", senderId)
                        put("roomId", roomId)
                        put("color", "b")
                        put("timeConfig", timeConfigToJson(tc))
                    }
                    mqttPublish("shaxmat/room/$roomId", startMsg.toString())
                    onGameStart(roomId!!, 'w', tc)
                }
            }
            "game_start" -> {
                roomId = obj.optString("roomId")
                val col = obj.optString("color", "w")[0]
                val tc = parseTimeConfig(obj.optJSONObject("timeConfig"))
                onGameStart(roomId!!, col, tc)
            }
            "opponent_move" -> {
                val custom = obj.optString("customMove", "")
                if (custom.isNotEmpty()) {
                    onCustomOpponentMove?.invoke(custom)
                    return
                }
                val m = obj.optJSONObject("move") ?: return
                val promoStr = m.optString("promotion", "")
                val promo = if (promoStr.isNotEmpty()) promoStr[0] else null
                onOpponentMove(m.getInt("fromR"), m.getInt("fromC"), m.getInt("toR"), m.getInt("toC"), promo)
            }
            "opponent_resigned" -> onOpponentResigned()
            "opponent_disconnected" -> onOpponentDisconnected()
            "voice_chunk" -> {
                val b64 = obj.optString("data", "")
                if (b64.isNotEmpty()) playAudioChunk(b64)
            }
            "error" -> onError(obj.optString("message", "Noma'lum xato"))
        }
    }

    // --- Minimal MQTT 3.1.1 over WebSocket ---
    private fun generateRoomCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars[Random.nextInt(chars.length)] }.joinToString("")
    }

    private fun writeUtf8(out: ByteArrayOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        out.write((b.size shr 8) and 0xFF)
        out.write(b.size and 0xFF)
        out.write(b)
    }

    private fun writeVarInt(out: ByteArrayOutputStream, len: Int) {
        var x = len
        do {
            var b = x % 128
            x /= 128
            if (x > 0) b = b or 0x80
            out.write(b)
        } while (x > 0)
    }

    private fun sendMqttConnect() {
        val body = ByteArrayOutputStream().apply {
            writeUtf8(this, "MQTT")
            write(4) // Protocol Level 4 (3.1.1)
            write(0x02) // Clean session
            write(0); write(60) // Keep alive 60s
            writeUtf8(this, "shaxmat_$senderId")
        }.toByteArray()

        val pkt = ByteArrayOutputStream().apply {
            write(0x10)
            writeVarInt(this, body.size)
            write(body)
        }.toByteArray()
        ws?.send(pkt.toByteString())
    }

    private fun mqttSubscribe(topic: String) {
        val pid = packetId++
        val body = ByteArrayOutputStream().apply {
            write((pid shr 8) and 0xFF)
            write(pid and 0xFF)
            writeUtf8(this, topic)
            write(0) // QoS 0
        }.toByteArray()

        val pkt = ByteArrayOutputStream().apply {
            write(0x82)
            writeVarInt(this, body.size)
            write(body)
        }.toByteArray()
        ws?.send(pkt.toByteString())
    }

    private fun mqttPublish(topic: String, message: String) {
        val msgBytes = message.toByteArray(Charsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            writeUtf8(this, topic)
            write(msgBytes)
        }.toByteArray()

        val pkt = ByteArrayOutputStream().apply {
            write(0x30) // PUBLISH QoS 0
            writeVarInt(this, body.size)
            write(body)
        }.toByteArray()
        ws?.send(pkt.toByteString())
    }

    private fun handleMqttBytes(data: ByteArray) {
        var pos = 0
        while (pos < data.size) {
            val header = data[pos].toInt() and 0xFF
            pos++
            var multiplier = 1
            var remLen = 0
            while (pos < data.size) {
                val encoded = data[pos].toInt() and 0xFF
                pos++
                remLen += (encoded and 127) * multiplier
                if ((encoded and 128) == 0) break
                multiplier *= 128
            }
            val msgEnd = (pos + remLen).coerceAtMost(data.size)
            val pktType = header and 0xF0

            if (pktType == 0x20) { // CONNACK
                connected = true
                startPing()
                onConnectionChanged(true, null)
            } else if (pktType == 0x30) { // PUBLISH
                if (pos + 2 <= msgEnd) {
                    val topicLen = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                    pos += 2 + topicLen
                    if ((header and 0x06) != 0) pos += 2 // skip packetId if QoS > 0
                    if (pos < msgEnd) {
                        val payloadStr = String(data, pos, msgEnd - pos, Charsets.UTF_8)
                        handleJson(payloadStr)
                    }
                }
            }
            pos = msgEnd
        }
    }

    private fun startPing() {
        stopPing()
        pingFuture = pingExecutor.scheduleAtFixedRate({
            if (connected && isMqttMode) {
                ws?.send(byteArrayOf(0xC0.toByte(), 0x00).toByteString())
            }
        }, 25, 25, TimeUnit.SECONDS)
    }

    private fun stopPing() {
        pingFuture?.cancel(true)
        pingFuture = null
    }

    // --- Live Microphone Audio ---
    @SuppressLint("MissingPermission")
    fun toggleMic(): Boolean {
        if (micActive) {
            stopMic()
            return false
        }
        val sampleRate = 8000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        audioRecord?.startRecording()
        micActive = true

        micThread = Thread {
            val buf = ByteArray(1024)
            while (micActive && connected) {
                val read = audioRecord?.read(buf, 0, buf.size) ?: -1
                if (read > 0) {
                    val encoded = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    val payload = JSONObject().apply {
                        put("type", "voice_chunk")
                        put("senderId", senderId)
                        put("roomId", roomId)
                        put("data", encoded)
                    }
                    sendPayload(payload)
                }
            }
        }.apply { start() }
        return true
    }

    private fun playAudioChunk(base64Data: String) {
        val bytes = try { Base64.decode(base64Data, Base64.NO_WRAP) } catch (_: Exception) { return }
        if (audioTrack == null) {
            val sampleRate = 8000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .build()
            audioTrack?.play()
        }
        audioTrack?.write(bytes, 0, bytes.size)
    }

    fun stopMic() {
        micActive = false
        try { micThread?.interrupt() } catch (_: Exception) {}
        micThread = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null
    }
}
