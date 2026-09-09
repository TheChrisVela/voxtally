package email.vela.voxtally.poc

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

object AiCapabilityProvider {
    fun create(): AiCapabilityChecker = object : AiCapabilityChecker {
        override suspend fun checkStatus(): AiCapabilityState {
            return AiCapabilityState(
                status = AiModelStatus.UNAVAILABLE,
                statusMessage = "FOSS build: On-device AI is disabled (Deterministic only)."
            )
        }

        override fun downloadModel(): Flow<AiCapabilityState> = emptyFlow()
    }
}
