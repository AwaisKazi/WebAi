/**
 * Chat UI — all DOM manipulation for the chat interface.
 */
class ChatUI {
    constructor(app) {
        this.app = app;

        // DOM refs
        this.messagesContainer = document.getElementById('chat-messages');
        this.messageInput = document.getElementById('message-input');
        this.sendBtn = document.getElementById('send-btn');
        this.thinkingPanel = document.getElementById('thinking-panel');
        this.thinkingContent = document.getElementById('thinking-content');
        this.thinkingElapsed = document.getElementById('thinking-elapsed');
        this.thinkingToggle = document.getElementById('thinking-toggle');
        this.sessionList = document.getElementById('session-list');
        this.sessionTitle = document.getElementById('session-title');
        this.modelSelect = document.getElementById('header-model-select');

        // Thinking timer
        this.thinkingStartTime = null;
        this.thinkingTimerInterval = null;
    }

    // ── Messages ──

    /**
     * Add a message bubble to the chat.
     */
    addMessage(role, content, isStreaming = false) {
        const msgDiv = document.createElement('div');
        msgDiv.className = `message ${role}${isStreaming ? ' streaming' : ''}`;
        msgDiv.dataset.role = role;

        const avatar = document.createElement('div');
        avatar.className = 'message-avatar';
        avatar.textContent = role === 'user' ? '👤' : '🤖';

        const bubble = document.createElement('div');
        bubble.className = 'message-bubble';
        bubble.innerHTML = this.renderMarkdown(content || '');

        msgDiv.appendChild(avatar);
        msgDiv.appendChild(bubble);
        this.messagesContainer.appendChild(msgDiv);
        this.scrollToBottom();

        return msgDiv;
    }

    /**
     * Append text to the last assistant message (for streaming).
     */
    appendToLastAssistant(text) {
        const messages = this.messagesContainer.querySelectorAll('.message.assistant');
        const lastMsg = messages[messages.length - 1];

        if (!lastMsg) {
            // Create a new streaming message
            const msgDiv = this.addMessage('assistant', text, true);
            this.lastAssistantContent = text;
            return;
        }

        const bubble = lastMsg.querySelector('.message-bubble');
        // Track raw text for markdown rendering
        if (!this.lastAssistantContent) {
            this.lastAssistantContent = '';
        }
        this.lastAssistantContent += text;
        bubble.innerHTML = this.renderMarkdown(this.lastAssistantContent);
        this.scrollToBottom();
    }

    /**
     * Mark the last assistant message as no longer streaming.
     */
    finalizeLastAssistant() {
        const messages = this.messagesContainer.querySelectorAll('.message.assistant.streaming');
        const lastMsg = messages[messages.length - 1];
        if (lastMsg) {
            lastMsg.classList.remove('streaming');
        }
        this.lastAssistantContent = '';
    }

    // ── Thinking Panel ──

    /**
     * Show the thinking panel and start the timer.
     */
    showThinkingPanel() {
        this.thinkingPanel.style.display = 'block';
        this.thinkingPanel.classList.add('streaming');
        this.thinkingPanel.classList.remove('collapsed');
        this.thinkingContent.textContent = '';
        this.thinkingStartTime = Date.now();
        this.updateThinkingTimer();

        this.thinkingTimerInterval = setInterval(() => {
            this.updateThinkingTimer();
        }, 100);
    }

    /**
     * Append text to the thinking panel.
     */
    updateThinking(text) {
        if (this.thinkingPanel.style.display === 'none') {
            this.showThinkingPanel();
        }
        this.thinkingContent.textContent += text;
        this.thinkingContent.scrollTop = this.thinkingContent.scrollHeight;
    }

    /**
     * Hide the thinking panel and stop the timer.
     */
    hideThinkingPanel() {
        this.thinkingPanel.style.display = 'none';
        this.thinkingPanel.classList.remove('streaming');
        if (this.thinkingTimerInterval) {
            clearInterval(this.thinkingTimerInterval);
            this.thinkingTimerInterval = null;
        }
    }

    updateThinkingTimer() {
        if (this.thinkingStartTime) {
            const elapsed = ((Date.now() - this.thinkingStartTime) / 1000).toFixed(1);
            this.thinkingElapsed.textContent = elapsed + 's';
        }
    }

    // ── Sessions Sidebar ──

    renderSessions(sessions, currentSessionId) {
        this.sessionList.innerHTML = '';

        if (!sessions || sessions.length === 0) {
            const empty = document.createElement('div');
            empty.className = 'empty-state';
            empty.innerHTML = '<p style="font-size:13px;padding:20px;">No conversations yet</p>';
            this.sessionList.appendChild(empty);
            return;
        }

        sessions.forEach(session => {
            const item = document.createElement('div');
            item.className = 'session-item';
            if (session.id === currentSessionId) {
                item.classList.add('active');
            }
            item.title = session.title || 'New Chat';
            item.innerHTML = `
                <span>${this.escapeHtml(session.title || 'New Chat')}</span>
                <button class="delete-btn" data-session-id="${session.id}">✕</button>
            `;

            item.addEventListener('click', (e) => {
                if (!e.target.classList.contains('delete-btn')) {
                    this.app.switchSession(session.id);
                }
            });

            item.querySelector('.delete-btn').addEventListener('click', (e) => {
                e.stopPropagation();
                this.app.deleteSession(session.id);
            });

            this.sessionList.appendChild(item);
        });
    }

    // ── Model Selector ──

    populateModelSelect(models, currentModel) {
        this.modelSelect.innerHTML = '';

        // Group by provider
        const byProvider = {};
        models.forEach(m => {
            if (!byProvider[m.provider]) byProvider[m.provider] = [];
            byProvider[m.provider].push(m);
        });

        Object.entries(byProvider).forEach(([provider, providerModels]) => {
            const group = document.createElement('optgroup');
            group.label = provider.charAt(0).toUpperCase() + provider.slice(1);
            providerModels.forEach(m => {
                const option = document.createElement('option');
                option.value = m.id;
                option.textContent = m.id;
                if (m.id === currentModel) option.selected = true;
                group.appendChild(option);
            });
            this.modelSelect.appendChild(group);
        });
    }

    // ── Markdown Rendering (simple, no external library) ──

    renderMarkdown(text) {
        if (!text) return '';

        let html = this.escapeHtml(text);

        // Code blocks with language
        html = html.replace(/```(\w*)\n([\s\S]*?)```/g, (match, lang, code) => {
            return `<pre><code class="language-${lang}">${code.trim()}</code></pre>`;
        });

        // Inline code
        html = html.replace(/`([^`]+)`/g, '<code>$1</code>');

        // Bold
        html = html.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');

        // Italic
        html = html.replace(/\*([^*]+)\*/g, '<em>$1</em>');

        // Headers
        html = html.replace(/^### (.+)$/gm, '<h4>$1</h4>');
        html = html.replace(/^## (.+)$/gm, '<h3>$1</h3>');
        html = html.replace(/^# (.+)$/gm, '<h2>$1</h2>');

        // Unordered lists
        html = html.replace(/^- (.+)$/gm, '<li>$1</li>');
        html = html.replace(/(<li>.*<\/li>)/s, '<ul>$1</ul>');

        // Ordered lists
        html = html.replace(/^\d+\. (.+)$/gm, '<li>$1</li>');

        // Horizontal rules
        html = html.replace(/^---$/gm, '<hr>');

        // Line breaks
        html = html.replace(/\n\n/g, '</p><p>');
        html = html.replace(/\n/g, '<br>');

        // Wrap in paragraph
        html = '<p>' + html + '</p>';

        // Clean empty paragraphs
        html = html.replace(/<p><\/p>/g, '');

        return html;
    }

    escapeHtml(text) {
        const div = document.createElement('div');
        div.textContent = text;
        return div.innerHTML;
    }

    // ── Utility ──

    scrollToBottom() {
        this.messagesContainer.scrollTop = this.messagesContainer.scrollHeight;
    }

    clearMessages() {
        this.messagesContainer.innerHTML = '';
        this.lastAssistantContent = '';
    }

    setStreamingMode(isStreaming) {
        this.sendBtn.disabled = isStreaming;
        this.messageInput.disabled = isStreaming;
        if (isStreaming) {
            this.sendBtn.innerHTML = '■';
            this.sendBtn.title = 'Stop';
        } else {
            this.sendBtn.innerHTML = '➤';
            this.sendBtn.title = 'Send message';
        }
    }
}

window.ChatUI = ChatUI;
