package com.webai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Path;

/**
 * Server-side audio transcription service.
 * Currently a placeholder — transcription is handled client-side via Web Speech API.
 * In the future, this could integrate with Whisper, Deepgram, or another STT service.
 */
@Service
public class AudioTranscriptionService {

    private static final Logger log = LoggerFactory.getLogger(AudioTranscriptionService.class);

    /**
     * Transcribe an audio file to text.
     *
     * @param audioFile path to the audio file
     * @return transcribed text, or null if transcription is not available
     */
    public String transcribe(Path audioFile) {
        log.debug("Audio transcription requested for: {} (not yet implemented)", audioFile);
        // Future: integrate with Whisper API, Deepgram, or local Whisper
        return null;
    }
}
