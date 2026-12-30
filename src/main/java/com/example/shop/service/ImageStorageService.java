package com.example.shop.service;

import com.example.shop.exception.BadRequestException;
import com.example.shop.exception.FileStorageException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;

@Service
public class ImageStorageService {
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final Map<String, String> ALLOWED_MIME_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/gif", ".gif"
    );

    @Value("${app.upload.dir:./uploads}")
    private String uploadBaseDir;

    public String store(MultipartFile file, String subdir) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Image file is required");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BadRequestException("Image size must not exceed 5 MB");
        }
        String contentType = file.getContentType();
        String ext = contentType == null ? null : ALLOWED_MIME_TYPES.get(contentType.toLowerCase());
        if (ext == null) {
            throw new BadRequestException(
                    "Invalid image type. Allowed types: jpeg, png, webp, gif");
        }

        Path targetDir = resolveSubdir(subdir);
        String filename = UUID.randomUUID() + ext;
        Path targetFile = targetDir.resolve(filename).normalize();
        if (!targetFile.startsWith(targetDir)) {
            throw new BadRequestException("Invalid image path");
        }

        try {
            Files.createDirectories(targetDir);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, targetFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new FileStorageException("Failed to store image", ex);
        }

        return publicPrefix(subdir) + filename;
    }

    public void deleteIfOwned(String imageUrl, String subdir) {
        String prefix = publicPrefix(subdir);
        if (imageUrl == null || !imageUrl.startsWith(prefix)) {
            return;
        }
        String filename = imageUrl.substring(prefix.length());
        if (filename.isBlank() || filename.contains("/") || filename.contains("\\")) {
            return;
        }
        Path targetDir = resolveSubdir(subdir);
        Path file = targetDir.resolve(filename).normalize();
        if (!file.startsWith(targetDir)) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Best-effort cleanup; do not fail DB transaction if file deletion fails
        }
    }

    private Path resolveSubdir(String subdir) {
        return Paths.get(uploadBaseDir, subdir).toAbsolutePath().normalize();
    }

    private String publicPrefix(String subdir) {
        return "/uploads/" + subdir + "/";
    }
}
