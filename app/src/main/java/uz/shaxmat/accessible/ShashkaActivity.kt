package uz.shaxmat.accessible

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.Locale

class ShashkaActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var webView: WebView
    private lateinit var onlineClient: OnlineClient
    private var tts: TextToSpeech? = null

    companion object {
        private const val REQ_VOICE_MOVE = 201
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SoundEffects.init(this)
        tts = TextToSpeech(this, this)

        onlineClient = OnlineClient(
            onConnectionChanged = { connected, err ->
                val errArg = JSONObject.quote(err ?: "")
                evalJs("window.onShashkaConnection && window.onShashkaConnection($connected, $errArg)")
            },
            onRoomCreated = { code ->
                evalJs("window.onShashkaRoomCreated && window.onShashkaRoomCreated(${JSONObject.quote(code)})")
            },
            onGameStart = { _, color, tc ->
                val tcJson = JSONObject().apply {
                    put("clockEnabled", tc?.clockEnabled ?: true)
                    put("initialSeconds", tc?.initialSeconds ?: 600)
                    put("incrementEnabled", tc?.incrementEnabled ?: false)
                    put("incrementSeconds", tc?.incrementSeconds ?: 0)
                    put("incrementStartMove", tc?.incrementStartMove ?: 1)
                }.toString()
                val side = if (color == ChessEngine.WHITE) "white" else "black"
                evalJs("window.onShashkaGameStart && window.onShashkaGameStart(${JSONObject.quote(side)}, $tcJson)")
            },
            onOpponentMove = { _, _, _, _, _ -> },
            onOpponentResigned = {
                evalJs("window.onShashkaOpponentResigned && window.onShashkaOpponentResigned()")
            },
            onOpponentDisconnected = {
                evalJs("window.onShashkaOpponentDisconnected && window.onShashkaOpponentDisconnected()")
            },
            onError = { msg ->
                evalJs("window.onShashkaError && window.onShashkaError(${JSONObject.quote(msg)})")
            },
            onCustomOpponentMove = { customJson ->
                evalJs("window.onShashkaOpponentMove && window.onShashkaOpponentMove($customJson)")
            }
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121417.toInt())
        }

        val backBtn = Button(this).apply {
            text = "⬅️ Shaxmat menyusiga qaytish"
            contentDescription = "Shaxmat menyusiga qaytish"
            setOnClickListener { finish() }
        }

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowFileAccessFromFileURLs = true
            settings.allowUniversalAccessFromFileURLs = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            addJavascriptInterface(ShashkaJsBridge(), "AndroidShashka")
            loadUrl("file:///android_asset/shashka/index.html")
        }

        root.addView(backBtn)
        root.addView(webView)
        setContentView(root)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val uz = Locale("uz", "UZ")
            val res = tts?.setLanguage(uz)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.getDefault()
            }
        }
    }

    private fun vibrateShort() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(130, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(130, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(130)
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event?.repeatCount == 0) {
                event.startTracking()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            vibrateShort()
            evalJs("window.onShashkaVolumeDownTimeCheck && window.onShashkaVolumeDownTimeCheck()")
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    private fun evalJs(script: String) {
        runOnUiThread {
            webView.evaluateJavascript(script, null)
        }
    }

    inner class ShashkaJsBridge {
        @JavascriptInterface
        fun connect(url: String) {
            onlineClient.connect(url)
        }

        @JavascriptInterface
        fun disconnect() {
            onlineClient.disconnect()
        }

        @JavascriptInterface
        fun createRoom(tcJsonStr: String) {
            val obj = try { JSONObject(tcJsonStr) } catch (_: Exception) { JSONObject() }
            val tc = TimeConfig(
                clockEnabled = obj.optBoolean("clockEnabled", true),
                initialSeconds = obj.optInt("initialSeconds", 600),
                incrementEnabled = obj.optBoolean("incrementEnabled", false),
                incrementSeconds = obj.optInt("incrementSeconds", 0),
                incrementStartMove = obj.optInt("incrementStartMove", 1)
            )
            onlineClient.createRoom(tc)
        }

        @JavascriptInterface
        fun joinRoom(code: String) {
            onlineClient.joinRoom(code)
        }

        @JavascriptInterface
        fun sendMove(seqJson: String) {
            onlineClient.sendCustomMove(seqJson)
        }

        @JavascriptInterface
        fun sendResign() {
            onlineClient.sendResign()
        }

        @JavascriptInterface
        fun toggleMic() {
            runOnUiThread {
                if (ContextCompat.checkSelfPermission(this@ShashkaActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this@ShashkaActivity, arrayOf(Manifest.permission.RECORD_AUDIO), 102)
                    return@runOnUiThread
                }
                val active = onlineClient.toggleMic()
                evalJs("window.onShashkaMicState && window.onShashkaMicState($active)")
            }
        }

        @JavascriptInterface
        fun playClockTick() {
            SoundEffects.init(this@ShashkaActivity)
            SoundEffects.playClockTick()
        }

        @JavascriptInterface
        fun speakText(text: String) {
            runOnUiThread {
                webView.announceForAccessibility(text)
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shashka_tts_${System.currentTimeMillis()}")
            }
        }

        @JavascriptInterface
        fun startVoiceMove() {
            runOnUiThread {
                try {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uz-UZ")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Yurishni ayting (masalan: a3 b4)")
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, REQ_VOICE_MOVE)
                } catch (_: Exception) {
                    speakText("Telefonda ovozli kiritish xizmati topilmadi.")
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE_MOVE && resultCode == Activity.RESULT_OK) {
            val matches = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull() ?: ""
            if (spoken.isNotEmpty()) {
                evalJs("window.onShashkaVoiceInput && window.onShashkaVoiceInput(${JSONObject.quote(spoken)})")
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 102 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            val active = onlineClient.toggleMic()
            evalJs("window.onShashkaMicState && window.onShashkaMicState($active)")
        }
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        onlineClient.disconnect()
        webView.destroy()
        super.onDestroy()
    }
}
