/**
 * App — main application state and coordination.
 * Initializes on DOMContentLoaded, decides setup vs chat mode.
 */
class App {
    constructor() {
        this.state = {
            currentSessionId: null,
            sessions: [],
            models: [],
            currentModel: '',
            isStreaming: false
        };

        this.chatUI = null;
        this.sseClient = null;
        this.audioHandler = null;
        this.mediaUpload = null;
        this.setupManager = null;
    }

    async init() {
        // Check if any API keys are configured
        try {
            const resp = await fetch('/api/setup/status');
            const status = await resp.json();

            if (!status.configured) {
                this.showSetupMode();
                return;
            }
        } catch (e) {
            console.error('Failed to check setup status:', e);
        }

        await this.startChatMode();
    }

    // ── Setup Mode ──

    showSetupMode() {
        document.getElementById('setup-page').style.display = 'flex';
        document.getElementById('chat-page').style.display = 'none';
        this.setupManager = new SetupManager();
        this.setupManager.init();
    }

    // ── Chat Mode ──

    async startChatMode() {
        document.getElementById('setup-page').style.display = 'none';
        document.getElementById('chat-page').style.display = 'block';

        // Initialize modules
        this.chatUI = new ChatUI(this);
        this.sseClient = new SseClient();
        this.audioHandler = new AudioHandler();
        this.mediaUpload = new MediaUpload();

        // Load initial data
        await Promise.all([
            this.loadModels(),
            this.loadSessions()
        ]);

        // Set default model
        if (!this.state.currentModel && this.state.models.length > 0) {
            this.state.currentModel = this.state.models[0].id;
            this.chatUI.populateModelSelect(this.state.models, this.state.currentModel);
        }

        // Bind events
        this.bindEvents();

        // Auto-create first session or select first existing
        if (this.state.sessions.length > 0) {
            this.switchSession(this.state.sessions[0].id);
        } else {
            this.state.currentSessionId = null;
            this.chatUI.clearMessages();
            this.chatUI.sessionTitle.textContent = 'WebAI Chat';
        }
    }

    async loadModels() {
        try {
            const resp = await fetch('/api/models');
            this.state.models = await resp.json();
            this.chatUI?.populateModelSelect(this.state.models, this.state.currentModel);
        } catch (e) {
            console.error('Failed to load models:', e);
        }
    }

    async loadSessions() {
        try {
            const resp = await fetch('/api/sessions');
            this.state.sessions = await resp.json();
            this.chatUI?.renderSessions(this.state.sessions, this.state.currentSessionId);
        } catch (e) {
            console.error('Failed to load sessions:', e);
        }
    }

    bindEvents() {
        // Send message
        this.chatUI.sendBtn.addEventListener('click', () => this.handleSend());
        this.chatUI.messageInput.addEventListener('keydown', (e) => {
            if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                this.handleSend();
            }
        });

        // Auto-resize textarea
        this.chatUI.messageInput.addEventListener('input', () => {
            const el = this.chatUI.messageInput;
            el.style.height = 'auto';
            el.style.height = Math.min(el.scrollHeight, 150) + 'px';
        });

        // Model selector
        this.chatUI.modelSelect.addEventListener('change', (e) => {
            this.state.currentModel = e.target.value;
            if (this.state.currentSessionId) {
                // Update session model — will take effect on next message
            }
        });

        // New chat button
        document.getElementById('new-chat-btn').addEventListener('click', () => {
            this.createNewSession();
        });

        // Thinking panel toggle
        this.chatUI.thinkingToggle.addEventListener('click', () => {
            this.chatUI.thinkingPanel.classList.toggle('collapsed');
        });

        // Mic button
        document.getElementById('mic-btn').addEventListener('click', () => {
            this.handleMicClick();
        });

        // Attach button
        document.getElementById('attach-btn').addEventListener('click', () => {
            document.getElementById('file-input').click();
        });

        // File input
        document.getElementById('file-input').addEventListener('change', (e) => {
            this.handleFileUpload(e.target.files);
            e.target.value = '';
        });

        // Media upload callback
        this.mediaUpload.onAttachmentsChange = (attachments) => {
            this.renderAttachmentPreviews(attachments);
        };

        // Audio handler callbacks
        this.audioHandler.onTranscription = (final, interim) => {
            this.chatUI.messageInput.value = final + interim;
            this.chatUI.messageInput.dispatchEvent(new Event('input'));
        };
        this.audioHandler.onStateChange = (isRecording) => {
            const micBtn = document.getElementById('mic-btn');
            if (isRecording) {
                micBtn.classList.add('recording');
                micBtn.title = 'Stop recording';
            } else {
                micBtn.classList.remove('recording');
                micBtn.title = 'Record audio';
            }
        };
    }

    // ── Send Message ──

    async handleSend() {
        if (this.state.isStreaming) {
            // Stop the current stream
            this.stopStream();
            return;
        }

        const text = this.chatUI.messageInput.value.trim();
        const hasAttachments = this.mediaUpload.getAttachments().length > 0;

        if (!text && !hasAttachments) return;

        // Clear input
        this.chatUI.messageInput.value = '';
        this.chatUI.messageInput.style.height = 'auto';

        // Validate model
        const model = this.chatUI.modelSelect.value || this.state.currentModel;
        this.state.currentModel = model;

        // Add user message to UI and history
        this.chatUI.addMessage('user', text || '[Media message]');

        // Enter streaming mode
        this.state.isStreaming = true;
        this.chatUI.setStreamingMode(true);
        this.chatUI.showThinkingPanel();

        const mediaPayload = this.mediaUpload.buildMediaPayload();
        this.mediaUpload.clearAttachments();

        try {
            await this.sseClient.sendMessage({
                sessionId: this.state.currentSessionId,
                message: text || '',
                model: model,
                media: mediaPayload.length > 0 ? mediaPayload : null
            }, {
                onThinking: (content) => {
                    this.chatUI.updateThinking(content);
                },
                onContent: (content) => {
                    this.chatUI.appendToLastAssistant(content);
                },
                onMetadata: (meta) => {
                    console.debug('Stream metadata:', meta);
                },
                onDone: async (sessionId) => {
                    this.onStreamComplete(sessionId);
                },
                onError: (error) => {
                    this.onStreamError(error);
                }
            });
        } catch (err) {
            this.onStreamError(err.message || 'Failed to send message');
        }
    }

    async onStreamComplete(sessionId) {
        this.state.currentSessionId = sessionId;
        this.state.isStreaming = false;
        this.chatUI.setStreamingMode(false);
        this.chatUI.finalizeLastAssistant();
        this.chatUI.hideThinkingPanel();
        await this.loadSessions();
        this.chatUI.sessionTitle.textContent =
            this.state.sessions.find(s => s.id === sessionId)?.title || 'WebAI Chat';
    }

    onStreamError(error) {
        console.error('Stream error:', error);
        this.state.isStreaming = false;
        this.chatUI.setStreamingMode(false);
        this.chatUI.hideThinkingPanel();
        this.chatUI.addMessage('assistant', '⚠️ Error: ' + error);
    }

    async stopStream() {
        if (this.state.currentSessionId) {
            try {
                await fetch(`/api/chat/stop/${this.state.currentSessionId}`, { method: 'POST' });
            } catch (e) {}
        }
        this.sseClient.stopStream();
        this.state.isStreaming = false;
        this.chatUI.setStreamingMode(false);
        this.chatUI.hideThinkingPanel();
        this.chatUI.finalizeLastAssistant();
        await this.loadSessions();
    }

    // ── Session Management ──

    async switchSession(sessionId) {
        this.state.currentSessionId = sessionId;
        this.chatUI.clearMessages();

        // Load session history
        const session = this.state.sessions.find(s => s.id === sessionId);
        if (session) {
            this.chatUI.sessionTitle.textContent = session.title || 'WebAI Chat';
            if (session.model && this.state.models.some(m => m.id === session.model)) {
                this.state.currentModel = session.model;
                this.chatUI.populateModelSelect(this.state.models, session.model);
            }
        }

        await this.loadSessions();
        this.chatUI.renderSessions(this.state.sessions, this.state.currentSessionId);
    }

    async createNewSession() {
        this.state.currentSessionId = null;
        this.chatUI.clearMessages();
        this.chatUI.sessionTitle.textContent = 'WebAI Chat';
        this.mediaUpload.clearAttachments();
        this.chatUI.renderSessions(this.state.sessions, null);
    }

    async deleteSession(sessionId) {
        try {
            await fetch(`/api/sessions/${sessionId}`, { method: 'DELETE' });
            if (this.state.currentSessionId === sessionId) {
                this.state.currentSessionId = null;
                this.chatUI.clearMessages();
                this.chatUI.sessionTitle.textContent = 'WebAI Chat';
            }
            await this.loadSessions();
            this.chatUI.renderSessions(this.state.sessions, this.state.currentSessionId);
        } catch (e) {
            console.error('Failed to delete session:', e);
        }
    }

    // ── Audio ──

    async handleMicClick() {
        if (this.audioHandler.isRecording) {
            // Stop recording
            const blob = await this.audioHandler.stopAll();
            if (blob) {
                // Upload the recorded audio
                try {
                    const ext = blob.type.includes('webm') ? 'webm' : 'mp4';
                    const file = new File([blob], `recording-${Date.now()}.${ext}`, { type: blob.type });
                    await this.mediaUpload.uploadFile(file, 'audio');
                } catch (e) {
                    console.error('Failed to upload recording:', e);
                }
            }
        } else {
            // Start recording — prefer Web Speech API for real-time transcription
            if (AudioHandler.isSpeechSupported()) {
                this.audioHandler.startSpeechRecognition();
            }
            // Also start media recording as fallback
            await this.audioHandler.startMediaRecording();
        }
    }

    // ── File Upload ──

    async handleFileUpload(files) {
        for (const file of files) {
            const type = MediaUpload.detectType(file);
            try {
                const result = await this.mediaUpload.uploadFile(file, type);
                // Trigger processing for image/video
                if (type === 'image' || type === 'video') {
                    await this.mediaUpload.processMedia(result.fileId);
                }
            } catch (e) {
                console.error('Upload failed:', file.name, e);
                this.chatUI.addMessage('assistant', `⚠️ Failed to upload ${file.name}: ${e.message}`);
            }
        }
    }

    renderAttachmentPreviews(attachments) {
        const container = document.getElementById('attachment-previews');
        container.innerHTML = attachments.map(a => `
            <div class="attachment-chip">
                <span>${this.attachmentIcon(a.type)} ${a.filename}</span>
                <span style="font-size:10px;color:var(--text-secondary)">${a.status}</span>
                <button class="remove-chip" data-file-id="${a.fileId}">✕</button>
            </div>
        `).join('');

        // Bind remove buttons
        container.querySelectorAll('.remove-chip').forEach(btn => {
            btn.addEventListener('click', () => {
                this.mediaUpload.removeAttachment(btn.dataset.fileId);
            });
        });
    }

    attachmentIcon(type) {
        switch (type) {
            case 'image': return '🖼';
            case 'video': return '🎬';
            case 'audio': return '🎵';
            default: return '📎';
        }
    }
}

// ── Bootstrap ──
document.addEventListener('DOMContentLoaded', () => {
    const app = new App();
    app.init();
});
