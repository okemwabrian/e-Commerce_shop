package com.example.shop.dto;

import com.example.shop.model.Category;
import com.example.shop.model.FlashSale;
import com.example.shop.model.Product;
import com.example.shop.model.ProductImage;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

public final class ProductDtos {
    private ProductDtos() {
    }

    public record ProductRequest(
            @NotBlank String name,
            String description,
            @NotNull @Positive BigDecimal price,
            @PositiveOrZero int stock,
            String brand,
            String imageUrl,
            @NotNull Long categoryId,
            List<String> imageUrls
    ) {
    }

    public record ProductImageResponse(
            Long id,
            String url,
            int displayOrder,
            boolean isPrimary
    ) {
        public static ProductImageResponse from(ProductImage image) {
            return new ProductImageResponse(image.getId(), image.getUrl(),
                    image.getDisplayOrder(), image.isPrimary());
        }
    }

    public record ProductResponse(
            Long id,
            String name,
            String description,
            BigDecimal price,
            int stock,
            String brand,
            String imageUrl,
            Long categoryId,
            String categoryName,
            LocalDateTime createdAt,
            BigDecimal salePrice,
            BigDecimal originalPrice,
            Integer discountPercent,
            LocalDateTime flashSaleEndsAt,
            String flashSaleBadgeText,
            String flashSaleStyle,
            List<ProductImageResponse> images
    ) {
        public static ProductResponse from(Product product) {
            return from(product, null);
        }

        public static ProductResponse from(Product product, FlashSale sale) {
            Category category = product.getCategory();
            List<ProductImageResponse> images = product.getImages().stream()
                    .sorted(Comparator.comparingInt(ProductImage::getDisplayOrder)
                            .thenComparing(ProductImage::getId,
                                    Comparator.nullsLast(Comparator.naturalOrder())))
                    .map(ProductImageResponse::from)
                    .toList();
            if (images.isEmpty() && product.getImageUrl() != null
                    && !product.getImageUrl().isBlank()) {
                images = List.of(new ProductImageResponse(
                        null, product.getImageUrl(), 0, true));
            }
            return new ProductResponse(product.getId(), product.getName(), product.getDescription(),
                    product.getPrice(), product.getStock(), product.getBrand(), product.getImageUrl(),
                    category == null ? null : category.getId(),
                    category == null ? null : category.getName(), product.getCreatedAt(),
                    sale == null ? null : sale.getSalePrice(),
                    sale == null ? null : sale.getOriginalPrice(),
                    sale == null ? null : sale.getDiscountPercent(),
                    sale == null ? null : sale.getEndsAt(),
                    sale == null ? null : sale.getBadgeText(),
                    sale == null ? null : sale.getHighlightStyle(), images);
        }
    }

    public record SuggestionResponse(List<String> products, List<String> categories) {
    }
}
