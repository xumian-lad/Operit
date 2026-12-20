package com.ai.assistance.operit.ui.features.chat.components.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.api.speech.SpeechService
import com.ai.assistance.operit.api.speech.SpeechServiceFactory
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "VoiceMessageRecorder"

/**
 * 录一条语音消息：打开即开始用当前 STT 配置（SpeechServiceFactory.getInstance，与悬浮窗语音同一实例）
 * 持续识别并实时显示转写；点「发送」停止识别、等最终结果后回调转写文本与录音时长，点「取消」丢弃。
 * 不保存录音文件，只保留转写文本。
 */
@Composable
fun VoiceMessageRecorderDialog(
    onDismiss: () -> Unit,
    onSend: (transcript: String, durationSeconds: Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 取消识别要在对话框离开组合之后仍能执行，不能用随组合取消的 rememberCoroutineScope
    val cancelScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasPermission = granted
            if (!granted) {
                Toast.makeText(
                    context,
                    context.getString(R.string.microphone_permission_denied_toast),
                    Toast.LENGTH_SHORT
                ).show()
                onDismiss()
            }
        }
    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val speechService = remember { SpeechServiceFactory.getInstance(context) }
    val volume by speechService.volumeLevelFlow.collectAsState()
    var accumulatedText by remember { mutableStateOf("") }
    var latestPartialText by remember { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var isFinishing by remember { mutableStateOf(false) }
    var startedAt by remember { mutableStateOf(0L) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }

    fun currentText(): String {
        val separator = if (accumulatedText.isNotEmpty() && latestPartialText.isNotEmpty()) "，" else ""
        return (accumulatedText + separator + latestPartialText).trim()
    }

    // 与 SpeechInteractionManager.handleRecognitionResult 相同的累积方式：
    // 识别引擎开始新的一句时，部分结果不再以上一句开头，此时把上一句并入已确认文本
    fun applyResult(text: String) {
        if (text.isBlank()) return
        if (latestPartialText.isNotEmpty() && !text.startsWith(latestPartialText)) {
            accumulatedText += (if (accumulatedText.isNotEmpty()) "，" else "") + latestPartialText
        }
        latestPartialText = text
    }

    LaunchedEffect(hasPermission) {
        if (!hasPermission) return@LaunchedEffect
        try {
            speechService.initialize()
            prepareMicrophone(context)
            // 给 AIForegroundService 一点时间停止唤醒词监听、释放麦克风（同 SpeechInteractionManager）
            delay(180)
            var ok = false
            var attempt = 0
            while (!ok && attempt < 8) {
                if (attempt > 0) delay(160)
                ok = speechService.startRecognition(
                    languageCode = "zh-CN",
                    continuousMode = true,
                    partialResults = true
                )
                attempt++
            }
            if (!ok) {
                Toast.makeText(context, context.getString(R.string.voice_message_start_failed), Toast.LENGTH_SHORT).show()
                onDismiss()
                return@LaunchedEffect
            }
            isRecording = true
            startedAt = SystemClock.elapsedRealtime()
        } catch (e: Exception) {
            AppLogger.e(TAG, "开始录音失败", e)
            Toast.makeText(context, context.getString(R.string.voice_message_start_failed), Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }

    LaunchedEffect(speechService) {
        speechService.recognitionResultFlow.collect { result ->
            if (isRecording || isFinishing) {
                applyResult(result.text)
            }
        }
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            elapsedSeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1000L).toInt()
            delay(250)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isRecording && !isFinishing) {
                isRecording = false
                cancelScope.launch { speechService.cancelRecognition() }
            }
        }
    }

    fun finishAndSend() {
        if (isFinishing) return
        isFinishing = true
        val durationSeconds =
            if (startedAt > 0L) {
                ((SystemClock.elapsedRealtime() - startedAt + 999L) / 1000L).toInt().coerceAtLeast(1)
            } else {
                1
            }
        scope.launch {
            try {
                speechService.stopRecognition()
                // 等引擎回到空闲（最终结果已发出），最多 3 秒
                withTimeoutOrNull(3000L) {
                    speechService.recognitionStateFlow.first { state ->
                        state == SpeechService.RecognitionState.IDLE ||
                            state == SpeechService.RecognitionState.ERROR
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "停止录音失败", e)
            }
            isRecording = false
            val transcript = currentText()
            if (transcript.isBlank()) {
                Toast.makeText(context, context.getString(R.string.voice_message_empty), Toast.LENGTH_SHORT).show()
                onDismiss()
            } else {
                onSend(transcript, durationSeconds)
            }
        }
    }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = { Text(stringResource(R.string.voice_message_recording_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { volume.coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.voice_message_duration, elapsedSeconds),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Spacer(modifier = Modifier.padding(top = 12.dp))
                val shown = currentText()
                Text(
                    text = if (shown.isBlank()) {
                        stringResource(
                            if (isFinishing) R.string.voice_message_recognizing else R.string.voice_message_listening
                        )
                    } else {
                        shown
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (shown.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp, max = 220.dp)
                        .verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { finishAndSend() }, enabled = isRecording && !isFinishing) {
                Text(stringResource(R.string.send))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    isRecording = false
                    cancelScope.launch { speechService.cancelRecognition() }
                    onDismiss()
                },
                enabled = !isFinishing
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun prepareMicrophone(context: Context) {
    // 与 SpeechInteractionManager.startListening 相同：申请麦克风前台、让唤醒词监听让出麦克风
    try {
        AIForegroundService.ensureMicrophoneForeground(context, forceStart = true)
    } catch (e: Exception) {
        AppLogger.w(TAG, "Failed to request microphone foreground", e)
    }
    try {
        context.startService(
            Intent(context, AIForegroundService::class.java).apply {
                action = AIForegroundService.ACTION_PREPARE_WAKE_HANDOFF
            }
        )
    } catch (e: Exception) {
        AppLogger.w(TAG, "Failed to request wake handoff prepare", e)
    }
}
