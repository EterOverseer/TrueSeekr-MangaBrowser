package com.example.browser

import android.os.Bundle
import android.os.Parcel
import android.webkit.WebView

object WebViewStateCodec {
    fun saveToBytes(webView: WebView): ByteArray? {
        return try {
            val bundle = Bundle()
            val list = webView.saveState(bundle)
            if (list == null || bundle.isEmpty) return null
            val parcel = Parcel.obtain()
            try {
                bundle.writeToParcel(parcel, 0)
                parcel.marshall()
            } finally {
                parcel.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun restoreFromBytes(webView: WebView, bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.isEmpty()) return false
        return try {
            val parcel = Parcel.obtain()
            try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                val bundle = Bundle.CREATOR.createFromParcel(parcel)
                bundle.classLoader = WebView::class.java.classLoader
                webView.restoreState(bundle) != null
            } finally {
                parcel.recycle()
            }
        } catch (_: Exception) {
            false
        }
    }
}
