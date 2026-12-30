package com.example.shop.service;

import com.example.shop.model.Product;
import com.example.shop.model.ProductImage;
import com.example.shop.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
@Order(Ordered.LOWEST_PRECEDENCE)
public class ProductImageMigration implements ApplicationRunner {
    private final ProductRepository products;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        products.findAllWithImages().forEach(this::migrateLegacyImage);
    }

    private void migrateLegacyImage(Product product) {
        if (!product.getImages().isEmpty()
                || product.getImageUrl() == null
                || product.getImageUrl().isBlank()) {
            return;
        }
        ProductImage image = new ProductImage();
        image.setProduct(product);
        image.setUrl(product.getImageUrl());
        image.setDisplayOrder(0);
        image.setPrimary(true);
        product.getImages().add(image);
    }
}
