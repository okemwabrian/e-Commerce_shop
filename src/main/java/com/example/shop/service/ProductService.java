package com.example.shop.service;

import com.example.shop.dto.ProductDtos.ProductRequest;
import com.example.shop.dto.ProductDtos.ProductResponse;
import com.example.shop.dto.ProductDtos.SuggestionResponse;
import com.example.shop.exception.BadRequestException;
import com.example.shop.exception.ConflictException;
import com.example.shop.exception.ResourceNotFoundException;
import com.example.shop.model.FlashSale;
import com.example.shop.model.Product;
import com.example.shop.model.ProductImage;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional
public class ProductService {
    private static final int MAX_IMAGES_PER_PRODUCT = 15;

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
        applyFields(product, request);
        addInitialImages(product, List.of(), request.imageUrls(), request.imageUrl());
        return ProductResponse.from(productRepository.save(product));
    }

    public ProductResponse createForAdmin(ProductRequest request, MultipartFile image,
                                          List<MultipartFile> images) {
        Product product = new Product();
        applyFields(product, request);
        List<MultipartFile> uploads = nonEmptyImages(images);
        if (hasImage(image)) {
            uploads.add(0, image);
        }
        addInitialImages(product, uploads, request.imageUrls(),
                hasImage(image) ? null : request.imageUrl());
        return ProductResponse.from(productRepository.save(product));
    }

    public ProductResponse update(Long id, ProductRequest request) {
        Product product = getEntity(id);
        List<String> previousImages = imageUrls(product);
        applyFields(product, request);
        updateRequestedImages(product, request);
        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        deleteRemovedImages(previousImages, product);
        return response;
    }

    public ProductResponse updateForAdmin(Long id, ProductRequest request, MultipartFile image,
                                          List<MultipartFile> images) {
        Product product = getAdminEntity(id);
        List<String> previousImages = imageUrls(product);
        applyFields(product, request);

        ensureLegacyImage(product);
        List<MultipartFile> additionalUploads = nonEmptyImages(images);
        List<String> additionalUrls = request.imageUrls();
        boolean replacesPrimary = hasImage(image) || hasText(request.imageUrl());
        int additions = additionalUploads.size()
                + newImageUrls(product, additionalUrls).size();
        validateImageCapacity(product, additionalUploads, additionalUrls,
                replacesPrimary && primaryImage(product) == null && additions == 0 ? 1 : 0);
        try {
            addImages(product, additionalUploads, additionalUrls);
            if (hasImage(image)) {
                replacePrimaryImage(product, imageStorage.store(image, "products"), false);
            } else if (hasText(request.imageUrl())) {
                replacePrimaryImage(product, request.imageUrl().trim(), false);
            }

            ProductResponse response =
                    ProductResponse.from(productRepository.saveAndFlush(product));
            deleteRemovedImages(previousImages, product);
            return response;
        } catch (RuntimeException ex) {
            deleteNewImages(previousImages, product);
            throw ex;
        }
    }

    public ProductResponse updateForAdminJson(Long id, ProductRequest request) {
        Product product = getAdminEntity(id);
        List<String> previousImages = imageUrls(product);
        applyFields(product, request);
        updateRequestedImages(product, request);
        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        deleteRemovedImages(previousImages, product);
        return response;
    }

    public ProductResponse addImages(Long id, MultipartFile image, List<MultipartFile> images,
                                     List<String> imageUrls, String imageUrl) {
        Product product = getAdminEntity(id);
        List<String> previousImages = imageUrls(product);
        ensureLegacyImage(product);
        List<MultipartFile> uploads = nonEmptyImages(images);
        if (hasImage(image)) {
            uploads.add(0, image);
        }
        List<String> urls = new ArrayList<>();
        if (imageUrls != null) {
            urls.addAll(imageUrls);
        }
        if (hasText(imageUrl)) {
            urls.add(imageUrl);
        }
        addImages(product, uploads, urls);
        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        deleteRemovedImages(previousImages, product);
        return response;
    }

    public ProductResponse deleteImage(Long productId, Long imageId) {
        Product product = getAdminEntity(productId);
        ensureLegacyImage(product);
        List<String> previousImages = imageUrls(product);
        ProductImage image = product.getImages().stream()
                .filter(candidate -> Objects.equals(candidate.getId(), imageId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Product image not found"));
        product.getImages().remove(image);
        synchronizePrimary(product);
        ProductResponse response = ProductResponse.from(productRepository.saveAndFlush(product));
        deleteRemovedImages(previousImages, product);
        return response;
    }

    public ProductResponse setPrimaryImage(Long productId, Long imageId) {
        Product product = getAdminEntity(productId);
        ensureLegacyImage(product);
        ProductImage image = product.getImages().stream()
                .filter(candidate -> Objects.equals(candidate.getId(), imageId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Product image not found"));
        product.getImages().forEach(candidate -> candidate.setPrimary(candidate == image));
        synchronizePrimary(product);
        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    public void deleteForAdmin(Long id) {
        Product product = getAdminEntity(id);
        if (cartItems.existsByProduct_Id(id) || orderItems.existsByProduct_Id(id)) {
            throw new ConflictException(
                    "Product cannot be deleted because it is referenced by existing orders or cart items.");
        }

        List<String> imageUrls = imageUrls(product);
        productRepository.delete(product);
        productRepository.flush();
        imageUrls.forEach(url -> imageStorage.deleteIfOwned(url, "products"));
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

    private void updateRequestedImages(Product product, ProductRequest request) {
        ensureLegacyImage(product);
        boolean hasAdditionalUrls = request.imageUrls() != null
                && !request.imageUrls().isEmpty();
        replacePrimaryImage(product, request.imageUrl(), !hasAdditionalUrls
                && !hasText(request.imageUrl()));
        addImages(product, List.of(), request.imageUrls());
    }

    private void addInitialImages(Product product, List<MultipartFile> uploads,
                                  List<String> imageUrls, String legacyImageUrl) {
        List<String> urls = new ArrayList<>();
        if (imageUrls != null) {
            urls.addAll(imageUrls);
        }
        if (hasText(legacyImageUrl)) {
            urls.add(legacyImageUrl);
        }
        addImages(product, uploads, urls);
    }

    private void addImages(Product product, List<MultipartFile> uploads,
                           List<String> requestedUrls) {
        List<MultipartFile> files = nonEmptyImages(uploads);
        List<String> urls = newImageUrls(product, requestedUrls);
        validateImageCapacity(product, files, urls, 0);

        List<String> storedUrls = new ArrayList<>();
        try {
            for (MultipartFile file : files) {
                String url = imageStorage.store(file, "products");
                storedUrls.add(url);
                addImage(product, url);
            }
            for (String url : urls) {
                addImage(product, url);
            }
        } catch (RuntimeException ex) {
            storedUrls.forEach(url -> imageStorage.deleteIfOwned(url, "products"));
            throw ex;
        }
    }

    private void validateImageCapacity(Product product, List<MultipartFile> uploads,
                                       List<String> requestedUrls, int reservedImages) {
        int newUrlCount = newImageUrls(product, requestedUrls).size();
        int uploadCount = nonEmptyImages(uploads).size();
        if (product.getImages().size() + uploadCount + newUrlCount + reservedImages
                > MAX_IMAGES_PER_PRODUCT) {
            throw new BadRequestException("A product can have no more than 15 images");
        }
    }

    private List<String> newImageUrls(Product product, List<String> requestedUrls) {
        LinkedHashSet<String> existing = new LinkedHashSet<>();
        product.getImages().forEach(image -> existing.add(image.getUrl()));
        LinkedHashSet<String> additions = new LinkedHashSet<>();
        if (requestedUrls != null) {
            requestedUrls.stream()
                    .filter(this::hasText)
                    .map(String::trim)
                    .filter(url -> !existing.contains(url))
                    .forEach(additions::add);
        }
        return new ArrayList<>(additions);
    }

    private void addImage(Product product, String url) {
        ProductImage image = new ProductImage();
        image.setProduct(product);
        image.setUrl(url);
        image.setDisplayOrder(product.getImages().size());
        image.setPrimary(product.getImages().isEmpty());
        product.getImages().add(image);
        synchronizePrimary(product);
    }

    private void replacePrimaryImage(Product product, String url, boolean clearWhenMissing) {
        ensureLegacyImage(product);
        ProductImage primary = primaryImage(product);
        if (!hasText(url)) {
            if (clearWhenMissing && primary != null) {
                product.getImages().remove(primary);
                synchronizePrimary(product);
            }
            return;
        }
        if (primary == null) {
            addImage(product, url.trim());
        } else {
            primary.setUrl(url.trim());
            synchronizePrimary(product);
        }
    }

    private void ensureLegacyImage(Product product) {
        if (product.getImages().isEmpty() && hasText(product.getImageUrl())) {
            addImage(product, product.getImageUrl());
        }
    }

    private ProductImage primaryImage(Product product) {
        return product.getImages().stream()
                .filter(ProductImage::isPrimary)
                .findFirst()
                .orElseGet(() -> product.getImages().stream().findFirst().orElse(null));
    }

    private void synchronizePrimary(Product product) {
        List<ProductImage> images = product.getImages().stream()
                .sorted(Comparator.comparingInt(ProductImage::getDisplayOrder)
                        .thenComparing(ProductImage::getId,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        ProductImage primary = images.stream()
                .filter(ProductImage::isPrimary)
                .findFirst()
                .orElse(images.isEmpty() ? null : images.get(0));
        for (int index = 0; index < images.size(); index++) {
            ProductImage image = images.get(index);
            image.setDisplayOrder(index);
            image.setPrimary(image == primary);
        }
        product.setImageUrl(primary == null ? null : primary.getUrl());
    }

    private List<String> imageUrls(Product product) {
        if (product.getImages().isEmpty()) {
            return hasText(product.getImageUrl()) ? List.of(product.getImageUrl()) : List.of();
        }
        return product.getImages().stream()
                .map(ProductImage::getUrl)
                .distinct()
                .toList();
    }

    private void deleteRemovedImages(List<String> previousImages, Product product) {
        List<String> currentImages = imageUrls(product);
        previousImages.stream()
                .filter(url -> !currentImages.contains(url))
                .distinct()
                .forEach(url -> imageStorage.deleteIfOwned(url, "products"));
    }

    private void deleteNewImages(List<String> previousImages, Product product) {
        imageUrls(product).stream()
                .filter(url -> !previousImages.contains(url))
                .distinct()
                .forEach(url -> imageStorage.deleteIfOwned(url, "products"));
    }

    private List<MultipartFile> nonEmptyImages(List<MultipartFile> images) {
        if (images == null || images.isEmpty()) {
            return new ArrayList<>();
        }
        return images.stream().filter(this::hasImage).collect(
                java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    private Map<Long, FlashSale> activeSalesByProduct() {
        Map<Long, FlashSale> salesByProduct = new HashMap<>();
        flashSales.findActiveAt(LocalDateTime.now()).stream()
                .filter(sale -> sale.getProductId() != null)
                .forEach(sale -> salesByProduct.putIfAbsent(sale.getProductId(), sale));
        return salesByProduct;
    }
}
