package com.webai.controller;

import com.webai.dto.MediaUploadResponse;
import com.webai.exception.MediaProcessingException;
import com.webai.service.MediaProcessingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

@RestController
@RequestMapping("/api/media")
public class MediaController {

    private static final Logger log = LoggerFactory.getLogger(MediaController.class);

    private final MediaProcessingService mediaProcessingService;
    private final Path uploadDir;

    // In-memory store for uploaded file metadata
    private final Map<String, MediaUploadResponse> fileStore = new LinkedHashMap<>();

    public MediaController(
            MediaProcessingService mediaProcessingService,
            @Value("${webai.media.upload-dir:uploads}") String uploadDirPath) {
        this.mediaProcessingService = mediaProcessingService;
        this.uploadDir = Paths.get(uploadDirPath).toAbsolutePath();
        try {
            Files.createDirectories(this.uploadDir);
        } catch (IOException e) {
            log.error("Could not create upload directory: {}", uploadDir, e);
        }
    }

    /**
     * POST /api/media/upload - Upload a media file.
     */
    @PostMapping("/upload")
    public ResponseEntity<MediaUploadResponse> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "type", defaultValue = "image") String type) {

        validateFile(file);

        String fileId = UUID.randomUUID().toString();
        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown";
        String extension = getExtension(originalName);
        String storedName = fileId + extension;

        try {
            Path targetPath = uploadDir.resolve(storedName);
            file.transferTo(targetPath.toFile());

            MediaUploadResponse response = new MediaUploadResponse();
            response.setFileId(fileId);
            response.setFilename(originalName);
            response.setSize(file.getSize());
            response.setMimeType(file.getContentType());
            response.setMediaType(type);
            response.setStatus("uploaded");

            fileStore.put(fileId, response);
            log.info("Uploaded media: {} ({} bytes, type={})", fileId, file.getSize(), type);

            return ResponseEntity.status(201).body(response);

        } catch (IOException e) {
            log.error("Failed to save uploaded file", e);
            throw new MediaProcessingException("Failed to save file: " + e.getMessage());
        }
    }

    /**
     * POST /api/media/process/{fileId} - Process an uploaded media file.
     * For video: extracts audio + keyframes.
     * For image: generates base64 encoding.
     */
    @PostMapping("/process/{fileId}")
    public ResponseEntity<MediaUploadResponse> processMedia(@PathVariable String fileId) {
        MediaUploadResponse meta = fileStore.get(fileId);
        if (meta == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            Path filePath = uploadDir.resolve(fileId + getExtension(meta.getFilename()));
            if (!Files.exists(filePath)) {
                return ResponseEntity.notFound().build();
            }

            meta.setStatus("processing");
            fileStore.put(fileId, meta);

            String mediaType = meta.getMediaType();
            if ("video".equals(mediaType)) {
                MediaUploadResponse processed = mediaProcessingService.processVideo(fileId, filePath);
                processed.setFileId(fileId);
                processed.setFilename(meta.getFilename());
                processed.setMimeType(meta.getMimeType());
                processed.setMediaType(mediaType);
                fileStore.put(fileId, processed);
                return ResponseEntity.ok(processed);

            } else if ("image".equals(mediaType)) {
                MediaUploadResponse processed = mediaProcessingService.processImage(fileId, filePath, meta.getMimeType());
                processed.setFileId(fileId);
                processed.setFilename(meta.getFilename());
                processed.setMimeType(meta.getMimeType());
                processed.setMediaType(mediaType);
                fileStore.put(fileId, processed);
                return ResponseEntity.ok(processed);

            } else if ("audio".equals(mediaType)) {
                // For audio: mark as processed (transcription happens on the client side)
                MediaUploadResponse processed = new MediaUploadResponse();
                processed.setFileId(fileId);
                processed.setFilename(meta.getFilename());
                processed.setMimeType(meta.getMimeType());
                processed.setMediaType(mediaType);
                processed.setStatus("processed");
                processed.setTranscript("");  // No server-side STT yet
                fileStore.put(fileId, processed);
                return ResponseEntity.ok(processed);
            }

            meta.setStatus("processed");
            return ResponseEntity.ok(meta);

        } catch (Exception e) {
            log.error("Media processing failed for {}", fileId, e);
            meta.setStatus("failed");
            meta.setError(e.getMessage());
            fileStore.put(fileId, meta);
            throw new MediaProcessingException("Processing failed: " + e.getMessage(), e);
        }
    }

    /**
     * GET /api/media/{fileId} - Retrieve an uploaded file.
     */
    @GetMapping("/{fileId}")
    public ResponseEntity<Resource> getFile(@PathVariable String fileId) {
        MediaUploadResponse meta = fileStore.get(fileId);
        if (meta == null) {
            return ResponseEntity.notFound().build();
        }

        Path filePath = uploadDir.resolve(fileId + getExtension(meta.getFilename()));
        if (!Files.exists(filePath)) {
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(filePath);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(meta.getMimeType() != null ? meta.getMimeType() : "application/octet-stream"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + meta.getFilename() + "\"")
                .body(resource);
    }

    private void validateFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }
        long maxSize = 50 * 1024 * 1024; // 50MB
        if (file.getSize() > maxSize) {
            throw new IllegalArgumentException("File too large. Max: 50MB");
        }
    }

    private String getExtension(String filename) {
        if (filename == null || !filename.contains(".")) return "";
        return filename.substring(filename.lastIndexOf('.'));
    }
}
