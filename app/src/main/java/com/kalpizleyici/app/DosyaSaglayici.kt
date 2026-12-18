package com.kalpizleyici.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Rapor ve ZIP dosyalarını başka uygulamalarla (WhatsApp, e-posta, Drive) paylaşmak için. */
class DosyaSaglayici : ContentProvider() {
    companion object {
        fun yetki(ctx: Context) = "${ctx.packageName}.dosya"
        fun uri(ctx: Context, f: File): Uri = Uri.parse("content://${yetki(ctx)}/${Uri.encode(f.name)}")
    }

    private fun dosya(uri: Uri): File {
        val ad = uri.lastPathSegment ?: throw FileNotFoundException()
        if (ad.contains('/') || ad.contains("..")) throw FileNotFoundException()
        val f = File(File(context!!.cacheDir, "paylas"), ad)
        if (!f.exists()) throw FileNotFoundException(ad)
        return f
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(dosya(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String = when {
        uri.toString().endsWith(".pdf") -> "application/pdf"
        uri.toString().endsWith(".zip") -> "application/zip"
        else -> "application/octet-stream"
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val f = dosya(uri)
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        c.addRow(arrayOf<Any>(f.name, f.length()))
        return c
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
