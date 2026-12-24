package com.example.core.jarvis

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Owner-only local security (v3.0 Phase 7):
 * 1. Android platform BiometricPrompt (API 28+) for sensitive actions (zero new Gradle dependencies,
 *    zero face data stored by GHOST//WORKER, zero cloud upload).
 * 2. Lightweight local-only voiceprint feature profile (RMS, zero-crossing rate, 4 spectral energy bands)
 *    for speaker-similarity checks. Honestly labeled as a heuristic — NOT forensic-grade biometrics.
 */
data class VoiceprintVector(
    val features: List<Double>,
    val sampleCount: Int = 1,
) {
    fun serialize(): String = "$sampleCount|" + features.joinToString(",") { "%.5f".format(it) }

    companion object {
        fun deserialize(raw: String?): VoiceprintVector? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split("|", limit = 2)
            if (parts.size != 2) return null
            val count = parts[0].toIntOrNull() ?: return null
            val feats = parts[1].split(",").mapNotNull { it.toDoubleOrNull() }
            if (feats.isEmpty()) return null
            return VoiceprintVector(feats, count)
        }
    }
}

data class VoiceMatchResult(
    val matched: Boolean,
    val score: Double,
    val threshold: Double,
    val reason: String,
)

object OwnerAuthManager {

    const val DEFAULT_VOICE_THRESHOLD = 0.86

    /** Extracts a compact 6-feature acoustic fingerprint from 16-bit PCM mono audio (local only). */
    fun extractVoiceFeatures(pcm: ShortArray): VoiceprintVector? {
        if (pcm.size < 256) return null
        var sumSq = 0.0
        var zeroCross = 0
        var lowBand = 0.0
        var midBand = 0.0
        var highBand = 0.0
        var prev = pcm[0].toDouble()
        for (i in pcm.indices) {
            val v = pcm[i].toDouble() / 32768.0
            sumSq += v * v
            if ((pcm[i] >= 0 && prev < 0) || (pcm[i] < 0 && prev >= 0)) zeroCross++
            val diff = abs(v - prev / 32768.0)
            when {
                diff < 0.04 -> lowBand += abs(v)
                diff < 0.12 -> midBand += abs(v)
                else -> highBand += abs(v)
            }
            prev = pcm[i].toDouble()
        }
        val rms = sqrt(sumSq / pcm.size)
        if (rms < 0.003) return null // Reject silence
        val zcr = zeroCross.toDouble() / pcm.size
        val bandSum = (lowBand + midBand + highBand).coerceAtLeast(1e-6)
        val crest = (pcm.maxOfOrNull { abs(it.toDouble()) / 32768.0 } ?: 0.0) / rms.coerceAtLeast(1e-6)
        return VoiceprintVector(
            features = listOf(
                rms.coerceIn(0.0, 1.0),
                zcr.coerceIn(0.0, 1.0),
                lowBand / bandSum,
                midBand / bandSum,
                highBand / bandSum,
                (crest / 10.0).coerceIn(0.0, 1.0),
            ),
            sampleCount = 1,
        )
    }

    /** Averages multiple enrollment samples into a single local owner vector. */
    fun averageProfiles(samples: List<VoiceprintVector>): VoiceprintVector? {
        val valid = samples.filter { it.features.isNotEmpty() }
        if (valid.isEmpty()) return null
        val dim = valid.first().features.size
        val avg = List(dim) { i ->
            valid.map { it.features.getOrElse(i) { 0.0 } }.average()
        }
        return VoiceprintVector(avg, sampleCount = valid.size)
    }

    /** Cosine similarity check between enrolled owner profile and live sample. */
    fun verifyVoiceSample(
        enrolled: VoiceprintVector,
        candidate: VoiceprintVector,
        threshold: Double = DEFAULT_VOICE_THRESHOLD,
    ): VoiceMatchResult {
        if (enrolled.features.isEmpty() || enrolled.features.size != candidate.features.size) {
            return VoiceMatchResult(false, 0.0, threshold, "Voiceprint dimensions mismatched.")
        }
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in enrolled.features.indices) {
            val a = enrolled.features[i]
            val b = candidate.features[i]
            dot += a * b
            normA += a * a
            normB += b * b
        }
        val denom = sqrt(normA) * sqrt(normB)
        val score = if (denom < 1e-9) 0.0 else (dot / denom).coerceIn(0.0, 1.0)
        val ok = score >= threshold
        val reason = if (ok) {
            "Local voice match accepted (score=${"%.2f".format(score)} ≥ ${"%.2f".format(threshold)})."
        } else {
            "Owner-only gate: voice did not match enrolled profile (score=${"%.2f".format(score)} < ${"%.2f".format(threshold)}). Polite reject."
        }
        return VoiceMatchResult(ok, score, threshold, reason)
    }

    fun isBiometricAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val bm = context.getSystemService(BiometricManager::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
            }
        }.getOrDefault(false)
    }

    /** Shows Android platform BiometricPrompt (API 28+). Calls onResult(false, reason) gracefully if unavailable. */
    fun promptOwnerVerification(
        activity: Activity,
        title: String,
        subtitle: String,
        onResult: (Boolean, String) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onResult(false, "BiometricPrompt requires Android 9+. Use manual confirmation dialog.")
            return
        }
        runCatching {
            val builder = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            } else {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            }
            val prompt = builder.build()
            prompt.authenticate(
                CancellationSignal(),
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onResult(true, "Owner biometric verified.")
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onResult(false, "Verification cancelled/error: ${errString ?: errorCode}")
                    }

                    override fun onAuthenticationFailed() {
                        onResult(false, "Biometric not recognized.")
                    }
                },
            )
        }.onFailure {
            onResult(false, "BiometricPrompt unavailable on this device: ${it.message}")
        }
    }
}
