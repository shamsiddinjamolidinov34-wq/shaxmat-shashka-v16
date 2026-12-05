package uz.shaxmat.accessible

import kotlin.math.max
import kotlin.random.Random

enum class AiLevel {
    STRONG,   // 1. Kuchli kompyuter (Grossmeyster darajasi: NMP + Aspiration + LMR + TT + Opening Book)
    AMATEUR,  // 2. Havoskor kompyuter
    BEGINNER  // 3. O'rganuvchi kompyuter
}

data class MoveAnalysis(val move: Move, val scorePawns: Double)

object ChessAI {
    private const val INF = 1_000_000
    private const val MATE_SCORE = 900_000

    private fun pieceValue(type: Char): Int = when (type) {
        'p' -> 100
        'n' -> 320
        'b' -> 335
        'r' -> 500
        'q' -> 920
        'k' -> 20000
        else -> 0
    }

    private val pawnTable = arrayOf(
        intArrayOf(0,  0,  0,  0,  0,  0,  0,  0),
        intArrayOf(55, 55, 55, 60, 60, 55, 55, 55),
        intArrayOf(15, 15, 25, 38, 38, 25, 15, 15),
        intArrayOf(8,  8, 16, 32, 32, 16,  8,  8),
        intArrayOf(2,  4, 12, 28, 28, 12,  4,  2),
        intArrayOf(4, -4,-10,  2,  2,-10, -4,  4),
        intArrayOf(6, 12, 12,-24,-24, 12, 12,  6),
        intArrayOf(0,  0,  0,  0,  0,  0,  0,  0)
    )

    private val knightTable = arrayOf(
        intArrayOf(-50,-40,-30,-30,-30,-30,-40,-50),
        intArrayOf(-40,-20,  0,  5,  5,  0,-20,-40),
        intArrayOf(-30,  5, 14, 18, 18, 14,  5,-30),
        intArrayOf(-30,  8, 18, 24, 24, 18,  8,-30),
        intArrayOf(-30,  4, 18, 24, 24, 18,  4,-30),
        intArrayOf(-30,  6, 14, 18, 18, 14,  6,-30),
        intArrayOf(-40,-20,  0,  6,  6,  0,-20,-40),
        intArrayOf(-50,-40,-30,-30,-30,-30,-40,-50)
    )

    private val bishopTable = arrayOf(
        intArrayOf(-20,-10,-10,-10,-10,-10,-10,-20),
        intArrayOf(-10,  5,  0,  0,  0,  0,  5,-10),
        intArrayOf(-10, 10, 10, 12, 12, 10, 10,-10),
        intArrayOf(-10,  2, 12, 14, 14, 12,  2,-10),
        intArrayOf(-10,  6, 10, 14, 14, 10,  6,-10),
        intArrayOf(-10, 10, 12, 10, 10, 12, 10,-10),
        intArrayOf(-10,  8,  0,  0,  0,  0,  8,-10),
        intArrayOf(-20,-10,-10,-10,-10,-10,-10,-20)
    )

    private val rookTable = arrayOf(
        intArrayOf(0,  0,  4,  6,  6,  4,  0,  0),
        intArrayOf(12, 18, 18, 18, 18, 18, 18, 12),
        intArrayOf(-5,  0,  0,  0,  0,  0,  0, -5),
        intArrayOf(-5,  0,  0,  0,  0,  0,  0, -5),
        intArrayOf(-5,  0,  0,  0,  0,  0,  0, -5),
        intArrayOf(-5,  0,  0,  0,  0,  0,  0, -5),
        intArrayOf(-5,  0,  0,  4,  4,  0,  0, -5),
        intArrayOf(0,  0,  4, 10, 10,  4,  0,  0)
    )

    private val queenTable = arrayOf(
        intArrayOf(-20,-10,-10, -5, -5,-10,-10,-20),
        intArrayOf(-10,  0,  0,  0,  0,  0,  0,-10),
        intArrayOf(-10,  0,  6,  6,  6,  6,  0,-10),
        intArrayOf(-5,   0,  6,  8,  8,  6,  0, -5),
        intArrayOf(0,    0,  6,  8,  8,  6,  0, -5),
        intArrayOf(-10,  6,  6,  6,  6,  6,  0,-10),
        intArrayOf(-10,  0,  6,  0,  0,  0,  0,-10),
        intArrayOf(-20,-10,-10, -5, -5,-10,-10,-20)
    )

    private val kingMidTable = arrayOf(
        intArrayOf(-30,-40,-40,-50,-50,-40,-40,-30),
        intArrayOf(-30,-40,-40,-50,-50,-40,-40,-30),
        intArrayOf(-30,-40,-40,-50,-50,-40,-40,-30),
        intArrayOf(-30,-40,-40,-50,-50,-40,-40,-30),
        intArrayOf(-20,-30,-30,-40,-40,-30,-30,-20),
        intArrayOf(-10,-20,-20,-20,-20,-20,-20,-10),
        intArrayOf(15,  15, -5,-10,-10, -5, 15, 15),
        intArrayOf(20,  35, 15, -5,  0, 10, 35, 20)
    )

    private val kingEndTable = arrayOf(
        intArrayOf(-50,-35,-25,-15,-15,-25,-35,-50),
        intArrayOf(-30,-15,  0, 10, 10,  0,-15,-30),
        intArrayOf(-25,  0, 20, 30, 30, 20,  0,-25),
        intArrayOf(-20,  5, 30, 42, 42, 30,  5,-20),
        intArrayOf(-20,  5, 30, 42, 42, 30,  5,-20),
        intArrayOf(-25,  0, 20, 30, 30, 20,  0,-25),
        intArrayOf(-30,-15,  0, 10, 10,  0,-15,-30),
        intArrayOf(-50,-35,-25,-15,-15,-25,-35,-50)
    )

    private val openingBook: Map<String, List<String>> = mapOf(
        "" to listOf("e2e4", "d2d4", "c2c4", "g1f3"),
        "e2e4" to listOf("c7c5", "e7e5", "e7e6", "c7c6"),
        "d2d4" to listOf("g8f6", "d7d5", "e7e6"),
        "e2e4 e7e5" to listOf("g1f3", "f1c4"),
        "e2e4 e7e5 g1f3" to listOf("b8c6", "g8f6"),
        "e2e4 e7e5 g1f3 b8c6" to listOf("f1b5", "f1c4", "d2d4"),
        "e2e4 c7c5" to listOf("g1f3", "b1c3"),
        "e2e4 c7c5 g1f3" to listOf("d7d6", "b8c6", "e7e6"),
        "e2e4 c7c5 g1f3 d7d6" to listOf("d2d4"),
        "d2d4 d7d5" to listOf("c2c4", "g1f3"),
        "d2d4 d7d5 c2c4" to listOf("e7e6", "c7c6"),
        "d2d4 g8f6" to listOf("c2c4", "g1f3"),
        "d2d4 g8f6 c2c4" to listOf("e7e6", "g7g6", "c7c5")
    )

    private const val TT_EXACT = 0
    private const val TT_LOWER = 1
    private const val TT_UPPER = 2

    private data class TTEntry(val key: Long, val depth: Int, val score: Int, val flag: Int, val bestUci: String?)

    private val zobristPiece = Array(12) { LongArray(64) { Random(1337L + it * 97).nextLong() } }
    private val zobristTurn = 0x5A5A5A5A5A5A5A5AL

    private fun pieceIndex(p: Piece): Int {
        val base = when (p.type) {
            'p' -> 0; 'n' -> 1; 'b' -> 2; 'r' -> 3; 'q' -> 4; else -> 5
        }
        return if (p.color == ChessEngine.WHITE) base else base + 6
    }

    private fun computeHash(engine: ChessEngine): Long {
        var h = 0L
        for (r in 0..7) for (c in 0..7) {
            val p = engine.board[r][c] ?: continue
            h = h xor zobristPiece[pieceIndex(p)][r * 8 + c]
        }
        if (engine.turn == ChessEngine.BLACK) h = h xor zobristTurn
        return h
    }

    private fun moveUci(m: Move): String =
        ChessEngine.coordsToSquare(m.fromR, m.fromC) +
            ChessEngine.coordsToSquare(m.toR, m.toC) +
            (m.promotion?.toString() ?: "")

    fun evaluateWhiteAdvantage(engine: ChessEngine): Double {
        return evaluateWhiteScore(engine) / 100.0
    }

    private fun evaluateWhiteScore(engine: ChessEngine): Int {
        var score = 0
        var nonPawnMat = 0
        var wBishops = 0
        var bBishops = 0
        val wPawnFiles = IntArray(8)
        val bPawnFiles = IntArray(8)

        for (r in 0..7) for (c in 0..7) {
            val p = engine.board[r][c] ?: continue
            if (p.type != 'p' && p.type != 'k') nonPawnMat += pieceValue(p.type)
            if (p.type == 'b') {
                if (p.color == ChessEngine.WHITE) wBishops++ else bBishops++
            }
            if (p.type == 'p') {
                if (p.color == ChessEngine.WHITE) wPawnFiles[c]++ else bPawnFiles[c]++
            }
        }
        val isEndgame = nonPawnMat <= 2500

        for (r in 0..7) {
            for (c in 0..7) {
                val p = engine.board[r][c] ?: continue
                val pstRow = if (p.color == ChessEngine.WHITE) r else 7 - r
                var pos = when (p.type) {
                    'p' -> pawnTable[pstRow][c]
                    'n' -> knightTable[pstRow][c]
                    'b' -> bishopTable[pstRow][c]
                    'r' -> rookTable[pstRow][c]
                    'q' -> queenTable[pstRow][c]
                    'k' -> (if (isEndgame) kingEndTable else kingMidTable)[pstRow][c]
                    else -> 0
                }

                // King pawn shield in middlegame
                if (p.type == 'k' && !isEndgame) {
                    val shieldRow = if (p.color == ChessEngine.WHITE) r - 1 else r + 1
                    if (shieldRow in 0..7) {
                        for (dc in -1..1) {
                            val nc = c + dc
                            if (nc in 0..7) {
                                val sp = engine.board[shieldRow][nc]
                                if (sp != null && sp.color == p.color && sp.type == 'p') pos += 14
                            }
                        }
                    }
                }

                if (p.type == 'r') {
                    val ownPawns = if (p.color == ChessEngine.WHITE) wPawnFiles[c] else bPawnFiles[c]
                    val oppPawns = if (p.color == ChessEngine.WHITE) bPawnFiles[c] else wPawnFiles[c]
                    if (ownPawns == 0 && oppPawns == 0) pos += 24
                    else if (ownPawns == 0) pos += 12
                    if ((p.color == ChessEngine.WHITE && r == 1) || (p.color == ChessEngine.BLACK && r == 6)) {
                        pos += 26
                    }
                }

                if (p.type == 'p') {
                    val oppFiles = if (p.color == ChessEngine.WHITE) bPawnFiles else wPawnFiles
                    val hasBlocker = oppFiles[c] > 0 ||
                        (c > 0 && oppFiles[c - 1] > 0) ||
                        (c < 7 && oppFiles[c + 1] > 0)
                    if (!hasBlocker) {
                        val adv = if (p.color == ChessEngine.WHITE) 6 - r else r - 1
                        pos += 15 + adv * 12
                    }
                    val ownFiles = if (p.color == ChessEngine.WHITE) wPawnFiles else bPawnFiles
                    if (ownFiles[c] > 1) pos -= 12
                }

                val total = pieceValue(p.type) + pos
                score += if (p.color == ChessEngine.WHITE) total else -total
            }
        }

        if (wBishops >= 2) score += 35
        if (bBishops >= 2) score -= 35

        for ((r, c) in arrayOf(3 to 3, 3 to 4, 4 to 3, 4 to 4)) {
            val p = engine.board[r][c] ?: continue
            score += if (p.color == ChessEngine.WHITE) 16 else -16
        }

        return score
    }

    private fun evaluate(engine: ChessEngine): Int {
        val wScore = evaluateWhiteScore(engine)
        return if (engine.turn == ChessEngine.WHITE) wScore else -wScore
    }

    private fun orderMoves(
        engine: ChessEngine,
        moves: List<Move>,
        ttBestUci: String?,
        killer1: String?,
        killer2: String?
    ): List<Move> {
        return moves.sortedByDescending { m ->
            val uci = moveUci(m)
            when {
                uci == ttBestUci -> 10_000_000
                m.capture != null -> {
                    val attacker = engine.board[m.fromR][m.fromC]
                    1_000_000 + 10 * pieceValue(m.capture.type) - (attacker?.let { pieceValue(it.type) } ?: 0)
                }
                m.promotion != null -> 900_000 + pieceValue(m.promotion)
                uci == killer1 -> 500_000
                uci == killer2 -> 400_000
                m.isCastle != null -> 300_000
                else -> 0
            }
        }
    }

    private fun quiescence(engine: ChessEngine, alphaIn: Int, beta: Int, deadline: Long, qDepth: Int): Int {
        if (qDepth >= 6 || System.currentTimeMillis() > deadline) return evaluate(engine)
        var alpha = alphaIn
        val standPat = evaluate(engine)
        if (standPat >= beta) return beta
        if (alpha < standPat) alpha = standPat

        val captures = orderMoves(
            engine,
            engine.generateLegalMoves(engine.turn).filter { it.capture != null || it.promotion != null },
            null, null, null
        )
        for (m in captures) {
            val snap = engine.makeRawMove(m)
            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
            val score = -quiescence(engine, -beta, -alpha, deadline, qDepth + 1)
            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
            engine.undoRawMove(m, snap)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    private fun alphaBeta(
        engine: ChessEngine,
        depth: Int,
        ply: Int,
        alphaIn: Int,
        beta: Int,
        deadline: Long,
        tt: MutableMap<Long, TTEntry>,
        killers: Array<Array<String?>>,
        allowNull: Boolean = true
    ): Pair<Int, Boolean> {
        if (System.currentTimeMillis() > deadline) return evaluate(engine) to true

        val key = computeHash(engine)
        val ttEntry = tt[key]
        if (ttEntry != null && ttEntry.depth >= depth) {
            when (ttEntry.flag) {
                TT_EXACT -> return ttEntry.score to false
                TT_LOWER -> if (ttEntry.score >= beta) return ttEntry.score to false
                TT_UPPER -> if (ttEntry.score <= alphaIn) return ttEntry.score to false
            }
        }

        val legal = engine.generateLegalMoves(engine.turn)
        if (legal.isEmpty()) {
            return (if (engine.inCheck(engine.turn)) -MATE_SCORE + ply else 0) to false
        }
        if (depth <= 0) {
            return quiescence(engine, alphaIn, beta, deadline, 0) to false
        }

        val inCheck = engine.inCheck(engine.turn)

        // Null-Move Pruning (NMP) for +1.5-2 ply tactical depth
        if (allowNull && !inCheck && depth >= 3 && ply > 0) {
            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
            val (nullScore, nullTo) = alphaBeta(
                engine, depth - 1 - 2, ply + 1, -beta, -beta + 1, deadline, tt, killers, allowNull = false
            )
            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
            if (nullTo) return evaluate(engine) to true
            if (-nullScore >= beta) return beta to false
        }

        val extDepth = if (inCheck && ply < 12) depth + 1 else depth
        val k1 = if (ply < killers.size) killers[ply][0] else null
        val k2 = if (ply < killers.size) killers[ply][1] else null
        val ordered = orderMoves(engine, legal, ttEntry?.bestUci, k1, k2)

        var alpha = alphaIn
        var bestScore = -INF
        var bestUci: String? = null
        var flag = TT_UPPER

        for ((idx, m) in ordered.withIndex()) {
            val snap = engine.makeRawMove(m)
            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE

            val isQuiet = m.capture == null && m.promotion == null && !inCheck
            var reduction = 0
            if (idx >= 4 && extDepth >= 3 && isQuiet) reduction = 1

            var (childScore, timedOut) = alphaBeta(
                engine, extDepth - 1 - reduction, ply + 1, -beta, -alpha, deadline, tt, killers, true
            )
            var score = -childScore

            if (!timedOut && reduction > 0 && score > alpha) {
                val reSearch = alphaBeta(
                    engine, extDepth - 1, ply + 1, -beta, -alpha, deadline, tt, killers, true
                )
                timedOut = reSearch.second
                score = -reSearch.first
            }

            engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
            engine.undoRawMove(m, snap)

            if (timedOut) return bestScore to true

            if (score > bestScore) {
                bestScore = score
                bestUci = moveUci(m)
            }
            if (score > alpha) {
                alpha = score
                flag = TT_EXACT
            }
            if (alpha >= beta) {
                flag = TT_LOWER
                if (m.capture == null && ply < killers.size) {
                    val uci = moveUci(m)
                    if (killers[ply][0] != uci) {
                        killers[ply][1] = killers[ply][0]
                        killers[ply][0] = uci
                    }
                }
                break
            }
        }

        if (tt.size > 75_000) tt.clear()
        tt[key] = TTEntry(key, depth, bestScore, flag, bestUci)
        return bestScore to false
    }

    fun analyzeTopMoves(engine: ChessEngine, count: Int = 3, budgetMs: Long = 1600): List<MoveAnalysis> {
        val legal = engine.generateLegalMoves(engine.turn)
        if (legal.isEmpty()) return emptyList()

        val deadline = System.currentTimeMillis() + budgetMs
        val tt = mutableMapOf<Long, TTEntry>()
        val killers = Array(24) { arrayOfNulls<String>(2) }
        var scoredList = legal.map { MoveAnalysis(it, 0.0) }

        for (depth in 1..5) {
            val current = mutableListOf<MoveAnalysis>()
            var timedOut = false
            for (item in scoredList) {
                val m = item.move
                val snap = engine.makeRawMove(m)
                engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                val (s, to) = alphaBeta(engine, depth - 1, 1, -INF, INF, deadline, tt, killers)
                engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                engine.undoRawMove(m, snap)
                if (to) { timedOut = true; break }
                current.add(MoveAnalysis(m, (-s) / 100.0))
            }
            if (!timedOut && current.isNotEmpty()) {
                scoredList = current.sortedByDescending { it.scorePawns }
            } else {
                break
            }
        }
        return scoredList.take(count)
    }

    fun chooseMove(engine: ChessEngine, level: AiLevel): Move? {
        val legal = engine.generateLegalMoves(engine.turn)
        if (legal.isEmpty()) return null

        if (level == AiLevel.STRONG && engine.history.size <= 8) {
            val line = engine.history.joinToString(" ") { it.uci }
            val candidates = openingBook[line]
            if (!candidates.isNullOrEmpty()) {
                val pickUci = candidates[Random.nextInt(candidates.size)]
                val bookMove = legal.find { moveUci(it) == pickUci }
                if (bookMove != null) return bookMove
            }
        }

        return when (level) {
            AiLevel.BEGINNER -> {
                val scored = legal.map { m ->
                    val snap = engine.makeRawMove(m)
                    engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                    val s = -evaluate(engine) + Random.nextInt(-85, 86)
                    engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                    engine.undoRawMove(m, snap)
                    m to s
                }.sortedByDescending { it.second }
                val pool = scored.take(minOf(4, scored.size))
                pool[Random.nextInt(pool.size)].first
            }

            AiLevel.AMATEUR -> {
                val deadline = System.currentTimeMillis() + 800
                val tt = mutableMapOf<Long, TTEntry>()
                val killers = Array(16) { arrayOfNulls<String>(2) }
                val scored = orderMoves(engine, legal, null, null, null).map { m ->
                    val snap = engine.makeRawMove(m)
                    engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                    val (s, _) = alphaBeta(engine, 2, 1, -INF, INF, deadline, tt, killers)
                    engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                    engine.undoRawMove(m, snap)
                    m to (-s + Random.nextInt(-10, 11))
                }.sortedByDescending { it.second }
                scored.first().first
            }

            AiLevel.STRONG -> {
                val deadline = System.currentTimeMillis() + 2800
                val tt = mutableMapOf<Long, TTEntry>()
                val killers = Array(28) { arrayOfNulls<String>(2) }
                var bestMove = legal.first()
                var bestUci: String? = null
                var prevScore = 0

                for (depth in 1..7) {
                    var currentBest: Move? = null
                    var currentBestScore = -INF
                    var timedOut = false
                    val ordered = orderMoves(engine, legal, bestUci, null, null)

                    // Aspiration window around prevScore for depth >= 3
                    val window = if (depth >= 3) 65 else INF
                    var alpha = if (window == INF) -INF else prevScore - window
                    var beta = if (window == INF) INF else prevScore + window

                    for (m in ordered) {
                        val snap = engine.makeRawMove(m)
                        engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                        var (s, to) = alphaBeta(engine, depth - 1, 1, -beta, -alpha, deadline, tt, killers)
                        var score = -s
                        if (!to && window != INF && (score <= alpha || score >= beta)) {
                            val full = alphaBeta(engine, depth - 1, 1, -INF, INF, deadline, tt, killers)
                            to = full.second
                            score = -full.first
                        }
                        engine.turn = if (engine.turn == ChessEngine.WHITE) ChessEngine.BLACK else ChessEngine.WHITE
                        engine.undoRawMove(m, snap)

                        if (to) {
                            timedOut = true
                            break
                        }
                        if (score > currentBestScore) {
                            currentBestScore = score
                            currentBest = m
                        }
                        if (score > alpha) alpha = score
                    }
                    if (!timedOut && currentBest != null) {
                        bestMove = currentBest
                        bestUci = moveUci(bestMove)
                        prevScore = currentBestScore
                        if (currentBestScore >= MATE_SCORE - 100) break
                    } else {
                        break
                    }
                }
                bestMove
            }
        }
    }
}
