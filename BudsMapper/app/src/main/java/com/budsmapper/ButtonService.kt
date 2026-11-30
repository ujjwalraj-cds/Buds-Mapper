package com.budsmapper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.KeyEvent

/**
 * Keeps an active media session so Android routes the buds' media commands here.
 * Each command runs the action you assigned. Commands with no assignment are
 * passed on to your music app so everything keeps working normally.
 */
class ButtonService : Service() {

    companion object {
        @Volatile
        var instance: ButtonService? = null

        /**
         * Controls the current music/video app. Uses its media session directly when
         * media access is granted (reliable); otherwise falls back to re-sending the key.
         */
        fun relay(ctx: Context, keyCode: Int) {
            if (controlViaSessions(ctx, keyCode)) return
            val svc = instance
            if (svc != null) svc.relayInternal(keyCode) else sendKey(ctx, keyCode)
        }

        private fun controlViaSessions(ctx: Context, keyCode: Int): Boolean {
            return try {
                val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                val comp = ComponentName(ctx, MediaAccessService::class.java)
                val controllers = msm.getActiveSessions(comp).filter { it.packageName != ctx.packageName }
                if (controllers.isEmpty()) return false
                val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                val target = playing ?: controllers.first()
                val tc = target.transportControls
                val app = target.packageName
                when (Triggers.group(keyCode)) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        tc.skipToNext()
                        Store.setLastAction(ctx, "Next track sent to $app")
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        tc.skipToPrevious()
                        Store.setLastAction(ctx, "Previous track sent to $app")
                    }
                    else -> {
                        // Play / Pause is always a toggle based on what the player is really doing,
                        // because the buds may send "pause" even when the music is already paused.
                        if (playing != null) {
                            tc.pause()
                            instance?.reportPlaying(false)
                            Store.setLastAction(ctx, "Paused $app")
                        } else {
                            tc.play()
                            instance?.reportPlaying(true)
                            Store.setLastAction(ctx, "Resumed $app")
                        }
                    }
                }
                true
            } catch (e: Exception) {
                false // no media access yet, or no player running
            }
        }

        fun sendKey(ctx: Context, keyCode: Int) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private var session: MediaSession? = null
    private var silence: AudioTrack? = null
    private val main = Handler(Looper.getMainLooper())
    private val reactivate = Runnable {
        session?.isActive = true
        try { silence?.play() } catch (e: Exception) { }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startAsForeground()

        val s = MediaSession(this, "BudsMapper")
        s.setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                @Suppress("DEPRECATION")
                val ev: KeyEvent? = if (Build.VERSION.SDK_INT >= 33) {
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                } else {
                    mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                }
                if (ev != null && ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                    handle(ev.keyCode)
                }
                return true
            }
        })
        s.setPlaybackState(buildState(true))
        s.isActive = true
        session = s

        startSilence()
    }

    private fun handle(rawKey: Int) {
        val group = Triggers.group(rawKey)
        Store.setLastKey(this, Triggers.all[group] ?: "Key $rawKey")
        val task = Store.mapping(this, group)
        main.post {
            if (task != null) {
                Runner.run(applicationContext, task)
            } else {
                // Default behaviour when nothing is assigned
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                when (rawKey) {
                    KeyEvent.KEYCODE_VOLUME_UP ->
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    KeyEvent.KEYCODE_VOLUME_DOWN ->
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    else -> relay(applicationContext, rawKey)
                }
            }
        }
    }

    private var assumedPlaying = true

    private fun buildState(playing: Boolean): PlaybackState =
        PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_STOP
            )
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, 0L, if (playing) 1f else 0f)
            .build()

    /** Keeps the state we report to the phone (and so to the buds) in step with the real player. */
    fun reportPlaying(playing: Boolean) {
        assumedPlaying = playing
        session?.setPlaybackState(buildState(playing))
    }

    fun relayInternal(rawKeyCode: Int) {
        // Play, pause, stop and headset hook are all one toggle: send a real play/pause key.
        val isToggle = Triggers.group(rawKeyCode) == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        val keyCode = if (isToggle) KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE else rawKeyCode
        if (isToggle) {
            reportPlaying(!assumedPlaying)
            Store.setLastAction(this, "Sent play/pause key (media access not granted)")
        } else {
            Store.setLastAction(this, "Sent media key (media access not granted)")
        }
        main.removeCallbacks(reactivate)
        session?.isActive = false
        try { silence?.pause() } catch (e: Exception) { }
        sendKey(this, keyCode)
        main.postDelayed(reactivate, 700)
    }

    /** A silent looping track makes Android treat this app as the current media player. */
    private fun startSilence() {
        try {
            val rate = 8000
            val frames = rate
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(frames * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(ShortArray(frames), 0, frames)
            track.setLoopPoints(0, frames, -1)
            track.play()
            silence = track
        } catch (e: Exception) {
            // The session can still work without it on some phones.
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("buds", "Buds Mapper", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, "buds")
            .setContentTitle("Buds Mapper is running")
            .setContentText("Listening for your earbud gestures")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(1, n)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        instance = null
        main.removeCallbacks(reactivate)
        try { silence?.stop(); silence?.release() } catch (e: Exception) { }
        session?.isActive = false
        session?.release()
        super.onDestroy()
    }
}
