package com.example.shop.service;

import com.example.shop.model.FlashSale;
import com.example.shop.model.Product;
import com.example.shop.repository.FlashSaleRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class PricingService {
    private final FlashSaleRepository flashSales;

    @Value("${shop.shipping-fee}")
    private BigDecimal shippingFee;

    @Value("${shop.free-shipping-threshold}")
    private BigDecimal freeThreshold;

    public PricingService(FlashSaleRepository flashSales) {
        this.flashSales = flashSales;
    }

    public BigDecimal unitPrice(Product product) {
        return flashSales.findActiveForProductAt(product.getId(), LocalDateTime.now()).stream()
                .findFirst()
                .map(FlashSale::getSalePrice)
                .orElse(product.getPrice());
    }

    public BigDecimal shipping(BigDecimal subtotal) {
        if (subtotal.signum() == 0 || subtotal.compareTo(freeThreshold) >= 0) {
            return BigDecimal.ZERO;
        }
        return shippingFee;
    }
}
