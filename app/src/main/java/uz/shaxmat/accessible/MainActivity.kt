package uz.shaxmat.accessible

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.random.Random

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val engine = ChessEngine()
    private lateinit var layoutSetupScreen: ScrollView
    private lateinit var layoutGameScreen: ScrollView
    private lateinit var layoutTrainingControls: LinearLayout
    private lateinit var boardView: ChessBoardView
    private lateinit var tvStatus: TextView
    private lateinit var tvAiHint: TextView
    private lateinit var tvAdvantage: TextView
    private lateinit var pbAdvantage: ProgressBar
    private lateinit var tvWhiteClock: TextView
    private lateinit var tvBlackClock: TextView
    private lateinit var tvMoveNumber: TextView
    private lateinit var tvMoveHistory: TextView
    private lateinit var tvOnlineStatus: TextView
    private lateinit var btnMic: Button
    private lateinit var btnCreateRoom: Button
    private lateinit var btnJoinRoom: Button
    private lateinit var btnTrainTogglePhase: Button
    private lateinit var cbAiHintSetup: CheckBox
    private lateinit var cbAiHintGame: CheckBox

    private var tts: TextToSpeech? = null
    private var ttsEnabled = true
    private var toneGen: ToneGenerator? = null

    private var isOnline = false
    private var isTraining = false
    private var trainingEditMode = true
    private var aiLevel = AiLevel.STRONG
    private var aiHintEnabled = false
    private var playerColor = ChessEngine.WHITE
    private var gameOver = false
    private var aiThinking = false

    private var clockEnabled = true
    private var clockSoundEnabled = true
    private var whiteTime = 600
    private var blackTime = 600
    private var incrementEnabled = false
    private var incrementSeconds = 5
    private var incrementStartMove = 1
    private var whiteMoves = 0
    private var blackMoves = 0

    private val handler = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!clockEnabled || gameOver || isTraining) return
            if (engine.turn == ChessEngine.WHITE) {
                whiteTime = (whiteTime - 1).coerceAtLeast(0)
                if (clockSoundEnabled && playerColor == ChessEngine.WHITE && !aiThinking && whiteTime > 0) {
                    SoundEffects.playClockTick()
                }
                if (whiteTime == 0) {
                    endGame("Oqlarning vaqti tugadi! Qoralar g'alaba qozondi.")
                    return
                }
            } else {
                blackTime = (blackTime - 1).coerceAtLeast(0)
                if (clockSoundEnabled && playerColor == ChessEngine.BLACK && !aiThinking && blackTime > 0) {
                    SoundEffects.playClockTick()
                }
                if (blackTime == 0) {
                    endGame("Qoralarning vaqti tugadi! Oqlar g'alaba qozondi.")
                    return
                }
            }
            updateClocksUI()
            handler.postDelayed(this, 1000)
        }
    }

    private lateinit var onlineClient: OnlineClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        SoundEffects.init(this)
        tts = TextToSpeech(this, this)
        toneGen = try { ToneGenerator(AudioManager.STREAM_MUSIC, 75) } catch (_: Exception) { null }

        layoutSetupScreen = findViewById(R.id.layoutSetupScreen)
        layoutGameScreen = findViewById(R.id.layoutGameScreen)
        layoutTrainingControls = findViewById(R.id.layoutTrainingControls)
        boardView = findViewById(R.id.chessBoardView)
        tvStatus = findViewById(R.id.tvStatus)
        tvAiHint = findViewById(R.id.tvAiHint)
        tvAdvantage = findViewById(R.id.tvAdvantage)
        pbAdvantage = findViewById(R.id.pbAdvantage)
        tvWhiteClock = findViewById(R.id.tvWhiteClock)
        tvBlackClock = findViewById(R.id.tvBlackClock)
        tvMoveNumber = findViewById(R.id.tvMoveNumber)
        tvMoveHistory = findViewById(R.id.tvMoveHistory)
        tvOnlineStatus = findViewById(R.id.tvOnlineStatus)
        btnMic = findViewById(R.id.btnMic)
        btnCreateRoom = findViewById(R.id.btnCreateRoom)
        btnJoinRoom = findViewById(R.id.btnJoinRoom)
        btnTrainTogglePhase = findViewById(R.id.btnTrainTogglePhase)
        cbAiHintSetup = findViewById(R.id.cbAiHintSetup)
        cbAiHintGame = findViewById(R.id.cbAiHintGame)

        boardView.engine = engine

        setupSpinners()
        setupOnlineClient()
        setupListeners()
        boardView.refreshBoard()
        updateAdvantageUI()
        updateClocksUI()
        updateStatusUI()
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

    private fun speak(text: String) {
        boardView.announceForAccessibility(text)
        if (ttsEnabled) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shaxmat_${System.currentTimeMillis()}")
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

    private fun formatTimeSpoken(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return when {
            m > 0 && s > 0 -> "$m daqiqa $s soniya"
            m > 0 -> "$m daqiqa"
            else -> "$s soniya"
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && layoutGameScreen.visibility == View.VISIBLE) {
            if (event?.repeatCount == 0) {
                event.startTracking()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && layoutGameScreen.visibility == View.VISIBLE) {
            vibrateShort()
            if (!clockEnabled || isTraining) {
                speak("Vaqt cheklanmagan.")
            } else {
                val myTime = if (playerColor == ChessEngine.WHITE) whiteTime else blackTime
                val oppTime = if (playerColor == ChessEngine.WHITE) blackTime else whiteTime
                speak("Sizning vaqtingiz: ${formatTimeSpoken(myTime)}. Raqibingiz vaqti: ${formatTimeSpoken(oppTime)}.")
            }
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    private fun playCue(tone: Int, ms: Int = 100) {
        try { toneGen?.startTone(tone, ms) } catch (_: Exception) {}
    }

    private fun showGameScreen(show: Boolean) {
        layoutSetupScreen.visibility = if (show) View.GONE else View.VISIBLE
        layoutGameScreen.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun setupSpinners() {
        val spinnerTheme: Spinner = findViewById(R.id.spinnerTheme)
        spinnerTheme.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Standart doska", "Yuqori kontrast (Qora/Sariq)", "Yuqori kontrast (Oq/Qora)")
        )
        spinnerTheme.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                boardView.theme = when (pos) {
                    1 -> BoardTheme.HIGH_CONTRAST_DARK
                    2 -> BoardTheme.HIGH_CONTRAST_LIGHT
                    else -> BoardTheme.CLASSIC
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val spinnerMode: Spinner = findViewById(R.id.spinnerMode)
        spinnerMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Offlayn (Kompyuter bilan)", "Onlayn (Server orqali)", "📚 Shug'ullanish va Tahlil")
        )
        spinnerMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                isOnline = (pos == 1)
                isTraining = (pos == 2)
                findViewById<LinearLayout>(R.id.layoutOffline).visibility = if (pos == 0) View.VISIBLE else View.GONE
                findViewById<LinearLayout>(R.id.layoutOnline).visibility = if (pos == 1) View.VISIBLE else View.GONE
                findViewById<LinearLayout>(R.id.layoutTrainingSetup).visibility = if (pos == 2) View.VISIBLE else View.GONE
                findViewById<LinearLayout>(R.id.layoutTimeSettings).visibility = if (pos == 2) View.GONE else View.VISIBLE
                if (pos == 2) {
                    speak(findViewById<TextView>(R.id.tvTrainingIntro).text.toString())
                }
                updateMicButton()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val spinnerUnit: Spinner = findViewById(R.id.spinnerIncrementUnit)
        spinnerUnit.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Sekund", "Daqiqa")
        )

        val spinnerAi: Spinner = findViewById(R.id.spinnerAiLevel)
        spinnerAi.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("1. Kuchli kompyuter (Grossmeyster)", "2. Havoskor kompyuter", "3. O'rganuvchi kompyuter")
        )

        val spinnerColor: Spinner = findViewById(R.id.spinnerPlayerColor)
        spinnerColor.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Oq donalar", "Qora donalar", "Tasodifiy")
        )
    }

    private fun setupOnlineClient() {
        onlineClient = OnlineClient(
            onConnectionChanged = { connected, err ->
                runOnUiThread {
                    btnCreateRoom.isEnabled = connected
                    btnJoinRoom.isEnabled = connected
                    tvOnlineStatus.text = if (connected) "Serverga ulandi!" else ("Ulanmagan" + (err?.let { ": $it" } ?: ""))
                    updateMicButton()
                }
            },
            onRoomCreated = { code ->
                runOnUiThread {
                    tvOnlineStatus.text = "Xona yaratildi: $code. Raqib kutilmoqda..."
                    speak("Xona yaratildi. Kod: ${code.toCharArray().joinToString(" ")}")
                }
            },
            onGameStart = { _, color, tc ->
                runOnUiThread {
                    startOnlineGame(color, tc)
                }
            },
            onOpponentMove = { fr, fc, tr, tc, promo ->
                runOnUiThread {
                    if (!gameOver) {
                        engine.makeMove(fr, fc, tr, tc, promo)?.let { rec ->
                            handleMoveDone(rec, sendOnline = false)
                        }
                    }
                }
            },
            onOpponentResigned = {
                runOnUiThread { endGame("Raqib taslim bo'ldi. Siz g'alaba qozondingiz!") }
            },
            onOpponentDisconnected = {
                runOnUiThread { endGame("Raqib aloqadan uzildi.") }
            },
            onError = { msg ->
                runOnUiThread {
                    tvOnlineStatus.text = "Xato: $msg"
                    speak("Xato: $msg")
                }
            }
        )
    }

    private fun setupListeners() {
        findViewById<CheckBox>(R.id.cbTts).setOnCheckedChangeListener { _, checked ->
            ttsEnabled = checked
        }

        findViewById<CheckBox>(R.id.cbClockSoundGame).setOnCheckedChangeListener { _, checked ->
            clockSoundEnabled = checked
            speak(if (checked) "Soat ovozi yoqildi" else "Soat ovozi o'chirildi")
        }

        findViewById<CheckBox>(R.id.cbIncrementEnabled).setOnCheckedChangeListener { _, checked ->
            findViewById<LinearLayout>(R.id.layoutIncrementParams).visibility = if (checked) View.VISIBLE else View.GONE
        }

        cbAiHintSetup.setOnCheckedChangeListener { _, checked ->
            aiHintEnabled = checked
            if (cbAiHintGame.isChecked != checked) cbAiHintGame.isChecked = checked
        }

        cbAiHintGame.setOnCheckedChangeListener { _, checked ->
            aiHintEnabled = checked
            if (cbAiHintSetup.isChecked != checked) cbAiHintSetup.isChecked = checked
            if (checked && !isOnline && !isTraining && !gameOver && engine.turn == playerColor && !aiThinking) {
                computeAndShowAiHint()
            } else if (!checked) {
                clearAiHint()
            }
        }

        findViewById<Button>(R.id.btnOpenShashka).setOnClickListener { startActivity(Intent(this, ShashkaActivity::class.java)) }
        findViewById<Button>(R.id.btnStartOffline).setOnClickListener { startOfflineGame() }
        findViewById<Button>(R.id.btnStartTraining).setOnClickListener { startTrainingMode() }

        findViewById<Button>(R.id.btnConnectServer).setOnClickListener {
            val url = findViewById<EditText>(R.id.etServerUrl).text.toString().trim()
            tvOnlineStatus.text = "Ulanmoqda..."
            onlineClient.connect(url)
        }

        btnCreateRoom.setOnClickListener {
            onlineClient.createRoom(readTimeConfig())
        }

        btnJoinRoom.setOnClickListener {
            val code = findViewById<EditText>(R.id.etRoomCode).text.toString().trim()
            if (code.isNotEmpty()) onlineClient.joinRoom(code)
        }

        btnMic.setOnClickListener { handleMicButtonClick() }

        findViewById<Button>(R.id.btnFlip).setOnClickListener {
            boardView.flipped = !boardView.flipped
            boardView.refreshBoard()
            speak("Doska aylantirildi")
        }

        findViewById<Button>(R.id.btnResign).setOnClickListener {
            if (!gameOver && !isTraining) {
                if (isOnline) onlineClient.sendResign()
                endGame("Siz taslim bo'ldingiz.")
            }
        }

        findViewById<Button>(R.id.btnBackToSettings).setOnClickListener {
            handler.removeCallbacks(timerRunnable)
            showGameScreen(false)
            speak("O'yin sozlamalari ekrani")
        }

        // Training mode buttons
        btnTrainTogglePhase.setOnClickListener {
            trainingEditMode = !trainingEditMode
            boardView.selectedSq = null
            boardView.legalTargets = emptyList()
            clearAiHint()
            updateTrainingUI()
            if (trainingEditMode) {
                speak("Tosh terish rejimi. Katak ustiga bosib tosh qo'ying.")
            } else {
                speak("Tahlil rejimi. Ikkala tomon uchun yurishlarni sinab ko'ring.")
                runTrainingAnalysis()
            }
        }

        findViewById<Button>(R.id.btnTrainClear).setOnClickListener {
            engine.clearBoard()
            boardView.selectedSq = null
            boardView.legalTargets = emptyList()
            clearAiHint()
            boardView.refreshBoard()
            updateAdvantageUI()
            updateMoveHistoryUI()
            updateTrainingUI()
            speak("Doska tozalandi.")
        }

        findViewById<Button>(R.id.btnTrainReset).setOnClickListener {
            engine.reset()
            boardView.selectedSq = null
            boardView.legalTargets = emptyList()
            clearAiHint()
            boardView.refreshBoard()
            updateAdvantageUI()
            updateMoveHistoryUI()
            updateTrainingUI()
            speak("Boshlang'ich holat o'rnatildi.")
        }

        findViewById<Button>(R.id.btnTrainSwitchTurn).setOnClickListener {
            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
            updateStatusUI()
            updateTrainingUI()
            speak("Endi navbat ${ChessEngine.colorNameUz(engine.turn)}larda.")
        }

        findViewById<Button>(R.id.btnTrainUndo).setOnClickListener {
            if (engine.undoLastMove()) {
                boardView.selectedSq = null
                boardView.legalTargets = emptyList()
                clearAiHint()
                boardView.refreshBoard()
                updateAdvantageUI()
                updateMoveHistoryUI()
                updateStatusUI()
                speak("Oxirgi yurish ortga qaytarildi.")
                if (!trainingEditMode) runTrainingAnalysis()
            } else {
                speak("Ortga qaytarish uchun yurish yo'q.")
            }
        }

        findViewById<Button>(R.id.btnTrainAnalyze).setOnClickListener {
            runTrainingAnalysis()
        }

        findViewById<Button>(R.id.btnSubmitMove).setOnClickListener {
            val et = findViewById<EditText>(R.id.etMoveInput)
            val txt = et.text.toString().trim()
            if (txt.isEmpty()) return@setOnClickListener
            if (!isTraining && (gameOver || aiThinking || engine.turn != playerColor)) {
                speak("Hozir sizning navbatingiz emas")
                return@setOnClickListener
            }
            val rec = engine.parseAndMakeMove(txt)
            if (rec == null) {
                playCue(ToneGenerator.TONE_PROP_NACK)
                speak("Noto'g'ri yurish: $txt")
            } else {
                et.setText("")
                handleMoveDone(rec, sendOnline = true)
            }
        }

        boardView.onSquareClicked = { r, c -> handleSquareClick(r, c) }
    }

    private fun startTrainingMode() {
        handler.removeCallbacks(timerRunnable)
        engine.reset()
        isOnline = false
        isTraining = true
        trainingEditMode = true
        gameOver = false
        aiThinking = false
        clockEnabled = false
        boardView.flipped = false
        boardView.selectedSq = null
        boardView.legalTargets = emptyList()
        clearAiHint()

        layoutTrainingControls.visibility = View.VISIBLE
        cbAiHintGame.visibility = View.GONE
        findViewById<LinearLayout>(R.id.layoutClocksBar).visibility = View.GONE
        findViewById<Button>(R.id.btnResign).visibility = View.GONE
        findViewById<Button>(R.id.btnMic).visibility = View.GONE

        showGameScreen(true)
        boardView.refreshBoard()
        updateAdvantageUI()
        updateMoveHistoryUI()
        updateTrainingUI()
        speak("Shug'ullanish rejimi ochildi. Tosh terish uchun istalgan katak ustiga bosing.")
    }

    private fun updateTrainingUI() {
        btnTrainTogglePhase.text = if (trainingEditMode) "▶ Tahlilni boshlash" else "✏️ Tosh terishga qaytish"
        val turnName = ChessEngine.colorNameUz(engine.turn).uppercase()
        tvStatus.text = if (trainingEditMode) {
            "Tosh terish rejimi (Navbat: $turnName)"
        } else {
            "Tahlil rejimi — Navbat: $turnName"
        }
    }

    private fun showPiecePickerDialog(r: Int, c: Int) {
        val sqName = ChessEngine.coordsToSquare(r, c).uppercase()
        val labels = arrayOf(
            "⬜ Oq Shoh", "⬜ Oq Farzin", "⬜ Oq Rux", "⬜ Oq Fil", "⬜ Oq Ot", "⬜ Oq Piyoda",
            "⬛ Qora Shoh", "⬛ Qora Farzin", "⬛ Qora Rux", "⬛ Qora Fil", "⬛ Qora Ot", "⬛ Qora Piyoda",
            "❌ Katakni bo'shatish"
        )
        val pieces: Array<Piece?> = arrayOf(
            Piece('w', 'k'), Piece('w', 'q'), Piece('w', 'r'), Piece('w', 'b'), Piece('w', 'n'), Piece('w', 'p'),
            Piece('b', 'k'), Piece('b', 'q'), Piece('b', 'r'), Piece('b', 'b'), Piece('b', 'n'), Piece('b', 'p'),
            null
        )

        AlertDialog.Builder(this)
            .setTitle("$sqName katagi uchun tosh tanlang")
            .setItems(labels) { _, which ->
                val chosen = pieces[which]
                engine.setPiece(r, c, chosen)
                boardView.refreshBoard()
                updateAdvantageUI()
                val msg = if (chosen == null) {
                    "$sqName katagi tozalandi"
                } else {
                    "$sqName katagiga ${ChessEngine.colorNameUz(chosen.color)} ${ChessEngine.pieceNameUz(chosen.type)} qo'yildi"
                }
                speak(msg)
            }
            .setNegativeButton("Bekor qilish", null)
            .show()
    }

    private fun runTrainingAnalysis() {
        tvAiHint.visibility = View.VISIBLE
        tvAiHint.text = "📊 Grossmeyster tahlili: eng yaxshi 3 ta yurish hisoblanmoqda..."
        val snapCount = engine.history.size

        thread {
            val topMoves = ChessAI.analyzeTopMoves(engine, 3, 1600)
            runOnUiThread {
                if (!isTraining || engine.history.size != snapCount) return@runOnUiThread
                if (topMoves.isEmpty()) {
                    tvAiHint.text = "📊 Mumkin bo'lgan yurishlar yo'q."
                    return@runOnUiThread
                }
                val best = topMoves.first().move
                boardView.hintFromSq = SquareCoord(best.fromR, best.fromC)
                boardView.hintToSq = SquareCoord(best.toR, best.toC)
                boardView.refreshBoard()

                val summary = topMoves.mapIndexed { idx, item ->
                    val f = ChessEngine.coordsToSquare(item.move.fromR, item.move.fromC).uppercase()
                    val t = ChessEngine.coordsToSquare(item.move.toR, item.move.toC).uppercase()
                    val p = engine.getPiece(item.move.fromR, item.move.fromC)?.let { ChessEngine.pieceNameUz(it.type) } ?: ""
                    val sc = String.format(Locale.US, "%+.1f", item.scorePawns)
                    "${idx + 1}) $p $f→$t ($sc)"
                }.joinToString("  |  ")

                tvAiHint.text = "📊 Takliflar: $summary"
                val first = topMoves.first().move
                val f1 = ChessEngine.coordsToSquare(first.fromR, first.fromC).uppercase()
                val t1 = ChessEngine.coordsToSquare(first.toR, first.toC).uppercase()
                speak("Eng yaxshi taklif: ${f1[0]} ${f1[1]} dan ${t1[0]} ${t1[1]} ga")
            }
        }
    }

    private fun handleMicButtonClick() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        val active = onlineClient.toggleMic()
        updateMicButton()
        speak(if (active) "Mikrofon yoqildi" else "Mikrofon o'chirildi")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            onlineClient.toggleMic()
            updateMicButton()
            speak("Mikrofon yoqildi")
        }
    }

    private fun updateMicButton() {
        val enabled = isOnline && onlineClient.connected && onlineClient.roomId != null
        btnMic.isEnabled = enabled
        btnMic.text = if (onlineClient.micActive) "🎤 Mikrofon: Yoqilgan" else "🎤 Mikrofon"
    }

    private fun readTimeConfig(): TimeConfig {
        val mins = findViewById<EditText>(R.id.etInitMinutes).text.toString().toIntOrNull() ?: 10
        val secs = findViewById<EditText>(R.id.etInitSeconds).text.toString().toIntOrNull() ?: 0
        val total = (mins * 60 + secs).coerceAtLeast(10)
        val cEnabled = findViewById<CheckBox>(R.id.cbClockEnabled).isChecked
        val iEnabled = findViewById<CheckBox>(R.id.cbIncrementEnabled).isChecked
        val incVal = findViewById<EditText>(R.id.etIncrementValue).text.toString().toIntOrNull() ?: 0
        val unitPos = findViewById<Spinner>(R.id.spinnerIncrementUnit).selectedItemPosition
        val incSec = if (iEnabled) (if (unitPos == 1) incVal * 60 else incVal) else 0
        val startMove = (findViewById<EditText>(R.id.etIncrementStartMove).text.toString().toIntOrNull() ?: 1).coerceAtLeast(1)
        return TimeConfig(cEnabled, total, iEnabled && incSec > 0, incSec, startMove)
    }

    private fun applyTimeConfig(tc: TimeConfig) {
        clockEnabled = tc.clockEnabled
        whiteTime = tc.initialSeconds
        blackTime = tc.initialSeconds
        incrementEnabled = tc.incrementEnabled
        incrementSeconds = tc.incrementSeconds
        incrementStartMove = tc.incrementStartMove
        whiteMoves = 0
        blackMoves = 0
        updateClocksUI()
    }

    private fun startOfflineGame() {
        handler.removeCallbacks(timerRunnable)
        engine.reset()
        isOnline = false
        isTraining = false
        aiLevel = when (findViewById<Spinner>(R.id.spinnerAiLevel).selectedItemPosition) {
            1 -> AiLevel.AMATEUR
            2 -> AiLevel.BEGINNER
            else -> AiLevel.STRONG
        }
        playerColor = when (findViewById<Spinner>(R.id.spinnerPlayerColor).selectedItemPosition) {
            1 -> ChessEngine.BLACK
            2 -> if (Random.nextBoolean()) ChessEngine.WHITE else ChessEngine.BLACK
            else -> ChessEngine.WHITE
        }
        boardView.flipped = (playerColor == ChessEngine.BLACK)
        boardView.selectedSq = null
        boardView.legalTargets = emptyList()
        clearAiHint()

        layoutTrainingControls.visibility = View.GONE
        cbAiHintGame.visibility = View.VISIBLE
        findViewById<LinearLayout>(R.id.layoutClocksBar).visibility = View.VISIBLE
        findViewById<Button>(R.id.btnResign).visibility = View.VISIBLE
        findViewById<Button>(R.id.btnMic).visibility = View.VISIBLE

        aiHintEnabled = cbAiHintSetup.isChecked
        cbAiHintGame.isChecked = aiHintEnabled
        gameOver = false
        aiThinking = false
        applyTimeConfig(readTimeConfig())
        showGameScreen(true)
        boardView.refreshBoard()
        updateAdvantageUI()
        updateMoveHistoryUI()
        updateStatusUI()
        updateMicButton()
        SoundEffects.playPiecesPour()
        if (clockEnabled) handler.postDelayed(timerRunnable, 1000)

        speak("Offlayn o'yin boshlandi. Siz ${ChessEngine.colorNameUz(playerColor)} donalarda o'ynaysiz.")
        if (engine.turn != playerColor) {
            triggerAiMove()
        } else if (aiHintEnabled) {
            computeAndShowAiHint()
        }
    }

    private fun startOnlineGame(color: Char, tc: TimeConfig?) {
        handler.removeCallbacks(timerRunnable)
        engine.reset()
        isOnline = true
        isTraining = false
        playerColor = color
        boardView.flipped = (playerColor == ChessEngine.BLACK)
        boardView.selectedSq = null
        boardView.legalTargets = emptyList()
        clearAiHint()

        layoutTrainingControls.visibility = View.GONE
        cbAiHintGame.visibility = View.GONE
        findViewById<LinearLayout>(R.id.layoutClocksBar).visibility = View.VISIBLE
        findViewById<Button>(R.id.btnResign).visibility = View.VISIBLE
        findViewById<Button>(R.id.btnMic).visibility = View.VISIBLE

        aiHintEnabled = false
        gameOver = false
        aiThinking = false
        if (tc != null) applyTimeConfig(tc)
        showGameScreen(true)
        boardView.refreshBoard()
        updateAdvantageUI()
        updateMoveHistoryUI()
        updateStatusUI()
        updateMicButton()
        SoundEffects.playPiecesPour()
        if (clockEnabled) handler.postDelayed(timerRunnable, 1000)

        speak("Onlayn o'yin boshlandi. Siz ${ChessEngine.colorNameUz(playerColor)} donalarda o'ynaysiz. Mikrofon faol.")
    }

    private fun clearAiHint() {
        boardView.hintFromSq = null
        boardView.hintToSq = null
        tvAiHint.visibility = View.GONE
        boardView.refreshBoard()
    }

    private fun computeAndShowAiHint() {
        if (isOnline || isTraining || !aiHintEnabled || gameOver || engine.turn != playerColor) return
        tvAiHint.visibility = View.VISIBLE
        tvAiHint.text = "💡 Kompyuter taklifi: optimal yurish qidirilmoqda..."
        val moveCountSnap = engine.history.size

        thread {
            val best = ChessAI.chooseMove(engine, AiLevel.STRONG)
            runOnUiThread {
                if (gameOver || !aiHintEnabled || engine.history.size != moveCountSnap || engine.turn != playerColor) return@runOnUiThread
                if (best != null) {
                    val fromSq = ChessEngine.coordsToSquare(best.fromR, best.fromC).uppercase()
                    val toSq = ChessEngine.coordsToSquare(best.toR, best.toC).uppercase()
                    val piece = engine.getPiece(best.fromR, best.fromC)
                    val pName = piece?.let { ChessEngine.pieceNameUz(it.type) } ?: ""
                    boardView.hintFromSq = SquareCoord(best.fromR, best.fromC)
                    boardView.hintToSq = SquareCoord(best.toR, best.toC)
                    boardView.refreshBoard()
                    val hintText = "💡 Taklif: $pName $fromSq → $toSq"
                    tvAiHint.text = hintText
                    speak("Kompyuter taklifi: $pName ${fromSq[0]} ${fromSq[1]} dan ${toSq[0]} ${toSq[1]} ga")
                }
            }
        }
    }

    private fun handleSquareClick(r: Int, c: Int) {
        if (isTraining && trainingEditMode) {
            showPiecePickerDialog(r, c)
            return
        }

        if (!isTraining && (gameOver || aiThinking || engine.turn != playerColor)) {
            playCue(ToneGenerator.TONE_PROP_NACK)
            speak("Hozir sizning yurish navbatingiz emas")
            return
        }

        val sel = boardView.selectedSq
        if (sel != null) {
            val target = boardView.legalTargets.find { it.toR == r && it.toC == c }
            if (target != null) {
                val rec = engine.makeMove(target.fromR, target.fromC, target.toR, target.toC, target.promotion)
                if (rec != null) handleMoveDone(rec, sendOnline = true)
                return
            }
        }

        val piece = engine.getPiece(r, c)
        val allowedColor = if (isTraining) engine.turn else playerColor
        if (piece != null && piece.color == allowedColor) {
            boardView.selectedSq = SquareCoord(r, c)
            boardView.legalTargets = engine.getLegalMovesFrom(r, c)
            boardView.refreshBoard()
            val sq = ChessEngine.coordsToSquare(r, c).uppercase()
            speak("${sq[0]} ${sq[1]}, ${ChessEngine.pieceNameUz(piece.type)} tanlandi. ${boardView.legalTargets.size} ta yurish mumkin.")
        } else {
            boardView.selectedSq = null
            boardView.legalTargets = emptyList()
            boardView.refreshBoard()
        }
    }

    private fun handleMoveDone(rec: MoveRecord, sendOnline: Boolean) {
        boardView.selectedSq = null
        boardView.legalTargets = emptyList()
        clearAiHint()

        if (!isTraining && clockEnabled) {
            handler.removeCallbacks(timerRunnable)
            if (!rec.status.isOver) handler.postDelayed(timerRunnable, 1000)
        }

        if (!isTraining && clockEnabled && incrementEnabled && incrementSeconds > 0) {
            if (rec.piece.color == ChessEngine.WHITE) {
                whiteMoves++
                if (whiteMoves >= incrementStartMove) whiteTime += incrementSeconds
            } else {
                blackMoves++
                if (blackMoves >= incrementStartMove) blackTime += incrementSeconds
            }
            updateClocksUI()
        }

        if (rec.move.capture != null) {
            SoundEffects.playWoodCapture()
        } else {
            SoundEffects.playWoodMove()
        }
        if (rec.status.inCheck) {
            playCue(ToneGenerator.TONE_PROP_BEEP2)
        }

        boardView.refreshBoard()
        updateAdvantageUI()
        updateMoveHistoryUI()
        if (isTraining) updateTrainingUI() else updateStatusUI()

        val msg = "${ChessEngine.colorNameUz(rec.piece.color)} ${ChessEngine.pieceNameUz(rec.piece.type)} ${rec.fromSq} dan ${rec.toSq} ga yurdi" +
            when {
                rec.status.isCheckmate -> ". Mot! O'yin tugadi!"
                rec.status.inCheck -> ". Shoh!"
                rec.status.isDraw -> ". Durang!"
                else -> ""
            }
        speak(msg)

        if (sendOnline && isOnline) {
            onlineClient.sendMove(rec.move.fromR, rec.move.fromC, rec.move.toR, rec.move.toC, rec.move.promotion)
        }

        if (rec.status.isOver) {
            if (!isTraining) {
                gameOver = true
                handler.removeCallbacks(timerRunnable)
            }
            return
        }

        if (isTraining && !trainingEditMode) {
            runTrainingAnalysis()
        } else if (!isOnline && !isTraining && engine.turn != playerColor) {
            triggerAiMove()
        } else if (!isOnline && !isTraining && engine.turn == playerColor && aiHintEnabled) {
            computeAndShowAiHint()
        }
    }

    private fun triggerAiMove() {
        aiThinking = true
        updateStatusUI()
        thread {
            val move = ChessAI.chooseMove(engine, aiLevel)
            runOnUiThread {
                aiThinking = false
                if (!gameOver && move != null) {
                    engine.makeMove(move.fromR, move.fromC, move.toR, move.toC, move.promotion)?.let {
                        handleMoveDone(it, sendOnline = false)
                    }
                }
            }
        }
    }

    private fun endGame(message: String) {
        gameOver = true
        handler.removeCallbacks(timerRunnable)
        clearAiHint()
        tvStatus.text = message
        speak(message)
    }

    private fun updateAdvantageUI() {
        val adv = ChessAI.evaluateWhiteAdvantage(engine)
        val clamped = adv.coerceIn(-10.0, 10.0)
        val progress = ((clamped + 10.0) / 20.0 * 100.0).toInt().coerceIn(0, 100)
        pbAdvantage.progress = progress

        val formatted = String.format(Locale.US, "%.1f", abs(adv))
        val sideText = when {
            adv > 0.3 -> "Oqlar +$formatted ball ustun"
            adv < -0.3 -> "Qoralar +$formatted ball ustun"
            else -> "Teng (0.0 ball)"
        }
        tvAdvantage.text = "Ustunlik: $sideText"
        tvMoveNumber.text = "Xod: ${engine.fullmoveNumber}"
    }

    private fun formatTime(sec: Int): String = "%02d:%02d".format(sec / 60, sec % 60)

    private fun updateClocksUI() {
        if (!clockEnabled) {
            tvWhiteClock.text = "⬜ Oq: ∞"
            tvBlackClock.text = "⬛ Qora: ∞"
        } else {
            tvWhiteClock.text = "⬜ Oq: ${formatTime(whiteTime)}"
            tvBlackClock.text = "⬛ Qora: ${formatTime(blackTime)}"
            tvWhiteClock.setBackgroundColor(if (engine.turn == ChessEngine.WHITE && !gameOver) 0xFF1E3A8A.toInt() else 0xFF232730.toInt())
            tvBlackClock.setBackgroundColor(if (engine.turn == ChessEngine.BLACK && !gameOver) 0xFF1E3A8A.toInt() else 0xFF232730.toInt())
        }
    }

    private fun updateStatusUI() {
        val st = engine.getGameStatus()
        tvStatus.text = when {
            st.isCheckmate -> "Mot! ${ChessEngine.colorNameUz(st.winner ?: ChessEngine.WHITE).uppercase()} g'alaba qozondi!"
            st.isDraw -> "Durang!"
            aiThinking -> "Kompyuter o'ylamoqda..."
            else -> "Navbat: ${ChessEngine.colorNameUz(engine.turn).uppercase()}" + if (st.inCheck) " (SHOH!)" else ""
        }
    }

    private fun updateMoveHistoryUI() {
        val sb = StringBuilder("Yurishlar tarixi:\n")
        for (i in engine.history.indices step 2) {
            val w = engine.history[i].san
            val b = engine.history.getOrNull(i + 1)?.san ?: ""
            sb.append("${i / 2 + 1}. $w  $b\n")
        }
        tvMoveHistory.text = sb.toString()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerRunnable)
        tts?.shutdown()
        toneGen?.release()
        SoundEffects.release()
        onlineClient.disconnect()
        super.onDestroy()
    }
}
