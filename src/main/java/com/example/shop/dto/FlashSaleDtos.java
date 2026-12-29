package com.example.shop.dto;

import com.example.shop.model.FlashSale;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class FlashSaleDtos {
    private FlashSaleDtos() {
    }

    public record FlashSaleRequest(
            String title,
            String description,
            Long productId,
            String targetUrl,
            BigDecimal originalPrice,
            @NotNull @PositiveOrZero BigDecimal salePrice,
            @Min(0) @Max(100) Integer discountPercent,
            String imageUrl,
            String badgeText,
            String highlightStyle,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startsAt,
            @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endsAt,
            Boolean active,
            @PositiveOrZero Integer displayOrder
    ) {
    }

    public record FlashSaleResponse(
            Long id,
            String title,
            String description,
            Long productId,
            String targetUrl,
            BigDecimal originalPrice,
            BigDecimal salePrice,
            Integer discountPercent,
            String imageUrl,
            String badgeText,
            String highlightStyle,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            boolean active,
            int displayOrder,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public static FlashSaleResponse from(FlashSale sale) {
            return new FlashSaleResponse(
                    sale.getId(),
                    sale.getTitle(),
                    sale.getDescription(),
                    sale.getProductId(),
                    sale.getTargetUrl(),
                    sale.getOriginalPrice(),
                    sale.getSalePrice(),
                    sale.getDiscountPercent(),
                    sale.getImageUrl(),
                    sale.getBadgeText(),
                    sale.getHighlightStyle(),
                    sale.getStartsAt(),
                    sale.getEndsAt(),
                    sale.isActive(),
                    sale.getDisplayOrder(),
                    sale.getCreatedAt(),
                    sale.getUpdatedAt()
            );
        }
    }
}
