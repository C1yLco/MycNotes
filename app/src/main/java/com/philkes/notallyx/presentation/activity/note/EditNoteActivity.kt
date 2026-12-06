package com.philkes.notallyx.presentation.activity.note

import android.app.Dialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.NoCopySpan
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.data.dao.BaseNoteDao.Companion.MAX_BODY_CHAR_LENGTH
import com.philkes.notallyx.data.model.FileAttachment
import com.philkes.notallyx.data.model.NoteParagraph
import com.philkes.notallyx.data.model.NoteTable
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.data.model.getNoteIdFromUrl
import com.philkes.notallyx.data.model.getNoteTypeFromUrl
import com.philkes.notallyx.data.model.isNoteUrl
import com.philkes.notallyx.databinding.DialogNoteTableBinding
import com.philkes.notallyx.databinding.DialogNoteTableSizeBinding
import com.philkes.notallyx.databinding.EditorFormatButtonBinding
import com.philkes.notallyx.presentation.INLINE_FILE_PREFIX
import com.philkes.notallyx.presentation.InlineImageReference
import com.philkes.notallyx.presentation.createBoldSpan
import com.philkes.notallyx.presentation.createHighlightSpan
import com.philkes.notallyx.presentation.hideKeyboard
import com.philkes.notallyx.presentation.inlineAttachmentText
import com.philkes.notallyx.presentation.setOnNextAction
import com.philkes.notallyx.presentation.showKeyboard
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.view.misc.StylableEditTextWithHistory.TextStyleType
import com.philkes.notallyx.presentation.view.note.action.AddNoteBottomSheet
import com.philkes.notallyx.utils.LinkMovementMethod
import com.philkes.notallyx.utils.copyToClipBoard
import com.philkes.notallyx.utils.findAllOccurrences
import com.philkes.notallyx.utils.openNote
import com.philkes.notallyx.utils.security.attachmentVideoUri
import com.philkes.notallyx.utils.wrapWithChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EditNoteActivity : EditActivity(Type.NOTE, retainTextHistory = true) {

    private val styleButtons = mutableMapOf<TextStyleType, MaterialButton>()
    private var clearFormat: MaterialButton? = null
    private var headingUpdate: Job? = null

    private val inlineImages by lazy {
        InlineNoteImages(binding.EnterBody) {
            if (!isDestroyed) refreshAttachmentGallery()
        }
    }
    private var inlineImagesBound = false
    private var videoPreview: Dialog? = null

    override fun onStop() {
        videoPreview?.dismiss()
        super.onStop()
    }

    override fun onDestroy() {
        if (inlineImagesBound) inlineImages.close()
        super.onDestroy()
    }

    internal fun refreshInlineImages(): Set<String> {
        inlineImagesBound = true
        inlineImages.refresh(
            notallyModel.images.value.mapTo(mutableSetOf()) { it.localName },
            notallyModel.files.value.associateBy { INLINE_FILE_PREFIX + it.localName },
        )
        return inlineImages.renderedImageNames()
    }

    internal fun insertPickedAttachments(uris: Array<Uri>, images: Boolean) {
        val editor = binding.EnterBody
        val anchor = NoCopySpan.Concrete()
        val original = editor.editableText
        val cursor = editor.selectionEnd.takeIf { it >= 0 }?.coerceAtMost(original.length)
            ?: original.length
        original.setSpan(anchor, cursor, cursor, Spanned.SPAN_POINT_POINT)
        val onImported: (List<FileAttachment>) -> Unit = apply@{ imported ->
            val text = editor.editableText
            val at = text.getSpanStart(anchor)
            text.removeSpan(anchor)
            // If the screen was recreated or the cursor anchor was removed, retain the files as
            // normal attachments rather than guessing a position and overwriting user text.
            if (isFinishing || isDestroyed || !canEdit || at < 0) return@apply
            var available = MAX_BODY_CHAR_LENGTH - text.length
            val insert = SpannableStringBuilder()
            if (at > 0 && text[at - 1] != '\n') insert.append('\n')
            available -= insert.length
            imported.forEach { image ->
                val key = if (images) image.localName else INLINE_FILE_PREFIX + image.localName
                val marker = key.inlineAttachmentText()
                if (available >= marker.length + 1) {
                    val start = insert.length
                    insert.append(marker)
                    insert.setSpan(
                        InlineImageReference(key),
                        start, insert.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                    insert.append('\n')
                    available -= marker.length + 1
                }
            }
            if (insert.length <= 1) return@apply
            editor.changeTextWithHistory {
                it.insert(at, insert)
                Selection.setSelection(it, (at + insert.length).coerceAtMost(it.length))
            }
        }
        if (images) notallyModel.addImages(uris, onImported)
        else notallyModel.addFiles(uris, onImported)
    }

    private var searchResultIndices: List<Pair<Int, Int>>? = null

    override fun configureUI() {
        binding.EnterTitle.setOnNextAction { binding.EnterBody.requestFocus() }

        if (notallyModel.isNewNote) {
            binding.EnterBody.requestFocus()
        }
    }

    override fun toggleCanEdit(mode: NoteViewMode) {
        super.toggleCanEdit(mode)
        binding.EditorFormatBar.isVisible = mode == NoteViewMode.EDIT
        ViewCompat.requestApplyInsets(binding.mainContentLayout)
        when {
            mode == NoteViewMode.EDIT && binding.EnterBody.isFocused -> showKeyboard(binding.EnterBody)
            mode != NoteViewMode.EDIT && binding.EnterBody.isFocused -> hideKeyboard(binding.EnterBody)
        }
        binding.EnterBody.setCanEdit(mode == NoteViewMode.EDIT)
        setupEditor()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.apply {
            val titleFocused = binding.EnterTitle.hasFocus()
            val editor = if (titleFocused) binding.EnterTitle else binding.EnterBody
            putBoolean(EXTRA_TITLE_FOCUSED, titleFocused)
            putInt(EXTRA_SELECTION_START, editor.selectionStart)
            putInt(EXTRA_SELECTION_END, editor.selectionEnd)
        }
    }

    override suspend fun highlightSearchResults(search: String): Int {
        binding.EnterBody.clearHighlights()
        if (search.isEmpty()) {
            return 0
        }
        val text = notallyModel.body.toString()
        val occurrences = withContext(Dispatchers.Default) { text.findAllOccurrences(search) }
        binding.EnterBody.highlight(occurrences, -1)
        searchResultIndices = occurrences
        return searchResultIndices!!.size
    }

    override fun selectSearchResult(resultPos: Int) {
        if (resultPos < 0) {
            binding.EnterBody.unselectHighlight()
            return
        }
        searchResultIndices?.get(resultPos)?.let { (startIdx, endIdx) ->
            val selectedLineTop = binding.EnterBody.select(startIdx, endIdx)
            selectedLineTop?.let { binding.ScrollView.scrollTo(0, it) }
        }
    }

    override fun setupListeners() {
        super.setupListeners()
        setupFormattingBar()
        binding.EnterBody.initHistory(
            changeHistory,
            notallyModel.bodyHistoryTarget,
            groupTyping = true,
        ) { text ->
            val textChanged = !notallyModel.body.toString().contentEquals(text)
            notallyModel.body = text
            refreshAttachmentGallery()
            refreshFormattingBar()
            resetIdleTimer()
            if (textChanged) {
                updateHeadingAppearance()
                updateSearchResults(search.query)
                updateJumpButtonsVisibility()
            }
        }
    }

    override fun setStateFromModel(savedInstanceState: Bundle?) {
        super.setStateFromModel(savedInstanceState)
        updateEditText()
        savedInstanceState?.let {
            val editor = if (it.getBoolean(EXTRA_TITLE_FOCUSED)) binding.EnterTitle else binding.EnterBody
            val selectionStart = it.getInt(EXTRA_SELECTION_START, -1)
            val selectionEnd = it.getInt(EXTRA_SELECTION_END, -1)
            if (selectionStart > -1) {
                editor.postOnAnimation {
                    val start = selectionStart.coerceIn(0, editor.length())
                    val end = selectionEnd.coerceIn(start, editor.length())
                    if (canEdit) editor.focusAndSelect(start, end)
                }
            }
        }
    }

    private fun updateEditText() {
        binding.EnterBody.setText(notallyModel.body as CharSequence)
        refreshAttachmentGallery()
        updateHeadingAppearance()
    }

    private fun setupEditor() {
        setupMovementMethod()
        binding.EnterBody.customSelectionActionModeCallback =
            if (canEdit) {
                FormattingActionModeCallback(this, binding.EnterBody)
            } else null

        binding.EnterBody.customInsertionActionModeCallback =
            if (canEdit) {
                FormattingActionModeCallback(this, binding.EnterBody)
            } else null
        binding.EnterBody.setOnSelectionChange { _, _ -> refreshFormattingBar() }
        binding.EnterBody.setOnFocusChangeListener { _, _ -> refreshFormattingBar() }
        binding.ContentLayout.setOnClickListener {
            binding.EnterBody.apply {
                requestFocus()
                if (canEdit) {
                    setSelection(length())
                    showKeyboard(this)
                }
            }
        }
    }

    override fun initBottomMenu() {
        super.initBottomMenu()
        binding.BottomAppBarLeft.apply {
            removeAllViews()
            addEditorIconButton(R.string.add_item, R.drawable.add, colorInt, marginStart = 0) {
                AddNoteBottomSheet(actionHandler, colorInt)
                    .show(supportFragmentManager, AddNoteBottomSheet.TAG)
            }
        }
        setBottomAppBarColor(colorInt)
    }

    private fun setupFormattingBar() {
        val editor = binding.EnterBody
        undo =
            formatButton(
                    R.string.undo,
                    R.drawable.undo,
                    onLongClick = {
                        navigateHistory(undo = true, all = true)
                        true
                    },
                ) { navigateHistory(undo = true) }
                .apply { isEnabled = changeHistory.canUndo.value }
        redo =
            formatButton(
                    R.string.redo,
                    R.drawable.redo,
                    onLongClick = {
                        navigateHistory(undo = false, all = true)
                        true
                    },
                ) { navigateHistory(undo = false) }
                .apply { isEnabled = changeHistory.canRedo.value }

        formatButton(R.string.editor_table, R.drawable.editor_table, action = ::showTable)
        formatButton(
            R.string.editor_paragraph,
            R.drawable.text_format,
            action = ::showParagraphStyles,
        )

        fun style(type: TextStyleType, label: Int, icon: Int, apply: () -> Unit) {
            styleButtons[type] = formatButton(label, icon) {
                if (editor.getSpans(type = type).isNotEmpty()) editor.clearFormatting(type = type)
                else apply()
                refreshFormattingBar()
            }
        }
        style(TextStyleType.BOLD, R.string.bold, R.drawable.format_bold) {
            editor.applySpan(createBoldSpan())
        }
        style(TextStyleType.ITALIC, R.string.italic, R.drawable.format_italic) {
            editor.applySpan(StyleSpan(Typeface.ITALIC))
        }
        style(TextStyleType.UNDERLINE, R.string.editor_underline, R.drawable.editor_underline) {
            editor.applySpan(UnderlineSpan())
        }
        style(TextStyleType.HIGHLIGHT, R.string.editor_highlight, R.drawable.editor_highlight) {
            editor.applySpan(createHighlightSpan())
        }
        style(TextStyleType.STRIKETHROUGH, R.string.strikethrough, R.drawable.format_strikethrough) {
            editor.applySpan(StrikethroughSpan())
        }
        style(TextStyleType.MONOSPACE, R.string.monospace, R.drawable.code) {
            editor.applySpan(TypefaceSpan("monospace"))
        }
        styleButtons[TextStyleType.LINK] = formatButton(R.string.link, R.drawable.link) {
            val span = editor.getSpans(type = TextStyleType.LINK).firstOrNull() as? URLSpan
            if (span != null) editor.showEditDialog(span) { refreshFormattingBar() }
            else editor.showAddLinkDialog(this, onClose = ::refreshFormattingBar)
        }
        clearFormat = formatButton(R.string.clear_formatting, R.drawable.format_clear) {
            editor.clearFormatting()
            refreshFormattingBar()
        }
        refreshFormattingBar()
    }

    private fun formatButton(
        label: Int,
        icon: Int,
        onLongClick: View.OnLongClickListener? = null,
        action: () -> Unit,
    ): MaterialButton {
        val row = binding.EditorFormatButtons
        return EditorFormatButtonBinding.inflate(layoutInflater, row, false).root.apply {
            setIconResource(icon)
            if (onLongClick != null) setOnLongClickListener(onLongClick)
            setOnClickListener { action() }
            applyEditorLabel(label, hasLongPressAction = onLongClick != null)
            row.addView(this)
        }
    }

    private fun refreshFormattingBar() {
        val editor = binding.EnterBody
        val selected = editor.hasFocus() && editor.selectionStart >= 0 &&
            editor.selectionEnd > editor.selectionStart
        styleButtons.forEach { (type, button) ->
            button.isEnabled = selected
            button.isSelected = selected && editor.getSpans(type = type).isNotEmpty()
        }
        clearFormat?.isEnabled = selected
    }

    private fun updateHeadingAppearance() {
        headingUpdate?.cancel()
        val current = notallyModel.body.toString()
        headingUpdate = lifecycleScope.launch {
            delay(120)
            val headings = withContext(Dispatchers.Default) {
                var start = 0
                current.lineSequence().mapNotNull { line ->
                    val end = start + line.length
                    val size = when {
                        line.startsWith("# ") -> 1.5f
                        line.startsWith("## ") -> 1.3f
                        line.startsWith("### ") -> 1.15f
                        else -> null
                    }
                    val range = size?.let { Triple(start, end, it) }
                    start = end + 1
                    range
                }.toList()
            }
            val text = binding.EnterBody.editableText ?: return@launch
            text.getSpans(0, text.length, EditorHeadingSpan::class.java).forEach(text::removeSpan)
            headings.forEach { (start, end, size) ->
                if (end <= text.length) {
                    text.setSpan(EditorHeadingSpan(size), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    private class EditorHeadingSpan(size: Float) : RelativeSizeSpan(size), NoCopySpan

    private fun showParagraphStyles() {
        val options = listOf(
            null to R.string.editor_plain_paragraph,
            NoteParagraph.HEADING_1 to R.string.editor_heading_1,
            NoteParagraph.HEADING_2 to R.string.editor_heading_2,
            NoteParagraph.HEADING_3 to R.string.editor_heading_3,
            NoteParagraph.BULLET to R.string.editor_bulleted,
            NoteParagraph.NUMBERED to R.string.editor_numbered,
            NoteParagraph.QUOTE to R.string.editor_quote,
            NoteParagraph.CHECKLIST to R.string.editor_checklist,
            NoteParagraph.CHECKED to R.string.editor_checked,
        )
        val editor = binding.EnterBody
        val text = editor.getTextClone().toString()
        val caret = editor.selectionStart.takeIf { it in 0..text.length } ?: text.length
        val selectionEnd = editor.selectionEnd.coerceAtLeast(caret)
        val start = text.lastIndexOf('\n', caret - 1) + 1
        val lastCharacter = if (selectionEnd > caret) selectionEnd - 1 else selectionEnd
        val end = text.indexOf('\n', lastCharacter).takeIf { it >= 0 } ?: text.length
        lifecycleScope.launch {
            val containsTable = withContext(Dispatchers.Default) {
                NoteTable.findAll(text).any { it.start <= end && it.end > start }
            }
            if (containsTable) {
                showToast(R.string.editor_use_table)
                return@launch
            }
            if (editor.getTextClone().toString() != text || !canEdit) return@launch
            applyParagraphStyle(options, text, start, end)
        }
    }

    private fun applyParagraphStyle(
        options: List<Pair<NoteParagraph?, Int>>,
        text: String,
        start: Int,
        end: Int,
    ) {
        val editor = binding.EnterBody
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.editor_paragraph)
            .setItems(options.map { (_, label) -> getString(label) }.toTypedArray()) { _, index ->
                val style = options[index].first
                val lines = text.substring(start, end).split('\n')
                var lineOffset = start
                val changes = lines.mapIndexedNotNull { row, line ->
                    val oldLength = NoteParagraph.parse(line)?.second ?: 0
                    val prefix = style?.prefix(row).orEmpty()
                    val offset = lineOffset
                    lineOffset += line.length + 1
                    if (prefix.length == oldLength && line.startsWith(prefix)) null
                    else Triple(offset, oldLength, prefix)
                }
                val size = text.length + changes.sumOf { (_, old, new) -> new.length - old }
                if (changes.isEmpty() || !checkEditorLength(size) ||
                    editor.getTextClone().toString() != text
                ) return@setItems
                editor.changeTextWithHistory { editable ->
                    // Remove prefixes first so the length filter cannot clip an intermediate edit.
                    changes.asReversed().forEach { (offset, old, _) ->
                        if (old > 0) editable.delete(offset, offset + old)
                    }
                    var shift = 0
                    changes.forEach { (offset, old, new) ->
                        editable.insert(offset + shift, new)
                        shift += new.length - old
                    }
                    editor.setSelection((end + shift).coerceIn(0, editable.length))
                }
            }
            .show()
    }

    private fun showTable() {
        val editor = binding.EnterBody
        val text = editor.getTextClone().toString()
        val caret = editor.selectionStart.takeIf { it in 0..text.length } ?: text.length
        lifecycleScope.launch {
            val block = withContext(Dispatchers.Default) {
                NoteTable.findAll(text).firstOrNull { caret in it.start..it.end }
            }
            if (canEdit && editor.getTextClone().toString() == text) {
                showTableEditor(text, caret, block)
            }
        }
    }

    private fun showTableEditor(text: String, caret: Int, block: NoteTable.Block?) {
        val editor = binding.EnterBody
        val start = block?.start ?: (text.indexOf('\n', caret).takeIf { it >= 0 } ?: text.length)
        val end = block?.end ?: start

        fun open(table: NoteTable) {
            NoteTableDialog(this, DialogNoteTableBinding.inflate(layoutInflater), table) { updated ->
                if (editor.getTextClone().toString() != text) {
                    showToast(R.string.editor_text_changed)
                    false
                } else if (block != null && updated == table) {
                    true
                } else {
                    val before = if (block == null && start > 0) "\n\n" else ""
                    val after = if (block == null && end < text.length) "\n" else ""
                    val value = before + updated.encode() + after
                    if (!checkEditorLength(text.length - (end - start) + value.length)) {
                        false
                    } else {
                        editor.changeTextWithHistory { editable ->
                            editable.replace(start, end, value)
                            editor.requestFocus()
                            editor.setSelection(start + value.length - after.length)
                        }
                        true
                    }
                }
            }.show()
        }

        if (block != null) {
            open(block.table)
        } else {
            val dimensions = DialogNoteTableSizeBinding.inflate(layoutInflater)
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(R.string.editor_insert_table)
                .setView(dimensions.root)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.editor_table, null)
                .show()
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val rows = dimensions.tableRows.text.toString().toIntOrNull()
                val columns = dimensions.tableColumns.text.toString().toIntOrNull()
                if (rows == null || columns == null || rows !in 1..NoteTable.MAX_ROWS ||
                    columns !in 1..NoteTable.MAX_COLUMNS
                ) {
                    showToast(
                        getString(
                            R.string.editor_table_size_error,
                            NoteTable.MAX_ROWS,
                            NoteTable.MAX_COLUMNS,
                        )
                    )
                } else {
                    dialog.dismiss()
                    open(NoteTable(List(rows) { List(columns) { "" } }))
                }
            }
        }
    }

    private fun checkEditorLength(size: Int): Boolean {
        if (size <= MAX_BODY_CHAR_LENGTH) return true
        showToast(getString(R.string.editor_length_limit, MAX_BODY_CHAR_LENGTH))
        return false
    }

    private fun setupMovementMethod() {
        val movementMethod = LinkMovementMethod(attachmentClick = { text, offset ->
            val reference = text.getSpans(offset, offset, InlineImageReference::class.java)
                .firstOrNull { it.name.startsWith(INLINE_FILE_PREFIX) }
            val fileName = reference?.name?.removePrefix(INLINE_FILE_PREFIX)
            val file = notallyModel.files.value.firstOrNull { it.localName == fileName }
            if (file != null && reference != null &&
                text.subSequence(text.getSpanStart(reference), text.getSpanEnd(reference))
                    .toString() == reference.name.inlineAttachmentText()
            ) {
                if (file.mimeType.startsWith("video/")) showVideoPreview(file)
                else openFileAttachment(file)
                true
            } else false
        }) { span ->
            val items =
                if (span.url.isNoteUrl()) {
                    if (canEdit) {
                        arrayOf(
                            getString(R.string.open_note),
                            getString(R.string.remove_link),
                            getString(R.string.change_note),
                            getString(R.string.edit),
                        )
                    } else arrayOf(getString(R.string.open_note))
                } else {
                    if (canEdit) {
                        arrayOf(
                            getString(R.string.open_link),
                            getString(R.string.copy),
                            getString(R.string.remove_link),
                            getString(R.string.edit),
                        )
                    } else arrayOf(getString(R.string.open_link), getString(R.string.copy))
                }
            MaterialAlertDialogBuilder(this)
                .setTitle(
                    if (span.url.isNoteUrl())
                        "${getString(R.string.note)}: ${
                            binding.EnterBody.getSpanText(span)
                        }"
                    else span.url
                )
                .setItems(items) { _, which ->
                    when (which) {
                        0 -> openLink(span)
                        1 ->
                            if (span.url.isNoteUrl()) {
                                removeLink(span)
                            } else copyLink(span)
                        2 ->
                            if (span.url.isNoteUrl()) {
                                actionHandler.updateNoteLink(span)
                            } else removeLink(span)
                        3 -> editLink(span)
                    }
                }
                .show()
        }
        binding.EnterBody.movementMethod = movementMethod
    }

    private fun showVideoPreview(file: FileAttachment) {
        videoPreview?.dismiss()
        val video = VideoView(this)
        val frame = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            minimumHeight = (180 * resources.displayMetrics.density).toInt()
            addView(
                video,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, minimumHeight, Gravity.CENTER,
                ),
            )
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(file.originalName)
            .setView(frame)
            .setPositiveButton(R.string.editor_video_play, null)
            .setNeutralButton(R.string.editor_open_attachment, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        videoPreview = dialog
        dialog.setOnDismissListener {
            video.stopPlayback()
            if (videoPreview === dialog) videoPreview = null
        }
        dialog.show()
        val toggle = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        toggle.isEnabled = false
        video.setOnPreparedListener { toggle.isEnabled = true }
        video.setOnCompletionListener { toggle.setText(R.string.editor_video_play) }
        video.setOnErrorListener { _, _, _ ->
            toggle.isEnabled = false
            showToast(getString(R.string.editor_video_preview_unavailable))
            true
        }
        toggle.setOnClickListener {
            if (video.isPlaying) {
                video.pause()
                toggle.setText(R.string.editor_video_play)
            } else {
                video.start()
                toggle.setText(R.string.editor_video_pause)
            }
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            dialog.dismiss()
            openFileAttachment(file)
        }
        video.setVideoURI(attachmentVideoUri(file.localName))
    }

    private fun openLink(span: URLSpan) {
        span.url?.let {
            if (it.isNoteUrl()) {
                span.navigateToNote()
            } else {
                openLink(span.url)
            }
        }
    }

    private fun editLink(span: URLSpan) {
        binding.EnterBody.showEditDialog(span)
    }

    private fun copyLink(span: URLSpan) {
        copyToClipBoard(span.url)
        showToast(R.string.copied_link)
    }

    private fun removeLink(span: URLSpan) {
        binding.EnterBody.removeSpanWithHistory(
            span,
            span.url.isNoteUrl() || span.url == binding.EnterBody.getSpanText(span),
        )
    }

    private fun openLink(url: String) {
        val uri = Uri.parse(url)
        val intent = Intent(Intent.ACTION_VIEW, uri).wrapWithChooser(this)
        try {
            startActivity(intent)
        } catch (exception: Exception) {
            showToast(R.string.cant_open_link)
        }
    }

    private fun URLSpan.navigateToNote() {
        openNote(this.url.getNoteIdFromUrl(), this.url.getNoteTypeFromUrl())
    }

    companion object {
        private const val EXTRA_TITLE_FOCUSED = "editor.titleFocused"
        private const val EXTRA_SELECTION_START = "notallyx.intent.extra.EXTRA_SELECTION_START"
        private const val EXTRA_SELECTION_END = "notallyx.intent.extra.EXTRA_SELECTION_END"
    }
}
