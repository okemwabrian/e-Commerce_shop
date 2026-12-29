package com.example.shop.service;

import com.example.shop.dto.FlashSaleDtos.FlashSaleRequest;
import com.example.shop.dto.FlashSaleDtos.FlashSaleResponse;
import com.example.shop.exception.BadRequestException;
import com.example.shop.exception.ConflictException;
import com.example.shop.exception.ResourceNotFoundException;
import com.example.shop.model.FlashSale;
import com.example.shop.model.Product;
import com.example.shop.repository.FlashSaleRepository;
import com.example.shop.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FlashSaleService {
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final String FLASH_SALES_SUBDIR = "flash-sales";
    private static final String PUBLIC_URL_PREFIX = "/uploads/flash-sales/";
    private static final Map<String, String> ALLOWED_MIME_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/gif", ".gif"
    );

    private final FlashSaleRepository flashSales;
    private final ProductRepository products;

    @Value("${app.upload.dir:./uploads}")
    private String uploadBaseDir;

    @Transactional(readOnly = true)
    public List<FlashSaleResponse> listActive() {
        return flashSales.findActiveAt(LocalDateTime.now()).stream()
                .map(FlashSaleResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<FlashSaleResponse> listAll() {
        return flashSales.findAllByOrderByDisplayOrderAscCreatedAtDesc().stream()
                .map(FlashSaleResponse::from)
                .toList();
    }

    @Transactional
    public FlashSaleResponse create(FlashSaleRequest request, MultipartFile image) {
        FlashSale sale = new FlashSale();
        Product product = linkedProduct(request.productId());
        applyFields(sale, request, product, true);
        validateSale(sale, null);

        if (image != null && !image.isEmpty()) {
            sale.setImageUrl(storeImage(image));
        }

        return FlashSaleResponse.from(flashSales.save(sale));
    }

    @Transactional
    public FlashSaleResponse update(Long id, FlashSaleRequest request, MultipartFile image) {
        FlashSale sale = findOrThrow(id);
        String previousImageUrl = sale.getImageUrl();
        Product product = linkedProduct(request.productId());
        applyFields(sale, request, product, false);
        validateSale(sale, id);

        if (image != null && !image.isEmpty()) {
            sale.setImageUrl(storeImage(image));
        } else if (hasText(request.imageUrl())) {
            sale.setImageUrl(request.imageUrl().trim());
        }

        FlashSaleResponse response = FlashSaleResponse.from(flashSales.saveAndFlush(sale));
        if (!Objects.equals(previousImageUrl, sale.getImageUrl())) {
            deleteLocalImageIfOwned(previousImageUrl);
        }
        return response;
    }

    @Transactional
    public FlashSaleResponse toggle(Long id) {
        FlashSale sale = findOrThrow(id);
        sale.setActive(!sale.isActive());
        if (sale.isActive()) {
            validateNoOverlap(sale, id);
        }
        return FlashSaleResponse.from(flashSales.save(sale));
    }

    @Transactional
    public void delete(Long id) {
        FlashSale sale = findOrThrow(id);
        String imageUrl = sale.getImageUrl();
        flashSales.delete(sale);
        flashSales.flush();
        deleteLocalImageIfOwned(imageUrl);
    }

    private FlashSale findOrThrow(Long id) {
        return flashSales.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Flash sale not found"));
    }

    private void validateSale(FlashSale sale, Long excludedId) {
        if (sale.getTitle() == null || sale.getTitle().isBlank()) {
            throw new BadRequestException("title is required when no product is linked");
        }
        if (sale.getOriginalPrice() == null || sale.getOriginalPrice().signum() <= 0) {
            throw new BadRequestException("originalPrice must be greater than zero");
        }
        if (sale.getSalePrice() == null || sale.getSalePrice().signum() < 0) {
            throw new BadRequestException("salePrice must be zero or greater");
        }
        if (sale.getEndsAt() == null) {
            throw new BadRequestException("endsAt is required");
        }
        if (sale.getStartsAt() != null && !sale.getEndsAt().isAfter(sale.getStartsAt())) {
            throw new BadRequestException("endsAt must be after startsAt");
        }
        if (sale.getSalePrice().compareTo(sale.getOriginalPrice()) > 0) {
            throw new BadRequestException("salePrice cannot exceed originalPrice");
        }
        if (sale.isActive()) {
            validateNoOverlap(sale, excludedId);
        }
    }

    private void validateNoOverlap(FlashSale sale, Long excludedId) {
        if (sale.getProductId() != null
                && flashSales.existsOverlappingActiveProductSale(
                sale.getProductId(), sale.getStartsAt(), sale.getEndsAt(), excludedId)) {
            throw new ConflictException(
                    "An active flash sale already overlaps this product's sale period.");
        }
    }

    private void applyFields(FlashSale sale, FlashSaleRequest request, Product product,
                             boolean isCreate) {
        sale.setTitle(hasText(request.title())
                ? request.title().trim()
                : product == null ? null : product.getName());
        sale.setDescription(hasText(request.description())
                ? request.description().trim()
                : product == null ? null : product.getDescription());
        sale.setProductId(request.productId());
        sale.setTargetUrl(hasText(request.targetUrl())
                ? request.targetUrl().trim()
                : product == null ? null : "/products/" + product.getId());
        BigDecimal originalPrice = request.originalPrice() != null
                ? request.originalPrice()
                : product == null ? null : product.getPrice();
        sale.setOriginalPrice(toStoredPrice(originalPrice));
        sale.setSalePrice(toStoredPrice(request.salePrice()));
        sale.setDiscountPercent(resolveDiscountPercent(
                sale.getOriginalPrice(), sale.getSalePrice()));
        if (hasText(request.imageUrl())) {
            sale.setImageUrl(request.imageUrl().trim());
        } else if (product != null) {
            sale.setImageUrl(product.getImageUrl());
        } else if (isCreate) {
            sale.setImageUrl(null);
        }
        sale.setBadgeText(hasText(request.badgeText()) ? request.badgeText().trim() : "FLASH SALE");
        sale.setHighlightStyle(hasText(request.highlightStyle())
                ? request.highlightStyle().trim()
                : "BLINK_RED");
        sale.setStartsAt(request.startsAt());
        sale.setEndsAt(request.endsAt());
        if (request.active() != null) {
            sale.setActive(request.active());
        } else if (isCreate) {
            sale.setActive(true);
        }
        sale.setDisplayOrder(request.displayOrder() != null ? request.displayOrder() : 0);
    }

    private int resolveDiscountPercent(BigDecimal originalPrice, BigDecimal salePrice) {
        if (originalPrice == null || originalPrice.signum() <= 0 || salePrice == null) {
            return 0;
        }
        return originalPrice.subtract(salePrice)
                .multiply(BigDecimal.valueOf(100))
                .divide(originalPrice, 0, RoundingMode.HALF_UP)
                .intValue();
    }

    private BigDecimal toStoredPrice(BigDecimal price) {
        return price == null ? null : price.setScale(2, RoundingMode.HALF_UP);
    }

    private Product linkedProduct(Long productId) {
        if (productId == null) {
            return null;
        }
        return products.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
    }

    private String storeImage(MultipartFile file) {
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BadRequestException("Image size must not exceed 5 MB");
        }
        String contentType = file.getContentType();
        String ext = contentType == null ? null : ALLOWED_MIME_TYPES.get(contentType.toLowerCase());
        if (ext == null) {
            throw new BadRequestException(
                    "Invalid image type. Allowed types: jpeg, png, webp, gif");
        }

        Path targetDir = flashSalesDir();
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
            throw new IllegalStateException("Failed to store flash sale image", ex);
        }

        return PUBLIC_URL_PREFIX + filename;
    }

    private void deleteLocalImageIfOwned(String imageUrl) {
        if (imageUrl == null || !imageUrl.startsWith(PUBLIC_URL_PREFIX)) {
            return;
        }
        String filename = imageUrl.substring(PUBLIC_URL_PREFIX.length());
        if (filename.isBlank() || filename.contains("/") || filename.contains("\\")) {
            return;
        }
        Path targetDir = flashSalesDir();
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

    private Path flashSalesDir() {
        return Paths.get(uploadBaseDir, FLASH_SALES_SUBDIR).toAbsolutePath().normalize();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
