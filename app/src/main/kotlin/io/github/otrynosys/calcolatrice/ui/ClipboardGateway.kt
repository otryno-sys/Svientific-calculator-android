package io.github.otrynosys.calcolatrice.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** Risultato tipizzato della lettura esplicita degli appunti di sistema. */
sealed class ClipboardReadResult {
    data class Text(val value: String) : ClipboardReadResult()
    data object Empty : ClipboardReadResult()
    data object NonText : ClipboardReadResult()
}

/**
 * Astrazione per leggere e scrivere la clipboard di sistema solo su azione esplicita dell'utente.
 */
interface ClipboardGateway {
    fun readText(): ClipboardReadResult
    fun writeText(label: String, text: String): Boolean
}

/** Implementazione Android tramite [ClipboardManager] (API 11+, compatibile con minSdk 24). */
class AndroidClipboardGateway(context: Context) : ClipboardGateway {

    private val appContext = context.applicationContext

    override fun readText(): ClipboardReadResult {
        return try {
            val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return ClipboardReadResult.Empty
            if (!clipboard.hasPrimaryClip()) return ClipboardReadResult.Empty
            val clip = clipboard.primaryClip ?: return ClipboardReadResult.Empty
            if (clip.itemCount == 0) return ClipboardReadResult.Empty

            val item = clip.getItemAt(0)
            val rawText = item.text?.toString() ?: return ClipboardReadResult.NonText
            if (rawText.isBlank()) ClipboardReadResult.Empty else ClipboardReadResult.Text(rawText)
        } catch (_: SecurityException) {
            ClipboardReadResult.Empty
        } catch (_: RuntimeException) {
            ClipboardReadResult.Empty
        }
    }

    override fun writeText(label: String, text: String): Boolean {
        return try {
            val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }
}

/** Implementazione in memoria per test unitari JVM. */
class InMemoryClipboardGateway(
    private var content: ClipboardReadResult = ClipboardReadResult.Empty,
) : ClipboardGateway {

    var lastWrittenLabel: String? = null
        private set

    var lastWrittenText: String? = null
        private set

    var readCount: Int = 0
        private set

    fun setContent(result: ClipboardReadResult) {
        content = result
    }

    fun setText(text: String) {
        content = if (text.isBlank()) ClipboardReadResult.Empty else ClipboardReadResult.Text(text)
    }

    override fun readText(): ClipboardReadResult {
        readCount++
        return content
    }

    override fun writeText(label: String, text: String): Boolean {
        lastWrittenLabel = label
        lastWrittenText = text
        content = if (text.isBlank()) ClipboardReadResult.Empty else ClipboardReadResult.Text(text)
        return true
    }
}
