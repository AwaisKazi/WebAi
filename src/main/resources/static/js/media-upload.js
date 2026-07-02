/**
 * Media Upload — handles file uploads (image, video, audio) to the backend.
 */
class MediaUpload {
    constructor() {
        this.attachments = []; // { fileId, filename, type, status }
        this.onAttachmentsChange = null;
    }

    /**
     * Upload a file to the server.
     *
     * @param {File} file - the file to upload
     * @param {string} type - "image", "video", or "audio"
     * @returns {Promise<Object>} - { fileId, filename, mediaType, status }
     */
    async uploadFile(file, type) {
        const formData = new FormData();
        formData.append('file', file);
        formData.append('type', type);

        const response = await fetch('/api/media/upload', {
            method: 'POST',
            body: formData
        });

        if (!response.ok) {
            const error = await response.json().catch(() => ({}));
            throw new Error(error.message || 'Upload failed');
        }

        const data = await response.json();
        this.addAttachment(data);
        return data;
    }

    /**
     * Trigger server-side processing of an uploaded file.
     * For video: extracts audio + keyframes.
     * For image: generates base64 for vision.
     * For audio: attempts transcription.
     */
    async processMedia(fileId) {
        const response = await fetch(`/api/media/process/${fileId}`, {
            method: 'POST'
        });

        if (!response.ok) {
            const error = await response.json().catch(() => ({}));
            throw new Error(error.message || 'Processing failed');
        }

        const data = await response.json();
        this.updateAttachmentStatus(fileId, data.status, data);
        return data;
    }

    addAttachment(data) {
        this.attachments.push({
            fileId: data.fileId,
            filename: data.filename,
            type: data.mediaType,
            status: data.status,
            processed: data  // full response from server
        });
        this.onAttachmentsChange?.(this.attachments);
    }

    removeAttachment(fileId) {
        this.attachments = this.attachments.filter(a => a.fileId !== fileId);
        this.onAttachmentsChange?.(this.attachments);
    }

    updateAttachmentStatus(fileId, status, processedData) {
        const attachment = this.attachments.find(a => a.fileId === fileId);
        if (attachment) {
            attachment.status = status;
            if (processedData) {
                attachment.processed = processedData;
            }
            this.onAttachmentsChange?.(this.attachments);
        }
    }

    getAttachments() {
        return this.attachments;
    }

    clearAttachments() {
        this.attachments = [];
        this.onAttachmentsChange?.(this.attachments);
    }

    /**
     * Build the media[] array for ChatRequest.
     */
    buildMediaPayload() {
        return this.attachments
            .filter(a => a.status === 'uploaded' || a.status === 'processed')
            .map(a => ({
                fileId: a.fileId,
                type: a.type,
                description: a.processed?.description || ''
            }));
    }

    /**
     * Detect media type from file MIME type.
     */
    static detectType(file) {
        if (file.type.startsWith('image/')) return 'image';
        if (file.type.startsWith('video/')) return 'video';
        if (file.type.startsWith('audio/')) return 'audio';
        // Fallback: check extension
        const ext = file.name.split('.').pop().toLowerCase();
        if (['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp'].includes(ext)) return 'image';
        if (['mp4', 'webm', 'avi', 'mov', 'mkv'].includes(ext)) return 'video';
        if (['mp3', 'wav', 'ogg', 'opus', 'm4a', 'flac'].includes(ext)) return 'audio';
        return 'image'; // default
    }
}

window.MediaUpload = MediaUpload;
