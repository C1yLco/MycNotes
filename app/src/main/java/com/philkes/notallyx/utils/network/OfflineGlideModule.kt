package com.philkes.notallyx.utils.network

import android.content.Context
import androidx.annotation.Keep
import com.bumptech.glide.Glide
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.Registry
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.module.GlideModule
import java.io.InputStream

/** Remote images stay disabled even while a backup is running. */
@Keep
@Suppress("DEPRECATION")
class OfflineGlideModule : GlideModule {
    override fun applyOptions(context: Context, builder: GlideBuilder) = Unit

    override fun registerComponents(context: Context, glide: Glide, registry: Registry) {
        // Glide's URL, HTTP URI and HTTP string loaders all delegate to the GlideUrl loader.
        registry.replace(GlideUrl::class.java, InputStream::class.java, OfflineUrlFactory)
    }

    private object OfflineUrlFactory : ModelLoaderFactory<GlideUrl, InputStream> {
        override fun build(factory: MultiModelLoaderFactory): ModelLoader<GlideUrl, InputStream> =
            object : ModelLoader<GlideUrl, InputStream> {
                override fun handles(model: GlideUrl) = false

                override fun buildLoadData(
                    model: GlideUrl,
                    width: Int,
                    height: Int,
                    options: Options,
                ): ModelLoader.LoadData<InputStream>? = null
            }

        override fun teardown() = Unit
    }
}
