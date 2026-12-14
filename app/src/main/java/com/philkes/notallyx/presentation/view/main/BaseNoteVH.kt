package com.philkes.notallyx.presentation.view.main

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.View.GONE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.FileAttachment
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.databinding.RecyclerBaseNoteBinding
import com.philkes.notallyx.presentation.bindLabels
import com.philkes.notallyx.presentation.displayFormattedTimestamp
import com.philkes.notallyx.presentation.dp
import com.philkes.notallyx.presentation.extractColor
import com.philkes.notallyx.presentation.getQuantityString
import com.philkes.notallyx.presentation.setCompoundDrawableTint
import com.philkes.notallyx.presentation.setControlsContrastColorForAllViews
import com.philkes.notallyx.presentation.setTextSizeSp
import com.philkes.notallyx.presentation.setupReminderChip
import com.philkes.notallyx.presentation.view.misc.ItemListener
import com.philkes.notallyx.presentation.view.misc.highlightableview.HighlightableTextView
import com.philkes.notallyx.presentation.view.misc.highlightableview.SEARCH_SNIPPET_ITEM_LINES
import com.philkes.notallyx.presentation.view.note.listitem.init
import com.philkes.notallyx.presentation.viewmodel.preference.DateFormat
import com.philkes.notallyx.presentation.viewmodel.preference.NotesSortBy
import com.philkes.notallyx.presentation.viewmodel.preference.TimeFormat
import com.philkes.notallyx.presentation.viewmodel.preference.displayBodySize
import com.philkes.notallyx.presentation.viewmodel.preference.displaySmallerSize
import com.philkes.notallyx.presentation.viewmodel.preference.displayTitleSize
import com.philkes.notallyx.utils.security.attachmentImageUri
import java.io.File

data class BaseNoteVHPreferences(
    val textSize: Float,
    val maxItems: Int,
    val maxLines: Int,
    val maxTitleLines: Int,
    val hideLabels: Boolean,
    val hideImages: Boolean,
    val sortedBy: NotesSortBy,
    val autoCheckParent: Boolean,
)

class BaseNoteVH(
    private val binding: RecyclerBaseNoteBinding,
    private val dateFormat: DateFormat,
    private val timeFormat: TimeFormat,
    private val preferences: BaseNoteVHPreferences,
    listener: ItemListener,
) : RecyclerView.ViewHolder(binding.root) {

    internal var overviewPage: OverviewPage? = null
    private var searchKeyword: String = ""

    fun setSearchKeyword(keyword: String) {
        this.searchKeyword = keyword
    }

    init {

        binding.apply {
            val titleTextSize = preferences.textSize.displayTitleSize
            val bodyTextSize = preferences.textSize.displayBodySize
            Title.setTextSizeSp(titleTextSize)
            Date.setTextSizeSp(bodyTextSize)
            Note.setTextSizeSp(bodyTextSize)

            Title.maxLines = preferences.maxTitleLines
            Note.maxLines = preferences.maxLines

            root.setOnClickListener { listener.onClick(absoluteAdapterPosition) }

            root.setOnLongClickListener {
                listener.onLongClick(absoluteAdapterPosition)
                return@setOnLongClickListener true
            }

            ReminderChip.setOnClickListener { listener.onReminderClick(absoluteAdapterPosition) }
            ReminderChip.setOnLongClickListener {
                listener.onLongClick(absoluteAdapterPosition)
                return@setOnLongClickListener true
            }
        }
    }

    fun updateCheck(checked: Boolean) {
        binding.root.strokeWidth = if (checked) 2.dp else 0
        binding.root.isChecked = checked
    }

    fun bind(baseNote: BaseNote, imageRoot: File?, checked: Boolean, sortBy: NotesSortBy) {
        updateCheck(checked)
        val page = overviewPage
        binding.TaskProgress.isVisible = false
        binding.ChecklistProgress.isVisible = false
        when (baseNote.type) {
            Type.NOTE -> bindNote(baseNote, searchKeyword)
            Type.LIST -> bindList(baseNote, searchKeyword)
        }
        val (date, datePrefixResId) =
            when (sortBy) {
                NotesSortBy.CREATION_DATE -> Pair(baseNote.timestamp, R.string.creation_date)
                NotesSortBy.MODIFIED_DATE ->
                    Pair(baseNote.modifiedTimestamp, R.string.modified_date)
                else -> Pair(null, null)
            }
        binding.Date.apply {
            displayFormattedTimestamp(date, dateFormat, timeFormat, datePrefixResId)
            setTextSizeSp(preferences.textSize.displaySmallerSize)
        }

        setImages(baseNote.images, imageRoot)
        setFiles(baseNote.files)

        binding.Title.apply {
            isVisible = baseNote.title.isNotEmpty()
            updatePadding(
                bottom =
                    if (baseNote.hasNoContents() || shouldOnlyDisplayTitle(baseNote)) 0 else 8.dp
            )
            if (searchKeyword.isNotBlank()) {
                val snippet = extractSearchSnippet(baseNote.title, searchKeyword)
                if (snippet != null) {
                    showSearchSnippet(snippet)
                } else text = baseNote.title
            } else text = baseNote.title

            setCompoundDrawablesWithIntrinsicBounds(
                if (baseNote.type == Type.LIST && preferences.maxItems < 1)
                    R.drawable.checkbox_small
                else 0,
                0,
                0,
                0,
            )
        }

        if (baseNote.isEmpty()) {
            binding.Title.apply {
                setText(baseNote.getEmptyMessage())
                isVisible = true
            }
        }
        binding.ReminderChip.setupReminderChip(
            baseNote,
            dateFormat,
            timeFormat,
            preferences.textSize.displaySmallerSize,
        )
        val cardColor = setColor(baseNote.color)

        if (page != null) styleOverview(page, baseNote.type, cardColor)

        // Bind labels after the card's recursive tint so the label keeps its own background.
        if (preferences.hideLabels) {
            binding.LabelGroup.visibility = GONE
        } else {
            binding.LabelGroup.bindLabels(
                baseNote.labels,
                preferences.textSize,
                binding.Note.isVisible || binding.Title.isVisible,
                color = cardColor,
            )
        }
    }

    private fun styleOverview(page: OverviewPage, type: Type, cardColor: Int) {
        binding.apply {
            val context = root.context
            val accent = page.accent(context)
            val mixed = page == OverviewPage.ALL
            root.cardElevation = 1.dp.toFloat()
            Title.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            Note.alpha = 0.8f
            Note.maxLines = Note.maxLines.coerceAtMost(4)
            TypeMarker.apply {
                val kind = if (type == Type.LIST) OverviewPage.TASKS else OverviewPage.NOTES
                isVisible = true
                updateLayoutParams<ViewGroup.LayoutParams> {
                    height = if (mixed) 26.dp else 4.dp
                }
                backgroundTintList = null
                background =
                    GradientDrawable().apply {
                        cornerRadius = 10.dp.toFloat()
                        setColor(if (mixed) ColorUtils.blendARGB(cardColor, accent, 0.15f) else accent)
                    }
                setImageResource(if (mixed) kind.icon else 0)
                setColorFilter(accent)
                contentDescription = if (mixed) context.getString(kind.title) else null
            }
            if (type == Type.LIST) {
                TaskProgress.setIndicatorColor(accent)
                TaskProgress.trackColor = ColorUtils.blendARGB(cardColor, accent, 0.2f)
                ChecklistProgress.setTextColor(accent)
                ItemsRemaining.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                LinearLayout.children.filterIsInstance<HighlightableTextView>().forEach {
                    if (it.isVisible) it.setCompoundDrawableTint(accent)
                }
            }
        }
    }

    private fun bindNote(baseNote: BaseNote, keyword: String) {
        binding.LinearLayout.visibility = GONE
        val preview = noteCardText(baseNote.body, baseNote.spans)
        binding.Note.apply {
            val snippet = if (keyword.isBlank()) null else extractSearchSnippet(preview.toString(), keyword)
            if (snippet == null) text = preview else showSearchSnippet(snippet)

            val titleOnly = preferences.maxLines < 1
            maxLines = if (titleOnly) 1 else preferences.maxLines
            isVisible = preview.isNotBlank() && (!titleOnly || baseNote.title.isEmpty())
        }
    }

    /** Shows a snippet of ListItems around the ListItem that contains keyword */
    private fun LinearLayout.bindListSearch(
        initializedItems: List<ListItem>,
        keyword: String,
        isTitleEmpty: Boolean,
    ) {
        binding.LinearLayout.visibility = VISIBLE
        val keywordItemIdx = initializedItems.indexOfFirst {
            it.body.contains(keyword, ignoreCase = true)
        }
        if (keywordItemIdx == -1) {
            return bindList(initializedItems, isTitleEmpty, preferences.textSize.displayBodySize)
        }
        val listItemViews = children.filterIsInstance(HighlightableTextView::class.java).toList()
        listItemViews.forEach { it.visibility = GONE }
        val startItemIdx = (keywordItemIdx - SEARCH_SNIPPET_ITEM_LINES).coerceAtLeast(0)
        val endItemIdx =
            (keywordItemIdx + SEARCH_SNIPPET_ITEM_LINES).coerceAtMost(initializedItems.lastIndex)
        (startItemIdx..endItemIdx).forEachIndexed { viewIdx, itemIdx ->
            listItemViews[viewIdx].apply {
                val item = initializedItems[itemIdx]
                text = item.body
                if (itemIdx == keywordItemIdx) {
                    highlight(keyword)
                }
                handleChecked(this, item.checked)
                visibility = VISIBLE
                updateLayoutParams<LinearLayout.LayoutParams> {
                    marginStart = if (item.isChild) 20.dp else 0
                }
            }
        }
        bindItemsRemaining(initializedItems.size, endItemIdx - startItemIdx + 1)
    }

    private fun bindList(baseNote: BaseNote, keyword: String) {
        binding.Note.visibility = GONE
        val initializedItems =
            baseNote.items.init(autoCheckParent = preferences.autoCheckParent)
        if (baseNote.items.isEmpty()) {
            binding.LinearLayout.visibility = GONE
            return
        }
        val items = if (overviewPage != null) initializedItems else baseNote.items
        val completed = items.count { it.checked }
        val total = items.size
        binding.ChecklistProgress.apply {
            isVisible = true
            text = context.getString(R.string.todo_progress, completed, total)
            contentDescription = context.getString(R.string.todo_progress_accessible, completed, total)
        }
        if (overviewPage != null) {
            binding.TaskProgress.apply {
                max = total
                progress = completed
                isVisible = true
            }
        }
        if (keyword.isBlank()) {
            bindList(
                initializedItems,
                baseNote.title.isEmpty(),
                preferences.textSize.displayBodySize,
            )
            return
        }
        binding.LinearLayout.bindListSearch(initializedItems, keyword, baseNote.title.isEmpty())
    }

    private fun bindItemsRemaining(totalItems: Int, displayedItems: Int) {
        if (displayedItems > 0 && totalItems > displayedItems) {
            binding.ItemsRemaining.apply {
                visibility = VISIBLE
                val remaining = totalItems - displayedItems
                text =
                    if (overviewPage != null) context.getString(R.string.overview_more_items, remaining)
                    else remaining.toString()
            }
        } else binding.ItemsRemaining.visibility = GONE
    }

    private fun bindList(initializedItems: List<ListItem>, isTitleEmpty: Boolean, textSize: Float) {
        binding.apply {
            val count =
                if (overviewPage != null) {
                    previewCount(initializedItems.size, preferences.maxItems, isTitleEmpty)
                } else preferences.maxItems
            bindItemsRemaining(initializedItems.size, count)
            if (initializedItems.isEmpty()) {
                LinearLayout.visibility = GONE
            } else {
                LinearLayout.visibility = VISIBLE
                val forceShowFirstItem = preferences.maxItems < 1 && isTitleEmpty
                val filteredList =
                    initializedItems.take(if (forceShowFirstItem) 1 else count)
                LinearLayout.children
                    .filterIsInstance(HighlightableTextView::class.java)
                    .forEachIndexed { index, view ->
                        if (index < filteredList.size) {
                            val item = filteredList[index]
                            view.apply {
                                text = item.body
                                handleChecked(this, item.checked)
                                visibility = VISIBLE
                                updateLayoutParams<LinearLayout.LayoutParams> {
                                    marginStart = if (item.isChild) 20.dp else 0
                                }
                                if (overviewPage != null) {
                                    maxLines = 1
                                    ellipsize = TextUtils.TruncateAt.END
                                    alpha = if (item.checked) 0.6f else 0.9f
                                    paintFlags =
                                        if (item.checked) paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                                        else paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                                    updatePadding(bottom = if (index == filteredList.lastIndex) 0 else 6.dp)
                                } else if (index == filteredList.lastIndex) {
                                    updatePadding(bottom = 0)
                                }
                                setTextSizeSp(textSize)
                            }
                        } else view.visibility = GONE
                    }
            }
        }
    }

    private fun setColor(color: String): Int =
        binding.root.run {
            val surface = context.getColor(R.color.design_card)
            val colorInt = ColorUtils.blendARGB(surface, context.extractColor(color), 0.22f)
            setCardBackgroundColor(colorInt)
            setControlsContrastColorForAllViews(colorInt)
            colorInt
        }

    private fun setImages(images: List<FileAttachment>, mediaRoot: File?) {
        binding.apply {
            if (images.isNotEmpty() && !preferences.hideImages) {
                ImageLayout.visibility = VISIBLE
                val image = images[0]
                val file = if (mediaRoot != null) File(mediaRoot, image.localName) else null
                if (file != null) {
                    ImageView.visibility = VISIBLE
                    Message.visibility = GONE
                    Glide.with(ImageView.context)
                        .load(ImageView.context.attachmentImageUri(file.name))
                        .centerCrop()
                        .transition(DrawableTransitionOptions.withCrossFade())
                        .diskCacheStrategy(DiskCacheStrategy.NONE)
                        .listener(
                            object : RequestListener<Drawable> {

                                override fun onLoadFailed(
                                    e: GlideException?,
                                    model: Any?,
                                    target: Target<Drawable>?,
                                    isFirstResource: Boolean,
                                ): Boolean {
                                    Message.visibility = VISIBLE
                                    ImageView.visibility = GONE
                                    return false
                                }

                                override fun onResourceReady(
                                    resource: Drawable?,
                                    model: Any?,
                                    target: Target<Drawable>?,
                                    dataSource: DataSource?,
                                    isFirstResource: Boolean,
                                ): Boolean {
                                    return false
                                }
                            }
                        )
                        .into(ImageView)
                } else {
                    Glide.with(ImageView.context).clear(ImageView)
                    ImageView.visibility = GONE
                    Message.visibility = VISIBLE
                }
                if (images.size > 1) {
                    ImageViewMore.apply {
                        text = images.size.toString()
                        visibility = VISIBLE
                    }
                } else {
                    ImageViewMore.visibility = GONE
                }
            } else {
                ImageLayout.visibility = GONE
                Message.visibility = GONE
                ImageViewMore.visibility = GONE
                ImageView.visibility = GONE
                Glide.with(ImageView.context).clear(ImageView)
            }
        }
    }

    private fun setFiles(files: List<FileAttachment>) {
        binding.apply {
            FileViewLayout.isVisible = files.isNotEmpty()
            FileView.text = files.firstOrNull()?.originalName.orEmpty()
            val more = (files.size - 1).coerceAtLeast(0)
            FileViewMore.apply {
                isVisible = more > 0
                text = if (more > 0) "+$more" else ""
                contentDescription = if (more > 0) getQuantityString(R.plurals.more_files, more) else null
            }
        }
    }

    private fun shouldOnlyDisplayTitle(baseNote: BaseNote) =
        when (baseNote.type) {
            Type.NOTE -> preferences.maxLines < 1
            Type.LIST -> preferences.maxItems < 1
        }

    private fun BaseNote.isEmpty() = title.isBlank() && hasNoContents() && images.isEmpty()

    private fun BaseNote.hasNoContents() = body.isEmpty() && items.isEmpty()

    private fun BaseNote.getEmptyMessage() =
        when (type) {
            Type.NOTE -> R.string.empty_note
            Type.LIST -> R.string.empty_list
        }

    private fun handleChecked(textView: TextView, checked: Boolean) {
        if (checked) {
            textView.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.checkbox_16,
                0,
                0,
                0,
            )
        } else
            textView.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.checkbox_outline_16,
                0,
                0,
                0,
            )
    }
}
