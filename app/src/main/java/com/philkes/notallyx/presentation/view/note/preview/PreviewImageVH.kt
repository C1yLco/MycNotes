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

class PreviewImageVH(
    private val binding: RecyclerPreviewImageBinding,
    private val showInBody: Boolean,
    onClick: ((position: Int) -> Unit),
) : RecyclerView.ViewHolder(binding.root) {

    init {
        if (showInBody) {
            binding.root.layoutParams = binding.root.layoutParams.apply { height = WRAP_CONTENT }
            binding.ImageView.apply {
                layoutParams = layoutParams.apply { height = WRAP_CONTENT }
                adjustViewBounds = true
                maxHeight = 16_000
                scaleType = ImageView.ScaleType.FIT_CENTER
                minimumHeight = (48 * resources.displayMetrics.density).toInt()
            }
        }
        binding.root.setOnClickListener { onClick(absoluteAdapterPosition) }
    }

    fun bind(file: File?) {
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
                        return false
                    }
                }
            )
            .into(binding.ImageView)
    }
}
