/**
 * Audio Handler — manages microphone recording and speech-to-text.
 *
 * Primary: Web Speech API (SpeechRecognition) for real-time transcription
 * Fallback: MediaRecorder API to capture audio as WebM blob for upload
 */
class AudioHandler {
    constructor() {
        this.recognition = null;
        this.mediaRecorder = null;
        this.audioChunks = [];
        this.isRecording = false;
        this.stream = null;

        this.onTranscription = null;  // callback(final, interim)
        this.onStateChange = null;    // callback(isRecording)
    }

    /**
     * Check if Web Speech API is available.
     */
    static isSpeechSupported() {
        return !!(window.SpeechRecognition || window.webkitSpeechRecognition);
    }

    /**
     * Start speech recognition (real-time STT).
     */
    startSpeechRecognition() {
        const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
        if (!SpeechRecognition) {
            console.warn('Web Speech API not supported');
            return false;
        }

        this.recognition = new SpeechRecognition();
        this.recognition.lang = 'en-US';
        this.recognition.interimResults = true;
        this.recognition.continuous = true;
        this.recognition.maxAlternatives = 1;

        this.recognition.onresult = (event) => {
            let interim = '';
            let final = '';

            for (let i = event.resultIndex; i < event.results.length; i++) {
                const transcript = event.results[i][0].transcript;
                if (event.results[i].isFinal) {
                    final += transcript + ' ';
                } else {
                    interim += transcript;
                }
            }

            this.onTranscription?.(final.trim(), interim);
        };

        this.recognition.onerror = (event) => {
            console.error('Speech recognition error:', event.error);
            if (event.error === 'no-speech') {
                // Restart on no-speech
                try { this.recognition.start(); } catch (e) {}
            }
        };

        this.recognition.onend = () => {
            // Auto-restart if still recording
            if (this.isRecording && this.recognition) {
                try { this.recognition.start(); } catch (e) {}
            }
        };

        try {
            this.recognition.start();
            this.isRecording = true;
            this.onStateChange?.(true);
            return true;
        } catch (e) {
            console.error('Failed to start speech recognition:', e);
            return false;
        }
    }

    /**
     * Stop speech recognition.
     */
    stopSpeechRecognition() {
        if (this.recognition) {
            this.recognition.stop();
            this.recognition = null;
        }
        this.isRecording = false;
        this.onStateChange?.(false);
    }

    /**
     * Start audio recording via MediaRecorder (fallback for browsers without Web Speech API,
     * or when user wants to record audio file directly).
     */
    async startMediaRecording() {
        try {
            this.stream = await navigator.mediaDevices.getUserMedia({ audio: true });
            this.audioChunks = [];

            // Try to use a supported MIME type
            const mimeType = MediaRecorder.isTypeSupported('audio/webm;codecs=opus')
                ? 'audio/webm;codecs=opus'
                : MediaRecorder.isTypeSupported('audio/webm')
                    ? 'audio/webm'
                    : 'audio/mp4';

            this.mediaRecorder = new MediaRecorder(this.stream, { mimeType });

            this.mediaRecorder.ondataavailable = (event) => {
                if (event.data.size > 0) {
                    this.audioChunks.push(event.data);
                }
            };

            this.mediaRecorder.onstop = () => {
                this.stopMediaStream();
            };

            this.mediaRecorder.start();
            this.isRecording = true;
            this.onStateChange?.(true);
            return true;
        } catch (e) {
            console.error('Failed to start media recording:', e);
            return false;
        }
    }

    /**
     * Stop media recording and return the audio blob.
     */
    stopMediaRecording() {
        return new Promise((resolve) => {
            if (!this.mediaRecorder || this.mediaRecorder.state === 'inactive') {
                this.stopMediaStream();
                resolve(null);
                return;
            }

            this.mediaRecorder.onstop = () => {
                this.stopMediaStream();
                const mimeType = this.mediaRecorder.mimeType || 'audio/webm';
                const blob = new Blob(this.audioChunks, { type: mimeType });
                resolve(blob);
            };

            this.mediaRecorder.stop();
        });
    }

    /**
     * Clean up media stream.
     */
    stopMediaStream() {
        if (this.stream) {
            this.stream.getTracks().forEach(track => track.stop());
            this.stream = null;
        }
        this.isRecording = false;
        this.onStateChange?.(false);
    }

    /**
     * Stop all recording (both speech recognition and media recording).
     */
    async stopAll() {
        this.stopSpeechRecognition();
        const blob = await this.stopMediaRecording();
        return blob;
    }
}

window.AudioHandler = AudioHandler;
