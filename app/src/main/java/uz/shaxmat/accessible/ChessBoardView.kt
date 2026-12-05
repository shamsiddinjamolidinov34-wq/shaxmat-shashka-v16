package uz.shaxmat.accessible

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.widget.GridLayout

enum class BoardTheme {
    CLASSIC,
    HIGH_CONTRAST_DARK,
    HIGH_CONTRAST_LIGHT
}

class ChessBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : GridLayout(context, attrs, defStyleAttr) {

    var engine: ChessEngine? = null
    var flipped: Boolean = false
    var theme: BoardTheme = BoardTheme.CLASSIC
        set(value) {
            field = value
            refreshBoard()
        }

    var selectedSq: SquareCoord? = null
    var legalTargets: List<Move> = emptyList()
    var hintFromSq: SquareCoord? = null
    var hintToSq: SquareCoord? = null
    var onSquareClicked: ((r: Int, c: Int) -> Unit)? = null

    private val cells = Array(8) { arrayOfNulls<SquareCellView>(8) }

    init {
        columnCount = 8
        rowCount = 8
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        buildGrid()
    }

    private fun buildGrid() {
        removeAllViews()
        for (vr in 0..7) {
            for (vc in 0..7) {
                val cell = SquareCellView(context)
                val params = LayoutParams().apply {
                    width = 0
                    height = 0
                    columnSpec = spec(vc, 1f)
                    rowSpec = spec(vr, 1f)
                }
                cell.layoutParams = params
                cells[vr][vc] = cell
                addView(cell)
            }
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val squareSpec = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        super.onMeasure(squareSpec, squareSpec)
    }

    fun refreshBoard() {
        val eng = engine ?: return
        val lastMove = eng.history.lastOrNull()

        for (vr in 0..7) {
            for (vc in 0..7) {
                val r = if (flipped) 7 - vr else vr
                val c = if (flipped) 7 - vc else vc
                val cell = cells[vr][vc] ?: continue

                val piece = eng.getPiece(r, c)
                val sqName = ChessEngine.coordsToSquare(r, c).uppercase()
                val isLight = (r + c) % 2 == 0
                val isSelected = selectedSq?.r == r && selectedSq?.c == c
                val isLegal = legalTargets.any { it.toR == r && it.toC == c }
                val isHint = (hintFromSq?.r == r && hintFromSq?.c == c) || (hintToSq?.r == r && hintToSq?.c == c)
                val isLast = lastMove != null &&
                    ((lastMove.move.fromR == r && lastMove.move.fromC == c) ||
                        (lastMove.move.toR == r && lastMove.move.toC == c))

                cell.bind(
                    sqLabel = sqName,
                    piece = piece,
                    isLight = isLight,
                    isSelected = isSelected,
                    isLegal = isLegal,
                    isHint = isHint,
                    isLastMove = isLast,
                    theme = theme
                )

                val spokenSq = "${sqName[0]} ${sqName[1]}"
                val desc = buildString {
                    append(spokenSq)
                    append(", ")
                    if (piece == null) {
                        append("bo'sh katak")
                    } else {
                        append(ChessEngine.colorNameUz(piece.color))
                        append(" ")
                        append(ChessEngine.pieceNameUz(piece.type))
                    }
                    if (isSelected) append(", tanlangan")
                    if (isLegal) append(", yurish mumkin")
                    if (isHint) append(", kompyuter taklifi")
                }
                cell.contentDescription = desc
                cell.setOnClickListener {
                    onSquareClicked?.invoke(r, c)
                }
            }
        }
    }
}

class SquareCellView(context: Context) : View(context) {

    private var sqLabel: String = ""
    private var piece: Piece? = null
    private var isLight: Boolean = true
    private var isSelected: Boolean = false
    private var isLegal: Boolean = false
    private var isHint: Boolean = false
    private var isLastMove: Boolean = false
    private var theme: BoardTheme = BoardTheme.CLASSIC

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val path = Path()

    init {
        isFocusable = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun bind(
        sqLabel: String,
        piece: Piece?,
        isLight: Boolean,
        isSelected: Boolean,
        isLegal: Boolean,
        isHint: Boolean,
        isLastMove: Boolean,
        theme: BoardTheme
    ) {
        this.sqLabel = sqLabel
        this.piece = piece
        this.isLight = isLight
        this.isSelected = isSelected
        this.isLegal = isLegal
        this.isHint = isHint
        this.isLastMove = isLastMove
        this.theme = theme
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val (lightCol, darkCol, selCol) = when (theme) {
            BoardTheme.CLASSIC -> arrayOf(
                Color.parseColor("#F0D9B5"),
                Color.parseColor("#B58863"),
                Color.parseColor("#F6F669")
            )
            BoardTheme.HIGH_CONTRAST_DARK -> arrayOf(
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#2A2A2A"),
                Color.parseColor("#00FF00")
            )
            BoardTheme.HIGH_CONTRAST_LIGHT -> arrayOf(
                Color.parseColor("#FFFFFF"),
                Color.parseColor("#6B6B6B"),
                Color.parseColor("#FFEB3B")
            )
        }

        bgPaint.color = if (isSelected) selCol else if (isLight) lightCol else darkCol
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        if (isLastMove && !isSelected) {
            bgPaint.color = Color.argb(95, 250, 204, 21)
            canvas.drawRect(0f, 0f, w, h, bgPaint)
        }

        if (isHint) {
            strokePaint.color = Color.parseColor("#10B981")
            strokePaint.strokeWidth = w * 0.11f
            canvas.drawRect(w * 0.05f, h * 0.05f, w * 0.95f, h * 0.95f, strokePaint)
        }

        labelPaint.textSize = w * 0.22f
        labelPaint.color = if (isLight || isSelected) Color.parseColor("#222222") else Color.parseColor("#F9FAFB")
        canvas.drawText(sqLabel, w * 0.06f, w * 0.24f, labelPaint)

        piece?.let { drawVectorPiece(canvas, it, w, h) }

        if (isLegal) {
            if (piece != null) {
                strokePaint.color = Color.parseColor("#EF4444")
                strokePaint.strokeWidth = w * 0.09f
                canvas.drawCircle(w * 0.5f, h * 0.5f, w * 0.42f, strokePaint)
            } else {
                fillPaint.color = Color.argb(215, 0, 130, 255)
                canvas.drawCircle(w * 0.5f, h * 0.5f, w * 0.17f, fillPaint)
            }
        }
    }

    private fun drawVectorPiece(canvas: Canvas, p: Piece, w: Float, h: Float) {
        val isWhite = p.color == ChessEngine.WHITE
        fillPaint.color = if (isWhite) Color.WHITE else Color.parseColor("#18181B")
        strokePaint.color = if (isWhite) Color.BLACK else Color.WHITE
        strokePaint.strokeWidth = (w * 0.045f).coerceAtLeast(2f)

        val cx = w * 0.5f
        val base = h * 0.86f
        path.reset()

        when (p.type) {
            'p' -> {
                canvas.drawCircle(cx, h * 0.34f, w * 0.13f, fillPaint)
                canvas.drawCircle(cx, h * 0.34f, w * 0.13f, strokePaint)
                path.moveTo(cx - w * 0.22f, base)
                path.lineTo(cx + w * 0.22f, base)
                path.lineTo(cx + w * 0.12f, h * 0.46f)
                path.lineTo(cx - w * 0.12f, h * 0.46f)
                path.close()
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            'r' -> {
                path.moveTo(cx - w * 0.26f, base)
                path.lineTo(cx + w * 0.26f, base)
                path.lineTo(cx + w * 0.20f, h * 0.36f)
                path.lineTo(cx + w * 0.25f, h * 0.36f)
                path.lineTo(cx + w * 0.25f, h * 0.20f)
                path.lineTo(cx + w * 0.13f, h * 0.20f)
                path.lineTo(cx + w * 0.13f, h * 0.28f)
                path.lineTo(cx + w * 0.05f, h * 0.28f)
                path.lineTo(cx + w * 0.05f, h * 0.20f)
                path.lineTo(cx - w * 0.05f, h * 0.20f)
                path.lineTo(cx - w * 0.05f, h * 0.28f)
                path.lineTo(cx - w * 0.13f, h * 0.28f)
                path.lineTo(cx - w * 0.13f, h * 0.20f)
                path.lineTo(cx - w * 0.25f, h * 0.20f)
                path.lineTo(cx - w * 0.25f, h * 0.36f)
                path.lineTo(cx - w * 0.20f, h * 0.36f)
                path.close()
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            'n' -> {
                path.moveTo(cx - w * 0.24f, base)
                path.lineTo(cx + w * 0.25f, base)
                path.lineTo(cx + w * 0.22f, h * 0.42f)
                path.lineTo(cx + w * 0.08f, h * 0.20f)
                path.lineTo(cx - w * 0.05f, h * 0.24f)
                path.lineTo(cx - w * 0.26f, h * 0.44f)
                path.lineTo(cx - w * 0.14f, h * 0.54f)
                path.lineTo(cx - w * 0.02f, h * 0.48f)
                path.lineTo(cx - w * 0.18f, base)
                path.close()
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            'b' -> {
                canvas.drawCircle(cx, h * 0.20f, w * 0.06f, fillPaint)
                canvas.drawCircle(cx, h * 0.20f, w * 0.06f, strokePaint)
                path.moveTo(cx - w * 0.24f, base)
                path.lineTo(cx + w * 0.24f, base)
                path.lineTo(cx + w * 0.16f, h * 0.44f)
                path.lineTo(cx, h * 0.25f)
                path.lineTo(cx - w * 0.16f, h * 0.44f)
                path.close()
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            'q' -> {
                path.moveTo(cx - w * 0.26f, base)
                path.lineTo(cx + w * 0.26f, base)
                path.lineTo(cx + w * 0.30f, h * 0.30f)
                path.lineTo(cx + w * 0.15f, h * 0.48f)
                path.lineTo(cx, h * 0.22f)
                path.lineTo(cx - w * 0.15f, h * 0.48f)
                path.lineTo(cx - w * 0.30f, h * 0.30f)
                path.close()
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            'k' -> {
                path.moveTo(cx - w * 0.26f, base)
                path.lineTo(cx + w * 0.26f, base)
                path.lineTo(cx + w * 0.24f, h * 0.40f)
                path.lineTo(cx - w * 0.24f, h * 0.40f)
                path.close()
                canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
                canvas.drawLine(cx, h * 0.16f, cx, h * 0.40f, strokePaint)
                canvas.drawLine(cx - w * 0.12f, h * 0.26f, cx + w * 0.12f, h * 0.26f, strokePaint)
            }
        }
    }
}
