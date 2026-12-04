package com.buzzerbeater.seenario.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/**
 * 엽서 이미지(JPEG)를 그린다. 종이색 바탕에 위쪽은 사진(있으면), 아래는 묘사 글, 맨 아래 작은 글씨로 날짜와 앱 이름.
 * 머리말과 위치는 넣지 않는다(받는 사람이 "어디 갔어?"라고 물으며 대화가 이어지게).
 */
object PostcardRenderer {

    /** [photoJpeg]가 null이면 글만 담은 엽서를 그린다. 사진을 읽지 못해도 글 엽서로 그린다. */
    fun render(text: String, photoJpeg: ByteArray?, date: LocalDate = LocalDate.now()): ByteArray {
        val photo = photoJpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        val contentWidth = WIDTH - MARGIN * 2

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_COLOR
            textSize = TEXT_SIZE
        }
        val textLayout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, LINE_SPACING)
            .build()

        val footer = "${date.monthValue}월 ${date.dayOfMonth}일 · 씨나리오"
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = FOOTER_COLOR
            textSize = FOOTER_SIZE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        val photoHeight = photo?.let { (it.height.toFloat() * contentWidth / it.width).toInt() } ?: 0
        val textTop = MARGIN + (if (photo != null) photoHeight + GAP else TEXT_ONLY_TOP)
        val footerBaseline = textTop + textLayout.height + GAP + FOOTER_SIZE.toInt()
        val height = footerBaseline + MARGIN

        val bitmap = createBitmap(WIDTH, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(PAPER_COLOR)
        if (photo != null) {
            val dst = RectF(MARGIN.toFloat(), MARGIN.toFloat(), (MARGIN + contentWidth).toFloat(), (MARGIN + photoHeight).toFloat())
            canvas.drawBitmap(photo, Rect(0, 0, photo.width, photo.height), dst, Paint(Paint.FILTER_BITMAP_FLAG))
            photo.recycle()
        }
        canvas.withTranslation(MARGIN.toFloat(), textTop.toFloat()) { textLayout.draw(this) }
        canvas.drawText(footer, (WIDTH - MARGIN).toFloat(), footerBaseline.toFloat(), footerPaint)

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    private const val WIDTH = 1080
    private const val MARGIN = 64
    private const val GAP = 48
    /** 글만 담은 엽서는 위쪽을 조금 더 비운다. */
    private const val TEXT_ONLY_TOP = 56
    private const val TEXT_SIZE = 46f
    private const val LINE_SPACING = 1.35f
    private const val FOOTER_SIZE = 30f
    private const val JPEG_QUALITY = 90
    private val PAPER_COLOR = Color.rgb(0xFB, 0xF7, 0xF0)
    private val TEXT_COLOR = Color.rgb(0x33, 0x2E, 0x28)
    private val FOOTER_COLOR = Color.rgb(0x8A, 0x80, 0x74)
}
