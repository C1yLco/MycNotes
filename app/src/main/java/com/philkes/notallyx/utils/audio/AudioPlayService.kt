package com.philkes.notallyx.utils.audio

import android.app.Service
import android.content.Intent
import android.media.MediaPlayer
import android.os.IBinder
import android.util.Log
import com.philkes.notallyx.data.model.Audio
import com.philkes.notallyx.utils.SUBFOLDER_AUDIOS
import com.philkes.notallyx.utils.security.AttachmentStorage
import com.philkes.notallyx.utils.security.requireAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AudioPlayService : Service() {

    private val scope = MainScope()
    private var loading: Job? = null
    private var state = IDLE
    private var stateBeforeSeeking = -1
    private var errorType = 0
    private var errorCode = 0
    private lateinit var player: MediaPlayer

    var onStateChange: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        player =
            MediaPlayer().apply {
                setOnPreparedListener { setState(PREPARED) }
                setOnCompletionListener { setState(COMPLETED) }
                setOnSeekCompleteListener { setState(stateBeforeSeeking) }
                setOnErrorListener { _, what, extra ->
                    errorType = what
                    errorCode = extra
                    setState(ERROR)
                    return@setOnErrorListener true
                }
            }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        player.release()
    }

    override fun onBind(intent: Intent?): IBinder {
        return LocalBinder(this)
    }

    fun initialise(audio: Audio) {
        if (state != IDLE || loading?.isActive == true) return
        loading = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val file = application.requireAttachment(SUBFOLDER_AUDIOS, audio.name)
                    AttachmentStorage.openDescriptor(application, file).use { descriptor ->
                        withContext(Dispatchers.Main) {
                            player.setDataSource(descriptor.fileDescriptor)
                            setState(INITIALISED)
                            player.prepareAsync()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setIOError()
                Log.w(TAG, "Could not prepare audio attachment", e)
            }
        }
    }

    fun play() {
        when (state) {
            PREPARED,
            PAUSED,
            COMPLETED -> {
                player.start()
                setState(STARTED)
            }
            STARTED -> {
                player.pause()
                setState(PAUSED)
            }
        }
    }

    fun seek(milliseconds: Long) {
        if (state == PREPARED || state == STARTED || state == PAUSED || state == COMPLETED) {
            stateBeforeSeeking = state
            player.seekTo(milliseconds.toInt())
            setState(SEEKING)
        }
    }

    fun getState(): Int {
        return state
    }

    fun getErrorType(): Int {
        return errorType
    }

    fun getErrorCode(): Int {
        return errorCode
    }

    fun getCurrentPosition(): Int {
        return if (state != IDLE && state != INITIALISED && state != ERROR) player.currentPosition else 0
    }

    private fun setState(state: Int) {
        this.state = state
        onStateChange?.invoke()
    }

    private fun setIOError() {
        errorCode = 0
        errorType = 15
        setState(ERROR)
    }

    companion object {
        private const val TAG = "AudioPlayService"
        const val IDLE = 0
        const val INITIALISED = 1
        const val PREPARED = 2
        const val STARTED = 3
        const val PAUSED = 4
        const val SEEKING = 5
        const val COMPLETED = 6
        const val ERROR = 7
    }
}
