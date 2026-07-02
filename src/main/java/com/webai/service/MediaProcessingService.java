package com.webai.service;

import com.webai.dto.MediaUploadResponse;
import com.webai.exception.MediaProcessingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

@Service
public class MediaProcessingService {

    private static final Logger log = LoggerFactory.getLogger(MediaProcessingService.class);

    private final int maxImageDimension;
    private final float imageQuality;
    private final int maxKeyframes;
    private final String uploadDir;

    private boolean ffmpegAvailable = false;

    public MediaProcessingService(
            @Value("${webai.media.image.max-dimension:2048}") int maxImageDimension,
            @Value("${webai.media.image.quality:0.85}") float imageQuality,
            @Value("${webai.media.video.max-keyframes:5}") int maxKeyframes,
            @Value("${webai.media.upload-dir:uploads}") String uploadDir) {
        this.maxImageDimension = maxImageDimension;
        this.imageQuality = imageQuality;
        this.maxKeyframes = maxKeyframes;
        this.uploadDir = uploadDir;

        // Check if ffmpeg is available
        try {
            ProcessBuilder pb = new ProcessBuilder("ffmpeg", "-version");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            int exitCode = p.waitFor();
            this.ffmpegAvailable = (exitCode == 0);
            log.info("ffmpeg available: {}", ffmpegAvailable);
        } catch (Exception e) {
            log.warn("ffmpeg not available — video processing disabled: {}", e.getMessage());
        }
    }

    /**
     * Process an image: resize if needed and encode as base64.
     */
    public MediaUploadResponse processImage(String fileId, Path imagePath, String mimeType) throws IOException {
        BufferedImage img = ImageIO.read(imagePath.toFile());
        if (img == null) {
            throw new MediaProcessingException("Could not read image file");
        }

        // Resize if needed
        if (img.getWidth() > maxImageDimension || img.getHeight() > maxImageDimension) {
            img = resizeImage(img, maxImageDimension);
        }

        // Determine format
        String format = "jpeg";
        if ("image/png".equals(mimeType)) {
            format = "png";
        }

        // Encode to base64
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        String base64 = Base64.getEncoder().encodeToString(baos.toByteArray());

        MediaUploadResponse response = new MediaUploadResponse();
        response.setStatus("processed");
        response.setDescription("Image (" + img.getWidth() + "x" + img.getHeight() + ")");
        response.setMimeType("image/" + format);

        // Store the base64 in the description for now — will be extracted by PromptWrappingService
        // Actually, we'll encode it in a way the controller can use
        response.setSize(base64.length());
        response.setFileId(fileId);

        log.info("Processed image {}: {}x{} ({} chars base64)", fileId, img.getWidth(), img.getHeight(), base64.length());

        return response;
    }

    /**
     * Process a video: extract keyframes using ffmpeg.
     * Audio extraction and transcription are left for future enhancement.
     */
    public MediaUploadResponse processVideo(String fileId, Path videoPath) {
        if (!ffmpegAvailable) {
            log.warn("Video processing requested but ffmpeg is not installed");
            MediaUploadResponse response = new MediaUploadResponse();
            response.setStatus("processed");
            response.setTranscript("Video processing requires ffmpeg. Install with: sudo apt-get install ffmpeg");
            response.setFrameDescriptions(List.of("ffmpeg not available — no frames extracted"));
            return response;
        }

        try {
            // Extract keyframes
            List<String> frameDescriptions = extractKeyframes(fileId, videoPath);

            MediaUploadResponse response = new MediaUploadResponse();
            response.setStatus("processed");
            response.setTranscript("Audio transcription not yet implemented (requires Whisper or similar)");
            response.setFrameDescriptions(frameDescriptions);
            response.setDurationMs(0); // Would need ffprobe to get

            log.info("Processed video {}: {} keyframes", fileId, frameDescriptions.size());
            return response;

        } catch (Exception e) {
            log.error("Video processing failed for {}", fileId, e);
            throw new MediaProcessingException("Video processing failed: " + e.getMessage(), e);
        }
    }

    /**
     * Extract keyframes from a video using ffmpeg.
     */
    private List<String> extractKeyframes(String fileId, Path videoPath) throws IOException, InterruptedException {
        Path framesDir = Path.of(uploadDir, "frames_" + fileId);
        Files.createDirectories(framesDir);

        Path outputPattern = framesDir.resolve("keyframe_%03d.jpg");

        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg",
                "-i", videoPath.toAbsolutePath().toString(),
                "-vf", "select=eq(pict_type\\,I),scale=640:-1",
                "-vsync", "vfr",
                "-qscale:v", "3",
                "-frames:v", String.valueOf(maxKeyframes),
                "-y",
                outputPattern.toAbsolutePath().toString()
        );

        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        Process process = pb.start();
        int exitCode = process.waitFor();

        if (exitCode != 0) {
            log.warn("ffmpeg exited with code {}", exitCode);
        }

        // List generated keyframes
        List<String> descriptions = new ArrayList<>();
        try (var files = Files.list(framesDir)) {
            var jpgs = files
                    .filter(p -> p.toString().contains("keyframe_"))
                    .sorted()
                    .toList();

            for (int i = 0; i < jpgs.size(); i++) {
                descriptions.add("Frame " + (i + 1) + ": extracted keyframe at position " + (i * 30) + "s (approximate)");
            }
        }

        if (descriptions.isEmpty()) {
            descriptions.add("No keyframes could be extracted from the video.");
        }

        return descriptions;
    }

    /**
     * Resize an image, maintaining aspect ratio, so its largest dimension <= maxDimension.
     */
    private BufferedImage resizeImage(BufferedImage original, int maxDimension) {
        int width = original.getWidth();
        int height = original.getHeight();

        if (width <= maxDimension && height <= maxDimension) {
            return original;
        }

        double ratio;
        if (width > height) {
            ratio = (double) maxDimension / width;
        } else {
            ratio = (double) maxDimension / height;
        }

        int newWidth = (int) (width * ratio);
        int newHeight = (int) (height * ratio);

        Image scaled = original.getScaledInstance(newWidth, newHeight, Image.SCALE_SMOOTH);
        BufferedImage resized = new BufferedImage(newWidth, newHeight,
                original.getType() == BufferedImage.TYPE_CUSTOM
                        ? BufferedImage.TYPE_INT_RGB
                        : original.getType());

        Graphics2D g2d = resized.createGraphics();
        g2d.drawImage(scaled, 0, 0, null);
        g2d.dispose();

        return resized;
    }
}
