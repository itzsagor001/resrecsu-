package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.data.Recording
import com.example.data.RecordingDatabase
import com.example.data.RecordingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var mediaRecorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var startTimeMs: Long = 0L

    private val serviceScope = CoroutineScope(Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) return START_NOT_STICKY

        val action = intent.action
        if (action == ACTION_STOP) {
            stopRecording()
            return START_NOT_STICKY
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
        val resultData = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        val width = intent.getIntExtra(EXTRA_WIDTH, 1080)
        val height = intent.getIntExtra(EXTRA_HEIGHT, 1920)
        val density = intent.getIntExtra(EXTRA_DENSITY, 320)
        val bitrate = intent.getIntExtra(EXTRA_BITRATE, 8000000)
        val fps = intent.getIntExtra(EXTRA_FPS, 30)
        val recordAudio = intent.getBooleanExtra(EXTRA_RECORD_AUDIO, false)

        if (resultCode != -1 && resultData != null) {
            startForegroundServiceNotification()
            startRecording(resultCode, resultData, width, height, density, bitrate, fps, recordAudio)
        } else {
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun startForegroundServiceNotification() {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MIUI Screen Recorder")
            .setContentText("Screen recording is in progress...")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop Recording", stopPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startRecording(
        resultCode: Int,
        resultData: Intent,
        width: Int,
        height: Int,
        density: Int,
        bitrate: Int,
        fps: Int,
        recordAudio: Boolean
    ) {
        try {
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)

            if (mediaProjection == null) {
                Log.e(TAG, "Failed to get MediaProjection")
                _isRecordingFlow.value = false
                stopSelf()
                return
            }

            setupMediaRecorder(width, height, bitrate, fps, recordAudio)
            mediaRecorder?.start()
            startTimeMs = System.currentTimeMillis()

            virtualDisplay = mediaProjection?.createVirtualDisplay(
                "ScreenCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mediaRecorder?.surface,
                null,
                null
            )

            _isRecordingFlow.value = true
            _currentRecordingNameFlow.value = recordingFile?.name ?: "Screen_Record"
            Log.d(TAG, "Screen recording started successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Error starting screen recording: ${e.message}", e)
            _isRecordingFlow.value = false
            stopSelf()
        }
    }

    @Suppress("DEPRECATION")
    private fun setupMediaRecorder(
        width: Int,
        height: Int,
        bitrate: Int,
        fps: Int,
        recordAudio: Boolean
    ) {
        val moviesDir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "MIUI_REC_${timeStamp}.mp4"
        recordingFile = File(moviesDir, fileName)

        mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            MediaRecorder()
        }.apply {
            if (recordAudio) {
                setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (recordAudio) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(44100)
                setAudioEncodingBitRate(128000)
            }
            setVideoSize(width, height)
            setVideoFrameRate(fps)
            setVideoEncodingBitRate(bitrate)
            setOutputFile(recordingFile?.absolutePath)
            prepare()
        }
    }

    private fun stopRecording() {
        Log.d(TAG, "Stopping screen recording")
        try {
            mediaRecorder?.stop()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Runtime exception stopping media recorder (video too short?): ${e.message}")
            // If stopping failed (e.g., recorded for less than 1 second), delete file
            recordingFile?.let { if (it.exists()) it.delete() }
            recordingFile = null
        } finally {
            mediaRecorder?.release()
            mediaRecorder = null
        }

        virtualDisplay?.release()
        virtualDisplay = null

        mediaProjection?.stop()
        mediaProjection = null

        _isRecordingFlow.value = false
        _currentRecordingNameFlow.value = ""

        recordingFile?.let { file ->
            if (file.exists() && file.length() > 0) {
                val duration = System.currentTimeMillis() - startTimeMs
                saveRecordingToDatabase(file, duration)
            }
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun saveRecordingToDatabase(file: File, durationMs: Long) {
        serviceScope.launch {
            try {
                val db = RecordingDatabase.getDatabase(applicationContext)
                val repo = RecordingRepository(db.recordingDao())
                val timeStamp = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date())
                val recording = Recording(
                    title = "Screen Record $timeStamp",
                    filePath = file.absolutePath,
                    durationMs = durationMs,
                    fileSize = file.length(),
                    timestamp = System.currentTimeMillis(),
                    resolution = "1080p" // Default representation
                )
                val id = repo.insert(recording)
                Log.d(TAG, "Recording saved to database with ID: $id")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save recording metadata: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        stopRecording()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ScreenCaptureService"
        private const val CHANNEL_ID = "ScreenCaptureChannel"
        private const val NOTIFICATION_ID = 23942

        const val ACTION_STOP = "com.example.service.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_DENSITY = "density"
        const val EXTRA_BITRATE = "bitrate"
        const val EXTRA_FPS = "fps"
        const val EXTRA_RECORD_AUDIO = "record_audio"

        private val _isRecordingFlow = MutableStateFlow(false)
        val isRecordingFlow: StateFlow<Boolean> = _isRecordingFlow

        private val _currentRecordingNameFlow = MutableStateFlow("")
        val currentRecordingNameFlow: StateFlow<String> = _currentRecordingNameFlow

        private fun createNotificationChannel() {
            // Channel is created automatically on start if needed (implemented in Service creation)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "MIUI Screen Recorder Background Service",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shows screen recording notifications and stop action"
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }
}
