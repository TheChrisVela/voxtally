package email.vela.voxtally.poc

import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

object AiCapabilityProvider {
    private const val TAG = "AiCapabilityProvider"

    fun create(): AiCapabilityChecker = object : AiCapabilityChecker {
        private val generativeModel by lazy { Generation.getClient() }

        override suspend fun checkStatus(): AiCapabilityState {
            return try {
                val statusCode = generativeModel.checkStatus()
                Log.d(TAG, "AICore feature status code: $statusCode")
                when (statusCode) {
                    FeatureStatus.AVAILABLE -> AiCapabilityState(
                        status = AiModelStatus.AVAILABLE,
                        statusMessage = "Gemini Nano on-device AI ready."
                    )
                    FeatureStatus.DOWNLOADABLE -> AiCapabilityState(
                        status = AiModelStatus.DOWNLOADABLE,
                        statusMessage = "Gemini Nano supported! Model is ready to download (~1.5 GB)."
                    )
                    FeatureStatus.DOWNLOADING -> AiCapabilityState(
                        status = AiModelStatus.DOWNLOADING,
                        statusMessage = "Gemini Nano model is downloading in background..."
                    )
                    else -> AiCapabilityState(
                        status = AiModelStatus.UNAVAILABLE,
                        statusMessage = "AICore not available on this device."
                    )
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to check AICore status: ${e.message}", e)
                AiCapabilityState(
                    status = AiModelStatus.UNAVAILABLE,
                    statusMessage = "AICore unavailable (${e.message ?: "unsupported hardware"})."
                )
            }
        }

        override fun downloadModel(): Flow<AiCapabilityState> = flow {
            try {
                generativeModel.download().collect { status ->
                    when (status) {
                        is DownloadStatus.DownloadStarted -> {
                            Log.d(TAG, "Download started")
                            emit(
                                AiCapabilityState(
                                    status = AiModelStatus.DOWNLOADING,
                                    statusMessage = "Downloading AI model (started)...",
                                    downloadProgressBytes = 0L
                                )
                            )
                        }
                        is DownloadStatus.DownloadProgress -> {
                            val bytes = status.totalBytesDownloaded
                            val mb = bytes / (1024 * 1024)
                            Log.d(TAG, "Download progress: $mb MB")
                            emit(
                                AiCapabilityState(
                                    status = AiModelStatus.DOWNLOADING,
                                    statusMessage = "Downloading AI model ($mb MB downloaded)...",
                                    downloadProgressBytes = bytes
                                )
                            )
                        }
                        is DownloadStatus.DownloadCompleted -> {
                            Log.d(TAG, "Download completed!")
                            emit(
                                AiCapabilityState(
                                    status = AiModelStatus.AVAILABLE,
                                    statusMessage = "Gemini Nano on-device AI ready!"
                                )
                            )
                        }
                        is DownloadStatus.DownloadFailed -> {
                            Log.e(TAG, "Download failed: ${status.e.message}", status.e)
                            emit(
                                AiCapabilityState(
                                    status = AiModelStatus.DOWNLOADABLE,
                                    statusMessage = "Download failed: ${status.e.message ?: "Unknown error"}"
                                )
                            )
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Exception during model download: ${e.message}", e)
                emit(
                    AiCapabilityState(
                        status = AiModelStatus.DOWNLOADABLE,
                        statusMessage = "Download failed: ${e.message}"
                    )
                )
            }
        }
    }
}
