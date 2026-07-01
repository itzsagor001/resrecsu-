package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Recording
import com.example.data.RecordingDatabase
import com.example.data.RecordingRepository
import com.example.service.ScreenCaptureService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Timer
import java.util.TimerTask

class RecorderViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: RecordingRepository

    init {
        val database = RecordingDatabase.getDatabase(application)
        repository = RecordingRepository(database.recordingDao())
    }

    // Recordings Flow from Room
    val allRecordings: StateFlow<List<Recording>> = repository.allRecordings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Root Permission State
    private val _isRootGranted = MutableStateFlow(false)
    val isRootGranted: StateFlow<Boolean> = _isRootGranted.asStateFlow()

    private val _isCheckingRoot = MutableStateFlow(false)
    val isCheckingRoot: StateFlow<Boolean> = _isCheckingRoot.asStateFlow()

    private val _isSimulationMode = MutableStateFlow(true) // Default true for preview environment!
    val isSimulationMode: StateFlow<Boolean> = _isSimulationMode.asStateFlow()

    // Permissions State
    private val _hasMicPermission = MutableStateFlow(false)
    val hasMicPermission: StateFlow<Boolean> = _hasMicPermission.asStateFlow()

    private val _hasOverlayPermission = MutableStateFlow(false)
    val hasOverlayPermission: StateFlow<Boolean> = _hasOverlayPermission.asStateFlow()

    private val _hasNotificationPermission = MutableStateFlow(false)
    val hasNotificationPermission: StateFlow<Boolean> = _hasNotificationPermission.asStateFlow()

    // Settings
    private val _resolution = MutableStateFlow("1080p")
    val resolution: StateFlow<String> = _resolution.asStateFlow()

    private val _bitrate = MutableStateFlow(8000000) // 8 Mbps
    val bitrate: StateFlow<Int> = _bitrate.asStateFlow()

    private val _fps = MutableStateFlow(30)
    val fps: StateFlow<Int> = _fps.asStateFlow()

    private val _recordAudio = MutableStateFlow(true)
    val recordAudio: StateFlow<Boolean> = _recordAudio.asStateFlow()

    // Recording status connected to ScreenCaptureService
    val isRecording: StateFlow<Boolean> = ScreenCaptureService.isRecordingFlow
    val currentRecordingName: StateFlow<String> = ScreenCaptureService.currentRecordingNameFlow

    private val _recordingDurationSeconds = MutableStateFlow(0L)
    val recordingDurationSeconds: StateFlow<Long> = _recordingDurationSeconds.asStateFlow()

    private var durationJob: Job? = null

    init {
        checkSystemPermissions()
        checkRootAccess(silent = true)

        // Observe recording status to manage timer
        viewModelScope.launch {
            isRecording.collect { recording ->
                if (recording) {
                    startDurationTimer()
                } else {
                    stopDurationTimer()
                }
            }
        }
    }

    private fun startDurationTimer() {
        durationJob?.cancel()
        _recordingDurationSeconds.value = 0L
        durationJob = viewModelScope.launch(Dispatchers.Main) {
            while (true) {
                delay(1000)
                _recordingDurationSeconds.value += 1
            }
        }
    }

    private fun stopDurationTimer() {
        durationJob?.cancel()
        durationJob = null
        _recordingDurationSeconds.value = 0L
    }

    fun checkRootAccess(silent: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!silent) _isCheckingRoot.value = true
            val hasRoot = performRootCheck()
            _isRootGranted.value = hasRoot
            if (!silent) {
                delay(600) // Aesthetic delay to show progress spinner
                _isCheckingRoot.value = false
            }
        }
    }

    private fun performRootCheck(): Boolean {
        // Standard check for su binary or command execution
        val paths = arrayOf(
            "/system/app/Superuser.apk",
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su"
        )
        for (path in paths) {
            if (File(path).exists()) return true
        }

        var process: Process? = null
        return try {
            process = Runtime.getRuntime().exec("su")
            val os = process.outputStream
            os.write("exit\n".toByteArray())
            os.flush()
            process.waitFor() == 0
        } catch (e: Exception) {
            false
        } finally {
            process?.destroy()
        }
    }

    fun toggleSimulationMode(enabled: Boolean) {
        _isSimulationMode.value = enabled
    }

    fun checkSystemPermissions() {
        val context = getApplication<Application>().applicationContext
        
        _hasMicPermission.value = ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        _hasOverlayPermission.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }

        _hasNotificationPermission.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun updateSettings(res: String, bit: Int, frameRate: Int, audio: Boolean) {
        _resolution.value = res
        _bitrate.value = bit
        _fps.value = frameRate
        _recordAudio.value = audio
    }

    fun deleteRecording(recording: Recording) {
        viewModelScope.launch(Dispatchers.IO) {
            // Delete actual file
            try {
                val file = File(recording.filePath)
                if (file.exists()) {
                    file.delete()
                }
            } catch (e: Exception) {
                Log.e("RecorderViewModel", "Error deleting physical file: ${e.message}")
            }
            // Delete database metadata
            repository.deleteById(recording.id)
        }
    }

    fun startScreenRecording(context: Context, resultCode: Int, data: Intent, screenWidth: Int, screenHeight: Int, screenDensity: Int) {
        val intent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            putExtra(ScreenCaptureService.EXTRA_WIDTH, screenWidth)
            putExtra(ScreenCaptureService.EXTRA_HEIGHT, screenHeight)
            putExtra(ScreenCaptureService.EXTRA_DENSITY, screenDensity)
            putExtra(ScreenCaptureService.EXTRA_BITRATE, _bitrate.value)
            putExtra(ScreenCaptureService.EXTRA_FPS, _fps.value)
            putExtra(ScreenCaptureService.EXTRA_RECORD_AUDIO, _recordAudio.value)
        }
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stopScreenRecording(context: Context) {
        val intent = Intent(context, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_STOP
        }
        context.startService(intent)
    }
}
