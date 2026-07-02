/**
 * Setup module — handles API key onboarding when no keys are configured.
 */
class SetupManager {
    constructor() {
        this.providerModels = {
            deepseek: ['deepseek-v4-pro', 'deepseek-v4-flash'],
            openai: ['gpt-5', 'gpt-4o', 'gpt-4o-mini', 'o3-mini', 'o1'],
            anthropic: ['claude-opus-4-8', 'claude-sonnet-4-6', 'claude-haiku-4-5', 'claude-fable-5']
        };
    }

    init() {
        this.providerSelect = document.getElementById('provider-select');
        this.modelSelect = document.getElementById('model-select');
        this.apiKeyInput = document.getElementById('api-key-input');
        this.connectBtn = document.getElementById('connect-btn');
        this.errorDiv = document.getElementById('setup-error');
        this.loadingDiv = document.getElementById('setup-loading');

        this.providerSelect.addEventListener('change', () => this.updateModels());
        this.connectBtn.addEventListener('click', () => this.verify());
        this.apiKeyInput.addEventListener('keydown', (e) => {
            if (e.key === 'Enter') this.verify();
        });

        this.updateModels();
    }

    updateModels() {
        const provider = this.providerSelect.value;
        const models = this.providerModels[provider] || [];
        this.modelSelect.innerHTML = models
            .map(m => `<option value="${m}">${m}</option>`)
            .join('');
    }

    async verify() {
        const provider = this.providerSelect.value;
        const model = this.modelSelect.value;
        const apiKey = this.apiKeyInput.value.trim();

        if (!apiKey) {
            this.showError('Please enter an API key.');
            return;
        }

        this.setLoading(true);
        this.hideError();

        try {
            const response = await fetch('/api/setup/verify', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ apiKey, provider, model })
            });

            const data = await response.json();

            if (data.success) {
                // Key verified — switch to chat mode
                window.location.reload();
            } else {
                this.showError(data.error || 'Verification failed.');
            }
        } catch (err) {
            this.showError('Network error: ' + err.message);
        } finally {
            this.setLoading(false);
        }
    }

    showError(msg) {
        this.errorDiv.textContent = msg;
        this.errorDiv.style.display = 'block';
    }

    hideError() {
        this.errorDiv.style.display = 'none';
    }

    setLoading(loading) {
        this.loadingDiv.style.display = loading ? 'block' : 'none';
        this.connectBtn.disabled = loading;
        this.connectBtn.textContent = loading ? 'Connecting...' : 'Connect';
    }
}

// Export for app.js
window.SetupManager = SetupManager;
