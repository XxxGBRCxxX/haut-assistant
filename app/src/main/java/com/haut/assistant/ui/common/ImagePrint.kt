package com.haut.assistant.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.haut.assistant.ai.PageFit
import java.io.FileOutputStream

/**
 * **把一张位图交给系统打印**（2026-12-02，D17）。
 *
 * 用 `PrintManager` + 自写 `PrintDocumentAdapter`：不引 `androidx.print`，也不申请权限。
 * 排版按 [PageFit] 等比缩放到 A4 可打印区并居中，**只缩不放**。
 *
 * 注意：这是「拉起系统打印面板」的动作，由用户在那里选打印机；本类不直接出纸。
 */
object ImagePrint {

    fun print(ctx: Context, bmp: Bitmap, jobName: String): Boolean = runCatching {
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
                    .setPageCount(1)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                val doc = PdfDocument()
                var page: PdfDocument.Page? = null
                try {
                    val pw = PageFit.A4_W
                    val ph = PageFit.A4_H
                    val pi = PdfDocument.PageInfo.Builder(pw, ph, 1).create()
                    page = doc.startPage(pi)
                    val c: Canvas = page.canvas
                    c.drawColor(Color.WHITE)
                    val size = PageFit.fit(bmp.width, bmp.height, pw, ph)
                    val off = PageFit.offset(size[0], size[1], pw, ph)
                    c.drawBitmap(
                        bmp, null,
                        android.graphics.Rect(off[0], off[1], off[0] + size[0], off[1] + size[1]),
                        Paint(Paint.FILTER_BITMAP_FLAG)
                    )
                    doc.finishPage(page)
                    page = null
                    doc.writeTo(FileOutputStream(destination.fileDescriptor))
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message ?: "写打印文件失败")
                } finally {
                    runCatching { page?.let { doc.finishPage(it) } }
                    runCatching { doc.close() }
                }
            }
        }
        pm.print(jobName, adapter, PrintAttributes.Builder().build())
        true
    }.getOrDefault(false)
}
