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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class FlashSaleService {
    private static final String FLASH_SALES_SUBDIR = "flash-sales";

    private final FlashSaleRepository flashSales;
    private final ProductRepository products;
    private final ImageStorageService imageStorage;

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
            sale.setImageUrl(imageStorage.store(image, FLASH_SALES_SUBDIR));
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
            sale.setImageUrl(imageStorage.store(image, FLASH_SALES_SUBDIR));
        } else if (hasText(request.imageUrl())) {
            sale.setImageUrl(request.imageUrl().trim());
        }

        FlashSaleResponse response = FlashSaleResponse.from(flashSales.saveAndFlush(sale));
        if (!Objects.equals(previousImageUrl, sale.getImageUrl())) {
            imageStorage.deleteIfOwned(previousImageUrl, FLASH_SALES_SUBDIR);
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
        imageStorage.deleteIfOwned(imageUrl, FLASH_SALES_SUBDIR);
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
        if (sale.getStartsAt() != null && sale.getEndsAt() != null
                && !sale.getEndsAt().isAfter(sale.getStartsAt())) {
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
        if (sale.getProductId() != null && flashSales
                .findByProductIdAndActiveTrue(sale.getProductId()).stream()
                .filter(existing -> !Objects.equals(existing.getId(), excludedId))
                .anyMatch(existing -> overlaps(existing, sale))) {
            throw new ConflictException(
                    "An active flash sale already overlaps this product's sale period.");
        }
    }

    private boolean overlaps(FlashSale existing, FlashSale candidate) {
        boolean existingEndsAfterCandidateStarts = candidate.getStartsAt() == null
                || existing.getEndsAt() == null
                || !existing.getEndsAt().isBefore(candidate.getStartsAt());
        boolean existingStartsBeforeCandidateEnds = candidate.getEndsAt() == null
                || existing.getStartsAt() == null
                || !existing.getStartsAt().isAfter(candidate.getEndsAt());
        return existingEndsAfterCandidateStarts && existingStartsBeforeCandidateEnds;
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
