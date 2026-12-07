package com.philkes.notallyx.presentation.view.note.preview

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.philkes.notallyx.databinding.RecyclerPreviewImageBinding
import com.philkes.notallyx.utils.security.attachmentImageUri
import java.io.File
import kotlin.math.roundToInt

class PreviewImageVH(
    private val binding: RecyclerPreviewImageBinding,
    private val showInBody: Boolean,
    onClick: ((position: Int) -> Unit),
) : RecyclerView.ViewHolder(binding.root) {

    private var bodyImageRatio: Double? = null

    private fun resizeBodyImage() {
        val width = binding.root.width
        val ratio = bodyImageRatio
        if (width <= 0 || ratio == null) return
        val height = (width * ratio).roundToInt().coerceIn(1, 16_000)
        val image = binding.ImageView
        if (image.layoutParams.height != height) {
            image.layoutParams = image.layoutParams.apply { this.height = height }
        }
    }

    init {
        if (showInBody) {
            binding.root.layoutParams = binding.root.layoutParams.apply { height = WRAP_CONTENT }
            binding.ImageView.apply {
                layoutParams = layoutParams.apply { height = WRAP_CONTENT }
                scaleType = ImageView.ScaleType.FIT_CENTER
                minimumHeight = (48 * resources.displayMetrics.density).toInt()
            }
            binding.root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                if (right - left != oldRight - oldLeft) resizeBodyImage()
            }
        }
        binding.root.setOnClickListener { onClick(absoluteAdapterPosition) }
    }

    fun bind(file: File?) {
        if (showInBody) {
            bodyImageRatio = null
            binding.ImageView.layoutParams = binding.ImageView.layoutParams.apply {
                height = WRAP_CONTENT
            }
        }
        if (file == null) {
            Glide.with(binding.ImageView).clear(binding.ImageView)
            binding.Message.visibility = View.VISIBLE
            return
        }
        binding.Message.visibility = View.GONE

        val request = Glide.with(binding.ImageView)
            .load(binding.root.context.attachmentImageUri(file.name))
        if (showInBody) {
            // Limit the decode, not the attachment's aspect ratio or the original file.
            request.override(768, 4096).fitCenter()
        } else {
            request.centerCrop().transition(DrawableTransitionOptions.withCrossFade())
        }
        request
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .listener(
                object : RequestListener<Drawable> {

                    override fun onLoadFailed(
                        e: GlideException?,
                        model: Any?,
                        target: Target<Drawable>?,
                        isFirstResource: Boolean,
                    ): Boolean {
                        binding.Message.visibility = View.VISIBLE
                        return false
                    }

                    override fun onResourceReady(
                        resource: Drawable?,
                        model: Any?,
                        target: Target<Drawable>?,
                        dataSource: DataSource?,
                        isFirstResource: Boolean,
                    ): Boolean {
                        if (showInBody && resource != null &&
                            resource.intrinsicWidth > 0 && resource.intrinsicHeight > 0
                        ) {
                            bodyImageRatio =
                                resource.intrinsicHeight.toDouble() / resource.intrinsicWidth
                            resizeBodyImage()
                        }
                        return false
                    }
                }
            )
            .into(binding.ImageView)
    }
}
