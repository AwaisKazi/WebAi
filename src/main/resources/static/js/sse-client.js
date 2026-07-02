/**
 * SSE Client — consumes Server-Sent Events from /api/chat/stream
 * using the Fetch API + ReadableStream (more flexible than EventSource).
 */
class SseClient {
    constructor() {
        this.abortController = null;
        this.reader = null;
    }

    /**
     * Send a message and stream the response.
     *
     * @param {Object} chatRequest - { message, sessionId, model, media[] }
     * @param {Object} callbacks - { onThinking, onContent, onMetadata, onDone, onError }
     */
    async sendMessage(chatRequest, callbacks) {
        this.abortController = new AbortController();

        try {
            const response = await fetch('/api/chat/stream', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(chatRequest),
                signal: this.abortController.signal
            });

            if (!response.ok) {
                const errorData = await response.json().catch(() => ({}));
                callbacks.onError?.(errorData.message || `HTTP ${response.status}`);
                return;
            }

            this.reader = response.body.getReader();
            const decoder = new TextDecoder();
            let buffer = '';

            while (true) {
                const { done, value } = await this.reader.read();
                if (done) break;

                buffer += decoder.decode(value, { stream: true });

                // Split on double newline (SSE event boundary)
                const parts = buffer.split('\n\n');
                buffer = parts.pop(); // Keep last incomplete part

                for (const part of parts) {
                    if (!part.trim()) continue;
                    this.parseEvent(part, callbacks);
                }
            }
        } catch (err) {
            if (err.name !== 'AbortError') {
                callbacks.onError?.(err.message || 'Connection error');
            }
        }
    }

    /**
     * Parse a single SSE event block into event type and data.
     */
    parseEvent(eventStr, callbacks) {
        const lines = eventStr.split('\n');
        let eventType = '';
        let data = '';

        for (const line of lines) {
            if (line.startsWith('event: ')) {
                eventType = line.substring(7).trim();
            } else if (line.startsWith('data: ')) {
                data = line.substring(6).trim();
            }
        }

        if (!data) return;

        try {
            const parsed = JSON.parse(data);

            switch (eventType) {
                case 'thinking':
                    callbacks.onThinking?.(parsed.content || '');
                    break;
                case 'content':
                    callbacks.onContent?.(parsed.content || '');
                    break;
                case 'metadata':
                    callbacks.onMetadata?.(parsed.metadata);
                    break;
                case 'error':
                    callbacks.onError?.(parsed.content || 'Unknown error');
                    break;
                case 'done':
                    callbacks.onDone?.(parsed.sessionId);
                    break;
            }
        } catch (e) {
            console.debug('Failed to parse SSE data:', data, e);
        }
    }

    /**
     * Cancel the active stream.
     */
    stopStream() {
        if (this.reader) {
            this.reader.cancel().catch(() => {});
            this.reader = null;
        }
        if (this.abortController) {
            this.abortController.abort();
            this.abortController = null;
        }
    }
}

window.SseClient = SseClient;
