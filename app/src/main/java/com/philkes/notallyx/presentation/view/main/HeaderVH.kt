package com.philkes.notallyx.presentation.view.main

import android.graphics.drawable.GradientDrawable
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.philkes.notallyx.data.model.Header
import com.philkes.notallyx.databinding.RecyclerHeaderBinding
import com.philkes.notallyx.presentation.dp

class HeaderVH(private val binding: RecyclerHeaderBinding) : RecyclerView.ViewHolder(binding.root) {

    init {
        val params = binding.root.layoutParams
        if (params is StaggeredGridLayoutManager.LayoutParams) {
            params.isFullSpan = true
        }
    }

    internal fun bind(header: Header, page: OverviewPage? = null) {
        binding.root.apply {
            text = header.label
            if (page != null) {
                setAllCaps(true)
                letterSpacing = 0.08f
                compoundDrawablePadding = 8.dp
                val dot =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setSize(7.dp, 7.dp)
                        setColor(page.accent(binding.root.context))
                    }
                setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
            }
        }
    }
}
