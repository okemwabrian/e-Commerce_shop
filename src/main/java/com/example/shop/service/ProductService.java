package com.example.shop.service;

import com.example.shop.dto.ProductDtos.ProductRequest;
import com.example.shop.dto.ProductDtos.ProductResponse;
import com.example.shop.dto.ProductDtos.SuggestionResponse;
import com.example.shop.exception.ConflictException;
import com.example.shop.exception.ResourceNotFoundException;
import com.example.shop.model.FlashSale;
import com.example.shop.model.Product;
import com.example.shop.repository.CartItemRepository;
import com.example.shop.repository.CategoryRepository;
import com.example.shop.repository.FlashSaleRepository;
import com.example.shop.repository.OrderItemRepository;
import com.example.shop.repository.ProductRepository;
import com.example.shop.repository.ProductSpecs;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional
public class ProductService {
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final CategoryService categoryService;
    private final FlashSaleRepository flashSales;
    private final CartItemRepository cartItems;
    private final OrderItemRepository orderItems;
    private final ImageStorageService imageStorage;

    @Transactional(readOnly = true)
    public Page<ProductResponse> search(String query, Long categoryId, BigDecimal min,
                                        BigDecimal max, Pageable pageable) {
        List<Long> categoryIds = categoryId == null
                ? null
                : categoryService.idsWithChildren(categoryId);
        Map<Long, FlashSale> salesByProduct = activeSalesByProduct();
        return productRepository
                .findAll(ProductSpecs.filter(query, categoryIds, min, max), pageable)
                .map(product -> ProductResponse.from(product, salesByProduct.get(product.getId())));
    }

    @Transactional(readOnly = true)
    public ProductResponse get(Long id) {
        Product product = getEntity(id);
        FlashSale sale = flashSales
                .findActiveForProductAt(id, LocalDateTime.now()).stream()
                .findFirst()
                .orElse(null);
        return ProductResponse.from(product, sale);
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> adminList() {
        return productRepository.findAllForAdmin().stream()
                .map(ProductResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse getForAdmin(Long id) {
        return ProductResponse.from(getAdminEntity(id));
    }

    /** Hidden products count as missing to callers such as carts and orders. */
    @Transactional(readOnly = true)
    public Product getEntity(Long id) {
        return productRepository.findById(id)
                .filter(Product::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }

    public ProductResponse create(ProductRequest request) {
        Product product = new Product();
        apply(product, request);
        return ProductResponse.from(productRepository.save(product));
    }

    public ProductResponse createForAdmin(ProductRequest request, MultipartFile image) {
        Product product = new Product();
        apply(product, request);
        if (hasImage(image)) {
            product.setImageUrl(imageStorage.store(image, "products"));
        } else {
            product.setImageUrl(trimToNull(request.imageUrl()));
        }
        return ProductResponse.from(productRepository.save(product));
    }

    public ProductResponse update(Long id, ProductRequest request) {
        Product product = getEntity(id);
        apply(product, request);
        return ProductResponse.from(product);
    }

    public ProductResponse updateForAdmin(Long id, ProductRequest request, MultipartFile image) {
        Product product = getAdminEntity(id);
        String previousImageUrl = product.getImageUrl();
        applyFields(product, request);

        if (hasImage(image)) {
            product.setImageUrl(imageStorage.store(image, "products"));
        } else if (hasText(request.imageUrl())) {
            product.setImageUrl(request.imageUrl().trim());
        }

        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        if (!Objects.equals(previousImageUrl, product.getImageUrl())) {
            imageStorage.deleteIfOwned(previousImageUrl, "products");
        }
        return response;
    }

    public ProductResponse updateForAdminJson(Long id, ProductRequest request) {
        Product product = getAdminEntity(id);
        String previousImageUrl = product.getImageUrl();
        apply(product, request);
        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        if (!Objects.equals(previousImageUrl, product.getImageUrl())) {
            imageStorage.deleteIfOwned(previousImageUrl, "products");
        }
        return response;
    }

    public void deleteForAdmin(Long id) {
        Product product = getAdminEntity(id);
        if (cartItems.existsByProduct_Id(id) || orderItems.existsByProduct_Id(id)) {
            throw new ConflictException(
                    "Product cannot be deleted because it is referenced by existing orders or cart items.");
        }

        String imageUrl = product.getImageUrl();
        productRepository.delete(product);
        productRepository.flush();
        imageStorage.deleteIfOwned(imageUrl, "products");
    }

    public void deactivate(Long id) {
        getEntity(id).setActive(false);
    }

    @Transactional(readOnly = true)
    public SuggestionResponse suggestions(String query) {
        if (query == null || query.trim().length() < 2) {
            return new SuggestionResponse(List.of(), List.of());
        }

        String trimmedQuery = query.trim();
        List<String> products = productRepository
                .findTop8ByActiveTrueAndNameContainingIgnoreCase(trimmedQuery)
                .stream()
                .map(Product::getName)
                .toList();
        List<String> categories = categoryRepository
                .findTop5ByNameContainingIgnoreCase(trimmedQuery)
                .stream()
                .map(category -> category.getName())
                .toList();
        return new SuggestionResponse(products, categories);
    }

    private void apply(Product product, ProductRequest request) {
        applyFields(product, request);
        product.setImageUrl(request.imageUrl());
    }

    private void applyFields(Product product, ProductRequest request) {
        product.setName(request.name().trim());
        product.setDescription(request.description());
        product.setPrice(request.price());
        product.setStock(request.stock());
        product.setBrand(request.brand());
        product.setCategory(categoryService.getEntity(request.categoryId()));
    }

    private Product getAdminEntity(Long id) {
        return productRepository.findForAdminById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
    }

    private boolean hasImage(MultipartFile image) {
        return image != null && !image.isEmpty();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private Map<Long, FlashSale> activeSalesByProduct() {
        Map<Long, FlashSale> salesByProduct = new HashMap<>();
        flashSales.findActiveAt(LocalDateTime.now()).stream()
                .filter(sale -> sale.getProductId() != null)
                .forEach(sale -> salesByProduct.putIfAbsent(sale.getProductId(), sale));
        return salesByProduct;
    }
}
