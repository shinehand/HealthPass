package com.healthpass.app.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Environment
import com.healthpass.app.model.HealthSnapshot
import java.io.File
import java.io.FileOutputStream

/**
 * Android 내장 PdfDocument API로 건강 리포트 PDF 생성
 */
object PdfReportBuilder {

    fun build(context: Context, snapshot: HealthSnapshot): File {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4
        val page = doc.startPage(pageInfo)
        draw(page.canvas, snapshot)
        doc.finishPage(page)

        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: context.filesDir
        val file = File(dir, "healthpass_${snapshot.date}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun draw(canvas: Canvas, s: HealthSnapshot) {
        val titlePaint = Paint().apply {
            color = Color.parseColor("#1A73E8")
            textSize = 28f
            isFakeBoldText = true
        }
        val subPaint = Paint().apply {
            color = Color.DKGRAY
            textSize = 13f
        }
        val labelPaint = Paint().apply {
            color = Color.parseColor("#333333")
            textSize = 14f
        }
        val valuePaint = Paint().apply {
            color = Color.parseColor("#1A73E8")
            textSize = 14f
            isFakeBoldText = true
        }
        val linePaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 1f
        }

        var y = 60f
        canvas.drawText("HealthPass 건강 리포트", 40f, y, titlePaint)
        y += 24f
        canvas.drawText("측정일: ${s.date}", 40f, y, subPaint)
        y += 12f
        canvas.drawLine(40f, y, 555f, y, linePaint)
        y += 24f

        fun row(label: String, value: String?) {
            if (value == null) return
            canvas.drawText(label, 40f, y, labelPaint)
            canvas.drawText(value, 300f, y, valuePaint)
            y += 28f
        }

        row("걸음 수", s.steps?.let { "%,d 걸음".format(it) })
        row("심박수 (평균)", s.heartRateAvg?.let { "${it.toInt()} bpm" })
        row("심박수 (최저/최고)",
            if (s.heartRateMin != null && s.heartRateMax != null)
                "${s.heartRateMin.toInt()} / ${s.heartRateMax.toInt()} bpm" else null)
        row("수면 시간", s.sleepHours?.let { "${"%.1f".format(it)} 시간" })
        row("체중", s.weightKg?.let { "${"%.1f".format(it)} kg" })
        row("혈압", if (s.systolicBP != null && s.diastolicBP != null)
            "${s.systolicBP.toInt()}/${s.diastolicBP.toInt()} mmHg" else null)
        row("혈당", s.bloodGlucose?.let { "${"%.1f".format(it)} mg/dL" })
        row("산소포화도", s.oxygenSaturation?.let { "${"%.1f".format(it)}%" })
        row("이동 거리", s.distanceKm?.let { "${"%.2f".format(it)} km" })
        row("소모 칼로리", s.activeCalories?.let { "${"%.0f".format(it)} kcal" })

        y += 12f
        canvas.drawLine(40f, y, 555f, y, linePaint)
        y += 20f
        canvas.drawText("* HealthPass 앱으로 생성된 리포트입니다.", 40f, y, subPaint)
    }
}
