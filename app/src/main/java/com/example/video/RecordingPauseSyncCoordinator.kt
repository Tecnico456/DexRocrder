package com.example.video

import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Coordenador determinístico e thread-safe para Pausar/Retomar gravação de tela com sincronização
 * rígida entre Vídeo e Áudio (AudioPlaybackCapture, Microfone e Mixer PCM).
 *
 * Garantias centrais:
 * 1. Durante `isPaused == true`: ZERO frames de vídeo e ZERO pacotes de áudio entram no MediaMuxer.
 * 2. Ao retomar (`resume`): ativa barreira `awaitingResumeKeyframe = true` até chegar o primeiro
 *    frame de vídeo com `BUFFER_FLAG_KEY_FRAME` (com fallback seguro após 30 frames ou 1,5s).
 * 3. No instante exato do primeiro keyframe pós-retomada:
 *    - Calcula `videoPtsOffsetUs = resumeKeyFrameRawPtsUs - (lastWrittenVideoAdjustedPtsUs + frameDurationUs)`
 *      eliminando qualquer lacuna/congelamento no MP4.
 *    - Reancora atomicamente a linha do tempo de áudio em `audioSegmentBasePtsUs = firstResumedVideoAdjustedPtsUs`,
 *      zera `audioSegmentSamplesWritten = 0` e arma um fade-in linear de 15ms (720 frames a 48 kHz)
 *      para evitar estalos no ponto de corte.
 * 4. Monotonicidade estrita (`> lastWritten*AdjustedPtsUs`) em ambas as faixas após múltiplas pausas.
 */
class RecordingPauseSyncCoordinator(
    targetFps: Int = 60,
    val sampleRate: Int = 48_000,
    val resumeKeyframeFallbackMaxFrames: Int = DEFAULT_RESUME_KEYFRAME_FALLBACK_MAX_FRAMES,
    val resumeKeyframeFallbackTimeoutMs: Long = DEFAULT_RESUME_KEYFRAME_FALLBACK_TIMEOUT_MS,
    val resumeAudioFadeInMs: Int = DEFAULT_RESUME_AUDIO_FADE_IN_MS,
    private val elapsedRealtimeMsProvider: () -> Long = { SystemClock.elapsedRealtime() }
) {
    companion object {
        const val DEFAULT_RESUME_KEYFRAME_FALLBACK_MAX_FRAMES = 30
        const val DEFAULT_RESUME_KEYFRAME_FALLBACK_TIMEOUT_MS = 1_500L
        const val DEFAULT_RESUME_AUDIO_FADE_IN_MS = 15

        /**
         * Aplica rampa linear de fade-in (0.0 -> 1.0) em um ShortArray PCM estéreo 16-bit.
         * Retorna quantos frames estéreo de fade foram efetivamente consumidos neste bloco.
         */
        fun applyStereoFadeInToShorts(
            shorts: ShortArray,
            shortCount: Int,
            startFadeFrameIndex: Int,
            totalFadeFrames: Int,
            channelCount: Int = 2
        ): Int {
            if (totalFadeFrames <= 0 || startFadeFrameIndex >= totalFadeFrames || shortCount <= 0 || channelCount <= 0) {
                return 0
            }
            val totalStereoFramesInChunk = shortCount / channelCount
            val remainingFadeFrames = totalFadeFrames - startFadeFrameIndex
            val framesToProcess = minOf(totalStereoFramesInChunk, remainingFadeFrames)

            for (frame in 0 until framesToProcess) {
                val gain = (startFadeFrameIndex + frame).toFloat() / totalFadeFrames.toFloat()
                val baseIdx = frame * channelCount
                for (ch in 0 until channelCount) {
                    val idx = baseIdx + ch
                    val scaled = (shorts[idx].toInt() * gain).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                    shorts[idx] = scaled
                }
            }
            return framesToProcess
        }

        /**
         * Aplica rampa linear de fade-in (0.0 -> 1.0) diretamente no ByteBuffer nativo (Little-Endian)
         * no caminho sem alocação de "Apenas Áudio Interno". Após os 15ms iniciais, não toca em nenhum byte.
         */
        fun applyStereoFadeInToDirectBuffer(
            buffer: ByteBuffer,
            bytesRead: Int,
            startFadeFrameIndex: Int,
            totalFadeFrames: Int,
            channelCount: Int = 2
        ): Int {
            if (totalFadeFrames <= 0 || startFadeFrameIndex >= totalFadeFrames || bytesRead <= 0 || channelCount <= 0) {
                return 0
            }
            val bytesPerFrame = channelCount * 2
            val totalStereoFramesInChunk = bytesRead / bytesPerFrame
            val remainingFadeFrames = totalFadeFrames - startFadeFrameIndex
            val framesToProcess = minOf(totalStereoFramesInChunk, remainingFadeFrames)

            buffer.order(ByteOrder.LITTLE_ENDIAN)
            for (frame in 0 until framesToProcess) {
                val gain = (startFadeFrameIndex + frame).toFloat() / totalFadeFrames.toFloat()
                val frameByteOffset = frame * bytesPerFrame
                for (ch in 0 until channelCount) {
                    val byteIdx = frameByteOffset + (ch * 2)
                    val sample = buffer.getShort(byteIdx)
                    val scaled = (sample.toInt() * gain).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                    buffer.putShort(byteIdx, scaled)
                }
            }
            return framesToProcess
        }
    }

    sealed class VideoFrameDecision {
        data object Drop : VideoFrameDecision()
        data class Write(
            val adjustedPtsUs: Long,
            val releasedResumeBarrier: Boolean = false,
            val usedFallbackWithoutKeyframe: Boolean = false
        ) : VideoFrameDecision()
    }

    data class AudioFadeInSlice(
        val startFrameIndex: Int,
        val totalFadeFrames: Int
    )

    data class AudioInputToken(
        val presentationTimeUs: Long,
        val segmentGeneration: Int,
        val fadeInSlice: AudioFadeInSlice?
    )

    private val stateLock = Any()

    @Volatile
    private var currentTargetFps: Int = targetFps.coerceAtLeast(1)

    val frameDurationUs: Long
        get() = (1_000_000L / currentTargetFps.coerceAtLeast(1)).coerceAtLeast(1L)

    val resumeFadeInTotalFrames: Int
        get() = ((sampleRate.toLong() * resumeAudioFadeInMs.coerceAtLeast(0)) / 1000L).toInt()

    @Volatile
    var isPaused: Boolean = false
        private set

    @Volatile
    var awaitingResumeKeyframe: Boolean = false
        private set

    @Volatile
    var isStopping: Boolean = false
        private set

    @Volatile
    var wasStoppedWhilePausedOrBlocked: Boolean = false
        private set

    @Volatile
    var segmentGeneration: Int = 0
        private set

    // Estado de relógio do Vídeo
    var firstVideoRawPtsUs: Long = -1L
        private set
    var videoPtsOffsetUs: Long = 0L
        private set
    var lastWrittenVideoRawPtsUs: Long = -1L
        private set
    var lastWrittenVideoAdjustedPtsUs: Long = -1L
        private set

    private var droppedResumeNonKeyFrames: Int = 0
    private var resumeRequestedElapsedMs: Long = 0L

    // Estado de relógio do Áudio
    var audioSegmentBasePtsUs: Long = 0L
        private set
    var audioSegmentSamplesWritten: Long = 0L
        private set
    var lastWrittenAudioAdjustedPtsUs: Long = -1L
        private set

    private var activeAudioSegmentMinPtsUs: Long = 0L
    private var lastQueuedAudioInputPtsUs: Long = -1L
    private var audioFadeInAppliedFrames: Int = 0
    private var audioFadeInActiveTotalFrames: Int = 0

    /**
     * Verdadeiro apenas quando a gravação está ativa, não está encerrando
     * e não há barreira de keyframe pendente.
     */
    val isAudioCaptureWritable: Boolean
        get() = !isPaused && !awaitingResumeKeyframe && !isStopping

    val droppedResumeFramesCount: Int
        get() = synchronized(stateLock) { droppedResumeNonKeyFrames }

    fun updateTargetFps(fps: Int) {
        if (fps > 0) {
            currentTargetFps = fps
        }
    }

    fun pause() {
        synchronized(stateLock) {
            if (isPaused || isStopping) return
            isPaused = true
            awaitingResumeKeyframe = false
            droppedResumeNonKeyFrames = 0
            segmentGeneration++
        }
    }

    fun resume() {
        synchronized(stateLock) {
            if (!isPaused || isStopping) return
            isPaused = false
            awaitingResumeKeyframe = true
            droppedResumeNonKeyFrames = 0
            resumeRequestedElapsedMs = elapsedRealtimeMsProvider()
            segmentGeneration++
        }
    }

    /**
     * Cuidado #1: Ao encerrar a gravação diretamente enquanto pausada (ou aguardando barreira IDR),
     * libera imediatamente o encerramento das threads sem bloquear e marca `wasStoppedWhilePausedOrBlocked`
     * para impedir que qualquer áudio/vídeo residual da pausa seja gravado no MediaMuxer no EOS.
     */
    fun markStopping() {
        synchronized(stateLock) {
            if (isStopping) return
            wasStoppedWhilePausedOrBlocked = isPaused || awaitingResumeKeyframe
            isStopping = true
            isPaused = false
            awaitingResumeKeyframe = false
            droppedResumeNonKeyFrames = 0
            segmentGeneration++
        }
    }

    /**
     * Avalia um frame drenado do encoder de vídeo:
     * - Em pausa: descarta imediatamente.
     * - Na barreira de retomada: descarta frames não-keyframe até chegar o IDR (ou atingir o fallback
     *   de 30 frames / 1,5s), recalcula `videoPtsOffsetUs` para continuidade exata de 1 `frameDurationUs`
     *   e reancora atomicamente o relógio de áudio no mesmo `adjustedVideoPtsUs` + fade-in de 15ms.
     * - Em gravação ativa normal: compensa pelo `videoPtsOffsetUs` garantindo monotonicidade estrita.
     */
    fun onVideoFrameAvailable(rawVideoPtsUs: Long, isKeyFrame: Boolean): VideoFrameDecision {
        synchronized(stateLock) {
            if (isPaused || isStopping) {
                return VideoFrameDecision.Drop
            }

            // 1. Primeiro frame absoluto da gravação (antes de qualquer pausa): exige primeiro I-Frame
            if (firstVideoRawPtsUs < 0L) {
                if (!isKeyFrame) {
                    if (awaitingResumeKeyframe) {
                        droppedResumeNonKeyFrames++
                        val timedOut = (elapsedRealtimeMsProvider() - resumeRequestedElapsedMs) >= resumeKeyframeFallbackTimeoutMs
                        if (droppedResumeNonKeyFrames < resumeKeyframeFallbackMaxFrames && !timedOut) {
                            return VideoFrameDecision.Drop
                        }
                    } else {
                        return VideoFrameDecision.Drop
                    }
                }

                firstVideoRawPtsUs = rawVideoPtsUs
                videoPtsOffsetUs = rawVideoPtsUs
                lastWrittenVideoRawPtsUs = rawVideoPtsUs
                lastWrittenVideoAdjustedPtsUs = 0L

                val wasAwaitingResume = awaitingResumeKeyframe
                if (wasAwaitingResume) {
                    reanchorAudioLocked(anchorPtsUs = 0L, armFadeIn = true)
                    awaitingResumeKeyframe = false
                    droppedResumeNonKeyFrames = 0
                }
                return VideoFrameDecision.Write(
                    adjustedPtsUs = 0L,
                    releasedResumeBarrier = wasAwaitingResume,
                    usedFallbackWithoutKeyframe = wasAwaitingResume && !isKeyFrame
                )
            }

            // 2. Barreira pós-retomada: aguarda primeiro Keyframe IDR (com fallback seguro)
            if (awaitingResumeKeyframe) {
                var usedFallback = false
                if (!isKeyFrame) {
                    droppedResumeNonKeyFrames++
                    val elapsedSinceResume = (elapsedRealtimeMsProvider() - resumeRequestedElapsedMs).coerceAtLeast(0L)
                    val reachedFrameLimit = droppedResumeNonKeyFrames >= resumeKeyframeFallbackMaxFrames
                    val reachedTimeLimit = elapsedSinceResume >= resumeKeyframeFallbackTimeoutMs
                    if (!reachedFrameLimit && !reachedTimeLimit) {
                        return VideoFrameDecision.Drop
                    }
                    usedFallback = true
                }

                val targetResumeVideoPtsUs = if (lastWrittenVideoAdjustedPtsUs >= 0L) {
                    lastWrittenVideoAdjustedPtsUs + frameDurationUs
                } else {
                    0L
                }
                videoPtsOffsetUs = rawVideoPtsUs - targetResumeVideoPtsUs
                val adjustedPts = if (lastWrittenVideoAdjustedPtsUs >= 0L) {
                    maxOf(rawVideoPtsUs - videoPtsOffsetUs, lastWrittenVideoAdjustedPtsUs + 1L)
                } else {
                    0L
                }

                lastWrittenVideoRawPtsUs = rawVideoPtsUs
                lastWrittenVideoAdjustedPtsUs = adjustedPts

                // Reancoragem obrigatória e atômica da faixa de áudio exatamente no keyframe retomado
                reanchorAudioLocked(anchorPtsUs = adjustedPts, armFadeIn = true)
                awaitingResumeKeyframe = false
                droppedResumeNonKeyFrames = 0

                return VideoFrameDecision.Write(
                    adjustedPtsUs = adjustedPts,
                    releasedResumeBarrier = true,
                    usedFallbackWithoutKeyframe = usedFallback
                )
            }

            // 3. Fluxo ativo contínuo
            val candidatePts = (rawVideoPtsUs - videoPtsOffsetUs).coerceAtLeast(0L)
            val adjustedPts = if (lastWrittenVideoAdjustedPtsUs < 0L) {
                candidatePts
            } else {
                maxOf(candidatePts, lastWrittenVideoAdjustedPtsUs + 1L)
            }
            lastWrittenVideoRawPtsUs = rawVideoPtsUs
            lastWrittenVideoAdjustedPtsUs = adjustedPts
            return VideoFrameDecision.Write(adjustedPtsUs = adjustedPts)
        }
    }

    private fun reanchorAudioLocked(anchorPtsUs: Long, armFadeIn: Boolean) {
        audioSegmentBasePtsUs = anchorPtsUs.coerceAtLeast(0L)
        audioSegmentSamplesWritten = 0L
        activeAudioSegmentMinPtsUs = audioSegmentBasePtsUs
        segmentGeneration++
        if (armFadeIn && resumeFadeInTotalFrames > 0) {
            audioFadeInActiveTotalFrames = resumeFadeInTotalFrames
            audioFadeInAppliedFrames = 0
        } else {
            audioFadeInActiveTotalFrames = 0
            audioFadeInAppliedFrames = 0
        }
    }

    /**
     * Reserva o próximo timestamp reancorado para um bloco de `stereoFrames` PCM lido em estado ativo,
     * além de retornar a fatia de fade-in de 15ms (se ativa) para aplicação no PCM antes de enfileirar no AAC.
     * Retorna `null` se pausado ou se a barreira de keyframe de retomada ainda estiver fechada.
     */
    fun prepareAudioInputChunk(stereoFrames: Int): AudioInputToken? {
        if (stereoFrames <= 0) return null
        synchronized(stateLock) {
            if (isPaused || awaitingResumeKeyframe || isStopping) {
                return null
            }
            val rawSegmentPtsUs = audioSegmentBasePtsUs +
                ((audioSegmentSamplesWritten * 1_000_000L) / sampleRate.toLong())
            val minMonotonicPts = maxOf(
                if (lastQueuedAudioInputPtsUs >= 0L) lastQueuedAudioInputPtsUs + 1L else 0L,
                if (lastWrittenAudioAdjustedPtsUs >= 0L) lastWrittenAudioAdjustedPtsUs + 1L else 0L
            )
            val finalInputPtsUs = maxOf(rawSegmentPtsUs, minMonotonicPts)

            val fadeSlice = if (audioFadeInActiveTotalFrames > 0 && audioFadeInAppliedFrames < audioFadeInActiveTotalFrames) {
                val slice = AudioFadeInSlice(
                    startFrameIndex = audioFadeInAppliedFrames,
                    totalFadeFrames = audioFadeInActiveTotalFrames
                )
                audioFadeInAppliedFrames = minOf(
                    audioFadeInAppliedFrames + stereoFrames,
                    audioFadeInActiveTotalFrames
                )
                slice
            } else {
                null
            }

            audioSegmentSamplesWritten += stereoFrames.toLong()
            lastQueuedAudioInputPtsUs = finalInputPtsUs

            return AudioInputToken(
                presentationTimeUs = finalInputPtsUs,
                segmentGeneration = segmentGeneration,
                fadeInSlice = fadeSlice
            )
        }
    }

    /**
     * Valida e ajusta o PTS de um pacote AAC drenado do MediaCodec antes de escrever no MediaMuxer.
     * - Se `discardOutputs == true`, pausado ou aguardando keyframe pós-retomada: retorna `null` (descarta).
     * - Se o pacote pertencer a um segmento anterior à pausa (PTS residual anterior à nova âncora): retorna `null`.
     * - Caso contrário, garante monotonicidade estrita (`> lastWrittenAudioAdjustedPtsUs`) e atualiza o último PTS escrito.
     */
    fun acceptAudioOutputForMuxer(
        codecOutputPtsUs: Long,
        discardOutputs: Boolean = false,
        allowDuringStopEos: Boolean = false
    ): Long? {
        synchronized(stateLock) {
            if (discardOutputs || wasStoppedWhilePausedOrBlocked) return null
            if (!allowDuringStopEos && (isPaused || awaitingResumeKeyframe || isStopping)) {
                return null
            }
            val minAnchorPts = maxOf(activeAudioSegmentMinPtsUs, audioSegmentBasePtsUs)
            if (minAnchorPts > 0L && codecOutputPtsUs < minAnchorPts) {
                // Cuidado #2: descarta pacote AAC residual retido no buffer interno do encoder
                // pertencente ao segmento anterior à pausa (timestamp < audioSegmentBasePtsUs)
                return null
            }
            val adjustedPts = if (lastWrittenAudioAdjustedPtsUs < 0L) {
                codecOutputPtsUs.coerceAtLeast(0L)
            } else {
                maxOf(codecOutputPtsUs, lastWrittenAudioAdjustedPtsUs + 1L)
            }
            lastWrittenAudioAdjustedPtsUs = adjustedPts
            return adjustedPts
        }
    }

    /**
     * Retorna o próximo timestamp monotônico seguro para envio do sinal EOS no encerramento do áudio.
     */
    fun nextAudioEosPtsUs(): Long {
        synchronized(stateLock) {
            val segmentPts = audioSegmentBasePtsUs +
                ((audioSegmentSamplesWritten * 1_000_000L) / sampleRate.toLong())
            return maxOf(
                segmentPts,
                if (lastQueuedAudioInputPtsUs >= 0L) lastQueuedAudioInputPtsUs + 1L else 0L,
                if (lastWrittenAudioAdjustedPtsUs >= 0L) lastWrittenAudioAdjustedPtsUs + 1L else 0L
            )
        }
    }
}
