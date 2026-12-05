package uz.shaxmat.accessible

data class Piece(val color: Char, val type: Char)

data class SquareCoord(val r: Int, val c: Int)

data class Move(
    val fromR: Int,
    val fromC: Int,
    val toR: Int,
    val toC: Int,
    val capture: Piece? = null,
    val promotion: Char? = null,
    val isEnPassant: Boolean = false,
    val isCastle: Char? = null,
    val isDoublePawn: Boolean = false
)

data class GameStatus(
    val isOver: Boolean = false,
    val isCheckmate: Boolean = false,
    val isDraw: Boolean = false,
    val winner: Char? = null,
    val inCheck: Boolean = false
)

data class MoveRecord(
    val move: Move,
    val piece: Piece,
    val san: String,
    val uci: String,
    val fromSq: String,
    val toSq: String,
    val status: GameStatus
)

class ChessEngine {
    companion object {
        const val WHITE = 'w'
        const val BLACK = 'b'
        val FILES = charArrayOf('a', 'b', 'c', 'd', 'e', 'f', 'g', 'h')
        val RANKS = charArrayOf('8', '7', '6', '5', '4', '3', '2', '1')

        fun coordsToSquare(r: Int, c: Int): String {
            if (r !in 0..7 || c !in 0..7) return ""
            return "${FILES[c]}${RANKS[r]}"
        }

        fun squareToCoords(sq: String): SquareCoord? {
            if (sq.length != 2) return null
            val c = FILES.indexOf(sq[0].lowercaseChar())
            val r = RANKS.indexOf(sq[1])
            if (c == -1 || r == -1) return null
            return SquareCoord(r, c)
        }

        fun pieceNameUz(type: Char): String = when (type) {
            'p' -> "piyoda"
            'n' -> "ot"
            'b' -> "fil"
            'r' -> "rux"
            'q' -> "farzin"
            'k' -> "shoh"
            else -> ""
        }

        fun colorNameUz(color: Char): String = if (color == WHITE) "oq" else "qora"
    }

    val board: Array<Array<Piece?>> = Array(8) { arrayOfNulls<Piece>(8) }
    var turn: Char = WHITE
    private var wCastleK = true
    private var wCastleQ = true
    private var bCastleK = true
    private var bCastleQ = true
    private var enPassant: SquareCoord? = null
    private var halfmoveClock = 0
    var fullmoveNumber = 1
    val history = mutableListOf<MoveRecord>()
    private val undoStack = mutableListOf<Snapshot>()
    private val positionCounts = mutableMapOf<String, Int>()

    init {
        reset()
    }

    fun reset() {
        for (r in 0..7) for (c in 0..7) board[r][c] = null
        val backRank = charArrayOf('r', 'n', 'b', 'q', 'k', 'b', 'n', 'r')
        for (c in 0..7) {
            board[0][c] = Piece(BLACK, backRank[c])
            board[1][c] = Piece(BLACK, 'p')
            board[6][c] = Piece(WHITE, 'p')
            board[7][c] = Piece(WHITE, backRank[c])
        }
        turn = WHITE
        wCastleK = true
        wCastleQ = true
        bCastleK = true
        bCastleQ = true
        enPassant = null
        halfmoveClock = 0
        fullmoveNumber = 1
        history.clear()
        undoStack.clear()
        positionCounts.clear()
        recordPosition()
    }

    fun clearBoard() {
        for (r in 0..7) for (c in 0..7) board[r][c] = null
        turn = WHITE
        wCastleK = false
        wCastleQ = false
        bCastleK = false
        bCastleQ = false
        enPassant = null
        halfmoveClock = 0
        fullmoveNumber = 1
        history.clear()
        undoStack.clear()
        positionCounts.clear()
    }

    fun setPiece(r: Int, c: Int, piece: Piece?) {
        if (r in 0..7 && c in 0..7) {
            board[r][c] = piece
        }
    }

    fun getPiece(r: Int, c: Int): Piece? = if (r in 0..7 && c in 0..7) board[r][c] else null

    private fun positionKey(): String {
        val sb = StringBuilder()
        for (r in 0..7) {
            var empty = 0
            for (c in 0..7) {
                val p = board[r][c]
                if (p == null) {
                    empty++
                } else {
                    if (empty > 0) { sb.append(empty); empty = 0 }
                    sb.append(if (p.color == WHITE) p.type.uppercaseChar() else p.type)
                }
            }
            if (empty > 0) sb.append(empty)
            if (r < 7) sb.append('/')
        }
        sb.append(' ').append(turn).append(' ')
        if (wCastleK) sb.append('K')
        if (wCastleQ) sb.append('Q')
        if (bCastleK) sb.append('k')
        if (bCastleQ) sb.append('q')
        sb.append(' ').append(enPassant?.let { coordsToSquare(it.r, it.c) } ?: "-")
        return sb.toString()
    }

    private fun recordPosition() {
        val k = positionKey()
        positionCounts[k] = (positionCounts[k] ?: 0) + 1
    }

    private fun findKing(color: Char): SquareCoord? {
        for (r in 0..7) for (c in 0..7) {
            val p = board[r][c]
            if (p != null && p.color == color && p.type == 'k') return SquareCoord(r, c)
        }
        return null
    }

    fun isSquareAttacked(r: Int, c: Int, byColor: Char): Boolean {
        val pawnDir = if (byColor == WHITE) 1 else -1
        val pr = r + pawnDir
        if (pr in 0..7) {
            if (c - 1 >= 0 && board[pr][c - 1]?.let { it.color == byColor && it.type == 'p' } == true) return true
            if (c + 1 <= 7 && board[pr][c + 1]?.let { it.color == byColor && it.type == 'p' } == true) return true
        }
        val kOffsets = arrayOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
        for ((dr, dc) in kOffsets) {
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && board[nr][nc]?.let { it.color == byColor && it.type == 'n' } == true) return true
        }
        for (dr in -1..1) for (dc in -1..1) {
            if (dr == 0 && dc == 0) continue
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && board[nr][nc]?.let { it.color == byColor && it.type == 'k' } == true) return true
        }
        val ortho = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        for ((dr, dc) in ortho) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val p = board[nr][nc]
                if (p != null) {
                    if (p.color == byColor && (p.type == 'r' || p.type == 'q')) return true
                    break
                }
                nr += dr; nc += dc
            }
        }
        val diag = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
        for ((dr, dc) in diag) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val p = board[nr][nc]
                if (p != null) {
                    if (p.color == byColor && (p.type == 'b' || p.type == 'q')) return true
                    break
                }
                nr += dr; nc += dc
            }
        }
        return false
    }

    fun inCheck(color: Char = turn): Boolean {
        val king = findKing(color) ?: return false
        val opp = if (color == WHITE) BLACK else WHITE
        return isSquareAttacked(king.r, king.c, opp)
    }

    private fun generatePseudoLegalMoves(color: Char = turn): MutableList<Move> {
        val moves = mutableListOf<Move>()
        val opp = if (color == WHITE) BLACK else WHITE
        for (r in 0..7) for (c in 0..7) {
            val p = board[r][c] ?: continue
            if (p.color != color) continue
            when (p.type) {
                'p' -> {
                    val dir = if (color == WHITE) -1 else 1
                    val startRow = if (color == WHITE) 6 else 1
                    val promoRow = if (color == WHITE) 0 else 7
                    if (r + dir in 0..7 && board[r + dir][c] == null) {
                        if (r + dir == promoRow) {
                            for (pr in charArrayOf('q', 'r', 'b', 'n')) moves.add(Move(r, c, r + dir, c, promotion = pr))
                        } else {
                            moves.add(Move(r, c, r + dir, c))
                            if (r == startRow && board[r + 2 * dir][c] == null) {
                                moves.add(Move(r, c, r + 2 * dir, c, isDoublePawn = true))
                            }
                        }
                    }
                    for (dc in intArrayOf(-1, 1)) {
                        val nr = r + dir; val nc = c + dc
                        if (nr !in 0..7 || nc !in 0..7) continue
                        val target = board[nr][nc]
                        if (target != null && target.color == opp) {
                            if (nr == promoRow) {
                                for (pr in charArrayOf('q', 'r', 'b', 'n')) moves.add(Move(r, c, nr, nc, capture = target, promotion = pr))
                            } else {
                                moves.add(Move(r, c, nr, nc, capture = target))
                            }
                        } else if (enPassant?.r == nr && enPassant?.c == nc) {
                            moves.add(Move(r, c, nr, nc, capture = Piece(opp, 'p'), isEnPassant = true))
                        }
                    }
                }
                'n' -> {
                    val offsets = arrayOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
                    for ((dr, dc) in offsets) {
                        val nr = r + dr; val nc = c + dc
                        if (nr !in 0..7 || nc !in 0..7) continue
                        val t = board[nr][nc]
                        if (t == null || t.color == opp) moves.add(Move(r, c, nr, nc, capture = t))
                    }
                }
                'b', 'r', 'q' -> {
                    val dirs = mutableListOf<Pair<Int, Int>>()
                    if (p.type == 'b' || p.type == 'q') dirs.addAll(listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1))
                    if (p.type == 'r' || p.type == 'q') dirs.addAll(listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1))
                    for ((dr, dc) in dirs) {
                        var nr = r + dr; var nc = c + dc
                        while (nr in 0..7 && nc in 0..7) {
                            val t = board[nr][nc]
                            if (t == null) {
                                moves.add(Move(r, c, nr, nc))
                            } else {
                                if (t.color == opp) moves.add(Move(r, c, nr, nc, capture = t))
                                break
                            }
                            nr += dr; nc += dc
                        }
                    }
                }
                'k' -> {
                    for (dr in -1..1) for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nr = r + dr; val nc = c + dc
                        if (nr !in 0..7 || nc !in 0..7) continue
                        val t = board[nr][nc]
                        if (t == null || t.color == opp) moves.add(Move(r, c, nr, nc, capture = t))
                    }
                    val home = if (color == WHITE) 7 else 0
                    if (r == home && c == 4 && !isSquareAttacked(home, 4, opp)) {
                        val canK = if (color == WHITE) wCastleK else bCastleK
                        val canQ = if (color == WHITE) wCastleQ else bCastleQ
                        if (canK && board[home][5] == null && board[home][6] == null &&
                            board[home][7]?.let { it.type == 'r' && it.color == color } == true &&
                            !isSquareAttacked(home, 5, opp) && !isSquareAttacked(home, 6, opp)
                        ) moves.add(Move(home, 4, home, 6, isCastle = 'K'))
                        if (canQ && board[home][3] == null && board[home][2] == null && board[home][1] == null &&
                            board[home][0]?.let { it.type == 'r' && it.color == color } == true &&
                            !isSquareAttacked(home, 3, opp) && !isSquareAttacked(home, 2, opp)
                        ) moves.add(Move(home, 4, home, 2, isCastle = 'Q'))
                    }
                }
            }
        }
        return moves
    }

    data class Snapshot(
        val captured: Piece?,
        val ep: SquareCoord?,
        val wk: Boolean,
        val wq: Boolean,
        val bk: Boolean,
        val bq: Boolean,
        val halfmove: Int,
        val epCaptured: Piece?
    )

    fun makeRawMove(m: Move): Snapshot {
        val snap = Snapshot(board[m.toR][m.toC], enPassant, wCastleK, wCastleQ, bCastleK, bCastleQ, halfmoveClock, null)
        val moving = board[m.fromR][m.fromC]!!
        board[m.toR][m.toC] = if (m.promotion != null) Piece(moving.color, m.promotion) else moving
        board[m.fromR][m.fromC] = null

        var epCap: Piece? = null
        if (m.isEnPassant) {
            val epRow = if (moving.color == WHITE) m.toR + 1 else m.toR - 1
            epCap = board[epRow][m.toC]
            board[epRow][m.toC] = null
        }

        if (m.isCastle == 'K') {
            board[m.fromR][5] = board[m.fromR][7]
            board[m.fromR][7] = null
        } else if (m.isCastle == 'Q') {
            board[m.fromR][3] = board[m.fromR][0]
            board[m.fromR][0] = null
        }

        if (moving.type == 'k') {
            if (moving.color == WHITE) { wCastleK = false; wCastleQ = false } else { bCastleK = false; bCastleQ = false }
        }
        if (moving.type == 'r') {
            if (m.fromR == 7 && m.fromC == 0) wCastleQ = false
            if (m.fromR == 7 && m.fromC == 7) wCastleK = false
            if (m.fromR == 0 && m.fromC == 0) bCastleQ = false
            if (m.fromR == 0 && m.fromC == 7) bCastleK = false
        }
        if (snap.captured?.type == 'r') {
            if (m.toR == 7 && m.toC == 0) wCastleQ = false
            if (m.toR == 7 && m.toC == 7) wCastleK = false
            if (m.toR == 0 && m.toC == 0) bCastleQ = false
            if (m.toR == 0 && m.toC == 7) bCastleK = false
        }

        enPassant = if (m.isDoublePawn) {
            val dir = if (moving.color == WHITE) -1 else 1
            SquareCoord(m.fromR + dir, m.fromC)
        } else null

        halfmoveClock = if (moving.type == 'p' || m.capture != null) 0 else halfmoveClock + 1
        return snap.copy(epCaptured = epCap)
    }

    fun undoRawMove(m: Move, snap: Snapshot) {
        val moved = board[m.toR][m.toC]!!
        val orig = if (m.promotion != null) Piece(moved.color, 'p') else moved
        board[m.fromR][m.fromC] = orig
        board[m.toR][m.toC] = snap.captured

        if (m.isEnPassant) {
            val epRow = if (orig.color == WHITE) m.toR + 1 else m.toR - 1
            board[epRow][m.toC] = snap.epCaptured
        }
        if (m.isCastle == 'K') {
            board[m.fromR][7] = board[m.fromR][5]
            board[m.fromR][5] = null
        } else if (m.isCastle == 'Q') {
            board[m.fromR][0] = board[m.fromR][3]
            board[m.fromR][3] = null
        }
        enPassant = snap.ep
        wCastleK = snap.wk; wCastleQ = snap.wq
        bCastleK = snap.bk; bCastleQ = snap.bq
        halfmoveClock = snap.halfmove
    }

    fun generateLegalMoves(color: Char = turn): List<Move> {
        val pseudo = generatePseudoLegalMoves(color)
        val legal = mutableListOf<Move>()
        for (m in pseudo) {
            val snap = makeRawMove(m)
            if (!inCheck(color)) legal.add(m)
            undoRawMove(m, snap)
        }
        return legal
    }

    fun getLegalMovesFrom(r: Int, c: Int): List<Move> =
        generateLegalMoves(turn).filter { it.fromR == r && it.fromC == c }

    fun makeMove(fromR: Int, fromC: Int, toR: Int, toC: Int, promotion: Char? = null): MoveRecord? {
        val legal = generateLegalMoves(turn)
        val match = legal.find {
            it.fromR == fromR && it.fromC == fromC && it.toR == toR && it.toC == toC &&
                (promotion == null || it.promotion == promotion)
        } ?: return null

        val moving = board[match.fromR][match.fromC]!!
        val sanBase = computeSAN(match, legal, moving)
        val fromSq = coordsToSquare(match.fromR, match.fromC)
        val toSq = coordsToSquare(match.toR, match.toC)
        val uci = fromSq + toSq + (match.promotion?.toString() ?: "")

        val snap = makeRawMove(match)
        undoStack.add(snap)
        if (turn == BLACK) fullmoveNumber++
        turn = if (turn == WHITE) BLACK else WHITE
        recordPosition()

        val status = getGameStatus()
        val fullSan = sanBase + when {
            status.isCheckmate -> "#"
            status.inCheck -> "+"
            else -> ""
        }
        val rec = MoveRecord(match, moving, fullSan, uci, fromSq, toSq, status)
        history.add(rec)
        return rec
    }

    fun undoLastMove(): Boolean {
        if (history.isEmpty() || undoStack.isEmpty()) return false
        val rec = history.removeAt(history.lastIndex)
        val snap = undoStack.removeAt(undoStack.lastIndex)
        val k = positionKey()
        val cnt = positionCounts[k] ?: 0
        if (cnt > 1) positionCounts[k] = cnt - 1 else positionCounts.remove(k)
        turn = if (turn == WHITE) BLACK else WHITE
        if (turn == BLACK && fullmoveNumber > 1) fullmoveNumber--
        undoRawMove(rec.move, snap)
        return true
    }

    private fun computeSAN(m: Move, legal: List<Move>, piece: Piece): String {
        if (m.isCastle == 'K') return "O-O"
        if (m.isCastle == 'Q') return "O-O-O"
        val fromSq = coordsToSquare(m.fromR, m.fromC)
        val toSq = coordsToSquare(m.toR, m.toC)
        val sb = StringBuilder()
        if (piece.type == 'p') {
            if (m.capture != null) sb.append(fromSq[0]).append('x')
            sb.append(toSq)
            if (m.promotion != null) sb.append('=').append(m.promotion.uppercaseChar())
        } else {
            sb.append(piece.type.uppercaseChar())
            val others = legal.filter {
                it != m && it.toR == m.toR && it.toC == m.toC && board[it.fromR][it.fromC]?.type == piece.type
            }
            if (others.isNotEmpty()) {
                val sameFile = others.any { it.fromC == m.fromC }
                val sameRank = others.any { it.fromR == m.fromR }
                when {
                    !sameFile -> sb.append(fromSq[0])
                    !sameRank -> sb.append(fromSq[1])
                    else -> sb.append(fromSq)
                }
            }
            if (m.capture != null) sb.append('x')
            sb.append(toSq)
        }
        return sb.toString()
    }

    fun parseAndMakeMove(input: String): MoveRecord? {
        val clean = input.trim().replace(Regex("[+#?!]"), "")
        if (clean.isEmpty()) return null
        if (Regex("^[a-hA-H][1-8][a-hA-H][1-8][qrbnQRBN]?$").matches(clean)) {
            val f = squareToCoords(clean.substring(0, 2)) ?: return null
            val t = squareToCoords(clean.substring(2, 4)) ?: return null
            val promo = if (clean.length == 5) clean[4].lowercaseChar() else null
            return makeMove(f.r, f.c, t.r, t.c, promo)
        }
        val legal = generateLegalMoves(turn)
        for (m in legal) {
            val p = board[m.fromR][m.fromC] ?: continue
            val san = computeSAN(m, legal, p)
            if (san.equals(clean, ignoreCase = true)) {
                return makeMove(m.fromR, m.fromC, m.toR, m.toC, m.promotion)
            }
        }
        return null
    }

    fun getGameStatus(): GameStatus {
        val legal = generateLegalMoves(turn)
        val check = inCheck(turn)
        if (legal.isEmpty()) {
            return if (check) {
                GameStatus(isOver = true, isCheckmate = true, winner = if (turn == WHITE) BLACK else WHITE, inCheck = true)
            } else {
                GameStatus(isOver = true, isDraw = true)
            }
        }
        if (halfmoveClock >= 100 || (positionCounts[positionKey()] ?: 0) >= 3) {
            return GameStatus(isOver = true, isDraw = true, inCheck = check)
        }
        return GameStatus(inCheck = check)
    }
}
