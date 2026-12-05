package com.philkes.notallyx.utils.changehistory

import android.text.Editable
import android.view.inputmethod.BaseInputConnection
import androidx.core.text.getSpans
import com.philkes.notallyx.presentation.applySpans
import com.philkes.notallyx.presentation.clone
import com.philkes.notallyx.presentation.extractNoteSpans
import com.philkes.notallyx.presentation.view.misc.StylableEditTextWithHistory
import com.philkes.notallyx.presentation.view.misc.highlightableview.HighlightSpan
import com.philkes.notallyx.utils.CompressUtility
import java.lang.ref.WeakReference

/** History entries share a target that can be rebound when the editor views are recreated. */
class EditTextHistoryTarget {
    private var view: WeakReference<StylableEditTextWithHistory>? = null

    fun bind(editText: StylableEditTextWithHistory) {
        view = WeakReference(editText)
    }

    fun restore(state: EditTextState) {
        checkNotNull(view?.get()).restoreHistoryState(state)
    }
}

data class TypingEdit(
    val start: Int,
    val removed: Int,
    val added: Int,
    val time: Long,
    val composingStart: Int? = null,
) {
    fun follows(previous: TypingEdit): Boolean {
        if (composingStart != null && composingStart == previous.composingStart) return true
        if (time - previous.time !in 0L..750L) return false
        return when {
            removed == 0 && previous.removed == 0 -> start == previous.start + previous.added
            added == 0 && previous.added == 0 -> start + removed == previous.start
            else -> false
        }
    }
}

class EditTextWithHistoryChange(
    private val target: EditTextHistoryTarget,
    before: EditTextState,
    after: EditTextState,
    private val typing: TypingEdit? = null,
) : ValueChange<EditTextState>(before, after) {

    override fun update(value: EditTextState, isUndo: Boolean) = target.restore(value)

    internal fun mergeWith(next: EditTextWithHistoryChange): EditTextWithHistoryChange? {
        val previousEdit = typing ?: return null
        val nextEdit = next.typing ?: return null
        if (target !== next.target || !nextEdit.follows(previousEdit)) return null
        return EditTextWithHistoryChange(target, oldValue, next.newValue, nextEdit)
    }
}

/** Large text and its formatting are compressed to reduce history memory usage. */
class EditTextState(text: Editable, val cursorPos: Int, val selectionEnd: Int = cursorPos) {
    private val textContent =
        if (text.length > CompressUtility.COMPRESSION_THRESHOLD) {
            CompressUtility.compressTextAndSpans(text.toString(), text.extractNoteSpans())
        } else {
            text.withoutSpans<HighlightSpan>().apply {
                BaseInputConnection.removeComposingSpans(this)
            }
        }

    fun getEditableText(): Editable =
        when (val data = textContent) {
            is ByteArray -> {
                val (text, spans) = CompressUtility.decompressTextAndSpans(data)
                text.applySpans(spans)
            }
            else -> (data as Editable).clone()
        }
}

inline fun <reified T : Any> Editable.withoutSpans(): Editable =
    clone().apply { getSpans<T>().forEach { removeSpan(it) } }
