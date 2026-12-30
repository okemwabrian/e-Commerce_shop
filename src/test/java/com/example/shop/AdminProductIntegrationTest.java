package com.example.shop;

import com.example.shop.model.AppUser;
import com.example.shop.model.Category;
import com.example.shop.model.Product;
import com.example.shop.model.Role;
import com.example.shop.repository.AppUserRepository;
import com.example.shop.repository.CategoryRepository;
import com.example.shop.repository.ProductRepository;
import com.example.shop.security.JwtService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminProductIntegrationTest {
    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void overrideUploadDir(DynamicPropertyRegistry registry) {
        registry.add("app.upload.dir", () -> tempUploadDir.toString());
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ProductRepository products;

    @Autowired
    private CategoryRepository categories;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private String adminToken;
    private String customerToken;
    private Long categoryId;

    @BeforeEach
    void setUp() {
        Category category = new Category();
        category.setName("Admin product test");
        category.setSlug("admin-product-" + UUID.randomUUID());
        categoryId = categories.save(category).getId();
        adminToken = createToken(Role.ADMIN);
        customerToken = createToken(Role.CUSTOMER);
    }

    @Test
    void adminCanUploadReplaceAndDeleteProductImage() throws Exception {
        MvcResult create = mvc.perform(multipart("/api/admin/products")
                        .file(image("first.png", "image/png"))
                        .param("name", "Upload test")
                        .param("description", "Description")
                        .param("price", "12.50")
                        .param("stock", "4")
                        .param("brand", "Example")
                        .param("categoryId", categoryId.toString())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.imageUrl", startsWith("/uploads/products/")))
                .andReturn();

        String response = create.getResponse().getContentAsString();
        Number idNumber = JsonPath.read(response, "$.id");
        long id = idNumber.longValue();
        String firstImageUrl = JsonPath.read(response, "$.imageUrl");
        Path firstImage = tempUploadDir.resolve(firstImageUrl.substring("/uploads/".length()));
        assertTrue(Files.exists(firstImage));
        mvc.perform(get(firstImageUrl)).andExpect(status().isOk());

        MvcResult update = mvc.perform(multipart(HttpMethod.PUT, "/api/admin/products/" + id)
                        .file(image("second.webp", "image/webp"))
                        .param("name", "Updated upload test")
                        .param("price", "15.00")
                        .param("stock", "3")
                        .param("categoryId", categoryId.toString())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated upload test"))
                .andExpect(jsonPath("$.imageUrl", startsWith("/uploads/products/")))
                .andReturn();

        String secondImageUrl = JsonPath.read(
                update.getResponse().getContentAsString(), "$.imageUrl");
        Path secondImage = tempUploadDir.resolve(secondImageUrl.substring("/uploads/".length()));
        assertFalse(Files.exists(firstImage));
        assertTrue(Files.exists(secondImage));

        mvc.perform(delete("/api/admin/products/" + id)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());
        assertFalse(Files.exists(secondImage));
    }

    @Test
    void jsonProductRequestsAndImageValidationRemainSupported() throws Exception {
        String body = """
                {"name":"JSON product","description":"Details","price":9.99,"stock":2,
                "brand":"Example","imageUrl":"https://example.test/product.png",
                "categoryId":%d}
                """.formatted(categoryId);
        MvcResult result = mvc.perform(post("/api/admin/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.imageUrl").value("https://example.test/product.png"))
                .andReturn();
        Number idNumber = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
        long id = idNumber.longValue();

        mvc.perform(put("/api/admin/products/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("JSON product", "Updated JSON product"))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated JSON product"));

        mvc.perform(multipart(HttpMethod.PUT, "/api/admin/products/" + id)
                        .param("name", "Updated JSON product")
                        .param("price", "9.99")
                        .param("stock", "2")
                        .param("categoryId", categoryId.toString())
                        .param("imageUrl", "https://example.test/replacement.png")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl")
                        .value("https://example.test/replacement.png"));

        mvc.perform(multipart("/api/admin/products")
                        .file(image("not-an-image.txt", "text/plain"))
                        .param("name", "Bad image")
                        .param("price", "1.00")
                        .param("stock", "1")
                        .param("categoryId", categoryId.toString())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/admin/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","price":-1,"stock":-1,"categoryId":%d}
                                """.formatted(categoryId))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Validation failed:")))
                .andExpect(jsonPath("$.fieldErrors.name").exists());

        mvc.perform(multipart("/api/admin/products")
                        .file(new MockMultipartFile("image", "large.png", "image/png",
                                new byte[5 * 1024 * 1024 + 1]))
                        .param("name", "Oversized image")
                        .param("price", "1.00")
                        .param("stock", "1")
                        .param("categoryId", categoryId.toString())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        mvc.perform(delete("/api/admin/products/" + id)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    @Test
    void productSupportsMultipleImagesAndPrimaryImageManagement() throws Exception {
        MvcResult created = mvc.perform(multipart("/api/admin/products")
                        .file(multiImage("created.png", "image/png"))
                        .param("name", "Multi image product")
                        .param("description", "Details")
                        .param("price", "9.99")
                        .param("stock", "2")
                        .param("brand", "Example")
                        .param("categoryId", categoryId.toString())
                        .param("imageUrls", "https://example.test/created-url.png")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.images.length()").value(2))
                .andReturn();
        long productId = ((Number) JsonPath.read(
                created.getResponse().getContentAsString(), "$.id")).longValue();

        MvcResult added = mvc.perform(multipart(
                                "/api/admin/products/" + productId + "/images")
                        .file(multiImage("first.png", "image/png"))
                        .file(multiImage("second.webp", "image/webp"))
                        .param("imageUrls", "https://example.test/third.png")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.images.length()").value(5))
                .andExpect(jsonPath("$.images[0].displayOrder").value(0))
                .andExpect(jsonPath("$.images[0].isPrimary").value(true))
                .andReturn();

        String addedBody = added.getResponse().getContentAsString();
        long secondaryImageId = ((Number) JsonPath.read(addedBody, "$.images[4].id"))
                .longValue();
        String secondaryImageUrl = JsonPath.read(addedBody, "$.images[4].url");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/admin/products/" + productId + "/images/"
                                + secondaryImageId + "/primary")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value(secondaryImageUrl))
                        .andExpect(jsonPath("$.images[4].isPrimary").value(true));

        mvc.perform(get("/api/products/" + productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images.length()").value(5))
                .andExpect(jsonPath("$.imageUrl").value(secondaryImageUrl));

        mvc.perform(delete("/api/admin/products/" + productId + "/images/"
                        + secondaryImageId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images.length()").value(4))
                .andExpect(jsonPath("$.imageUrl", startsWith("/uploads/products/")))
                .andExpect(jsonPath("$.images[0].isPrimary").value(true));
    }

    @Test
    void productImageCountCannotExceedFifteen() throws Exception {
        String body = """
                {"name":"Image limit product","price":9.99,"stock":2,"categoryId":%d}
                """.formatted(categoryId);
        MvcResult created = mvc.perform(post("/api/admin/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andReturn();
        long productId = ((Number) JsonPath.read(
                created.getResponse().getContentAsString(), "$.id")).longValue();

        String[] imageUrls = java.util.stream.IntStream.range(0, 15)
                .mapToObj(index -> "https://example.test/image-" + index + ".png")
                .toArray(String[]::new);
        mvc.perform(multipart("/api/admin/products/" + productId + "/images")
                        .param("imageUrls", imageUrls)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.images.length()").value(15));

        mvc.perform(multipart("/api/admin/products/" + productId + "/images")
                        .file(multiImage("sixteenth.png", "image/png"))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("no more than 15 images")));
    }

    @Test
    void frontendOriginCanSendCredentialedMultipartPreflight() throws Exception {
        mvc.perform(options("/api/admin/products")
                        .header("Origin", "https://shoplin.netlify.app")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Access-Control-Allow-Origin",
                                "https://shoplin.netlify.app"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Access-Control-Allow-Methods", containsString("POST")));
    }

    @Test
    void deletingProductReferencedByCartReturnsReadableConflict() throws Exception {
        Product product = new Product();
        product.setName("Cart-referenced product");
        product.setPrice(new BigDecimal("10.00"));
        product.setStock(3);
        product.setCategory(categories.findById(categoryId).orElseThrow());
        Long productId = products.save(product).getId();

        mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":1}")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk());

        mvc.perform(delete("/api/admin/products/" + productId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message",
                        containsString("referenced by existing orders or cart items")));

        assertTrue(products.existsById(productId));
    }

    private MockMultipartFile image(String filename, String contentType) {
        return new MockMultipartFile("image", filename, contentType, new byte[]{1, 2, 3});
    }

    private MockMultipartFile multiImage(String filename, String contentType) {
        return new MockMultipartFile("images", filename, contentType, new byte[]{1, 2, 3});
    }

    private String createToken(Role role) {
        AppUser user = new AppUser();
        user.setFullName(role.name() + " Test User");
        user.setEmail(role.name().toLowerCase() + "-" + UUID.randomUUID() + "@test.com");
        user.setPassword(passwordEncoder.encode("Password123"));
        user.setRole(role);
        return jwtService.generate(users.save(user));
    }
}
