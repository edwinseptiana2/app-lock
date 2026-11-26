package com.edwinseptiana.applock.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Custom View untuk menggambar pola (pattern) lock.
 * Grid 3x3 dengan 9 titik, pengguna menghubungkan titik-titik
 * untuk membuat pola kunci.
 */
class PatternView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // Listener
    private var onPatternCompleteListener: ((String) -> Unit)? = null

    // Paint
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B0BEC5")
        style = Paint.Style.FILL
    }

    private val selectedDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2196F3")
        style = Paint.Style.FILL
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2196F3")
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }

    private val errorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F44336")
        style = Paint.Style.FILL
    }

    // Dot positions
    private val dots = Array(9) { floatArrayOf(0f, 0f) }
    private val selectedDots = mutableListOf<Int>()

    // Touch tracking
    private var currentX = 0f
    private var currentY = 0f
    private var isDrawing = false

    // Dot size
    private val dotRadius = 24f
    private val selectedDotRadius = 32f
    private val hitRadius = 80f

    // Error state
    private var isError = false

    fun setOnPatternCompleteListener(listener: (String) -> Unit) {
        onPatternCompleteListener = listener
    }

    fun clearPattern() {
        selectedDots.clear()
        isDrawing = false
        isError = false
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        calculateDotPositions()
    }

    private fun calculateDotPositions() {
        val size = minOf(width, height).toFloat()
        val padding = size * 0.15f
        val spacing = (size - 2 * padding) / 2

        val offsetX = (width - size) / 2
        val offsetY = (height - size) / 2

        for (row in 0..2) {
            for (col in 0..2) {
                val index = row * 3 + col
                dots[index][0] = offsetX + padding + col * spacing
                dots[index][1] = offsetY + padding + row * spacing
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Gambar garis antar dot yang terpilih
        for (i in 1 until selectedDots.size) {
            val from = dots[selectedDots[i - 1]]
            val to = dots[selectedDots[i]]
            linePaint.color = if (isError) Color.parseColor("#F44336") else Color.parseColor("#2196F3")
            canvas.drawLine(from[0], from[1], to[0], to[1], linePaint)
        }

        // Gambar garis ke posisi sentuhan saat ini
        if (isDrawing && selectedDots.isNotEmpty()) {
            val last = dots[selectedDots.last()]
            linePaint.color = Color.parseColor("#2196F3")
            canvas.drawLine(last[0], last[1], currentX, currentY, linePaint)
        }

        // Gambar semua dot
        for (i in 0..8) {
            val paint = when {
                isError && selectedDots.contains(i) -> errorPaint
                selectedDots.contains(i) -> selectedDotPaint
                else -> dotPaint
            }
            val radius = if (selectedDots.contains(i)) selectedDotRadius else dotRadius
            canvas.drawCircle(dots[i][0], dots[i][1], radius, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                isError = false
                selectedDots.clear()
                isDrawing = true
                handleTouch(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                currentX = event.x
                currentY = event.y
                handleTouch(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                isDrawing = false
                if (selectedDots.size >= 2) {
                    val pattern = selectedDots.joinToString("")
                    onPatternCompleteListener?.invoke(pattern)
                } else {
                    clearPattern()
                }
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTouch(x: Float, y: Float) {
        for (i in 0..8) {
            if (!selectedDots.contains(i)) {
                val dx = x - dots[i][0]
                val dy = y - dots[i][1]
                val distance = sqrt((dx * dx + dy * dy).toDouble()).toFloat()

                if (distance <= hitRadius) {
                    // Tambahkan dot-dot yang dilewati (antara dot terakhir dan dot ini)
                    if (selectedDots.isNotEmpty()) {
                        addIntermediateDots(selectedDots.last(), i)
                    }
                    selectedDots.add(i)
                    invalidate()
                    break
                }
            }
        }
    }

    /**
     * Menambahkan dot yang ada di antara dua dot yang terpisah jauh
     * (misal dari sudut ke sudut, melewati dot tengah)
     */
    private fun addIntermediateDots(from: Int, to: Int) {
        val fromRow = from / 3
        val fromCol = from % 3
        val toRow = to / 3
        val toCol = to % 3

        val dRow = toRow - fromRow
        val dCol = toCol - fromCol

        // Cek apakah ada dot di tengah yang harus dilewati
        if (abs(dRow) == 2 || abs(dCol) == 2) {
            val midRow = (fromRow + toRow) / 2
            val midCol = (fromCol + toCol) / 2

            // Hanya jika baris dan kolom tengah valid
            if (midRow in 0..2 && midCol in 0..2) {
                val midIndex = midRow * 3 + midCol
                if (!selectedDots.contains(midIndex)) {
                    // Ada dot di antara, hanya jika lurus atau diagonal sempurna
                    if ((dRow == 0 && abs(dCol) == 2) ||
                        (dCol == 0 && abs(dRow) == 2) ||
                        (abs(dRow) == 2 && abs(dCol) == 2)
                    ) {
                        selectedDots.add(midIndex)
                    }
                }
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = minOf(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec)
        )
        setMeasuredDimension(size, size)
    }
}
