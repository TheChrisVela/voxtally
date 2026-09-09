package email.vela.voxtally.poc

import kotlinx.coroutines.flow.Flow

enum class AiModelStatus {
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE
}

data class AiCapabilityState(
    val status: AiModelStatus = AiModelStatus.UNAVAILABLE,
    val statusMessage: String = "Checking AI support...",
    val downloadProgressBytes: Long = 0L,
    val downloadProgressPercent: Int? = null
)

interface AiCapabilityChecker {
    suspend fun checkStatus(): AiCapabilityState
    fun downloadModel(): Flow<AiCapabilityState>
}
