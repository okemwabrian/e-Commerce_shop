package com.example.shop;

import com.example.shop.model.AppUser;
import com.example.shop.model.Category;
import com.example.shop.model.Product;
import com.example.shop.model.Role;
import com.example.shop.repository.AppUserRepository;
import com.example.shop.repository.CategoryRepository;
import com.example.shop.repository.FlashSaleRepository;
import com.example.shop.repository.ProductRepository;
import com.example.shop.security.JwtService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FlashSaleIntegrationTest {

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void overrideUploadDir(DynamicPropertyRegistry registry) {
        registry.add("app.upload.dir", () -> tempUploadDir.toString());
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private FlashSaleRepository flashSales;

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

    @BeforeEach
    void setUp() {
        flashSales.deleteAll();
        adminToken = createToken(Role.ADMIN);
        customerToken = createToken(Role.CUSTOMER);
    }

    private String createToken(Role role) {
        AppUser user = new AppUser();
        user.setFullName(role.name() + " User");
        user.setEmail(role.name().toLowerCase() + "-" + UUID.randomUUID() + "@test.com");
        user.setPassword(passwordEncoder.encode("Password123"));
        user.setRole(role);
        user = users.save(user);
        return jwtService.generate(user);
    }

    @Test
    void adminCrudAndPublicActiveAndStaticImageServingWork() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        String startsAt = now.minusHours(1).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String endsAt = now.plusHours(5).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

        MockMultipartFile image = new MockMultipartFile(
                "image", "banner.png", "image/png", new byte[]{1, 2, 3, 4});

        MvcResult createResult = mvc.perform(multipart("/api/admin/flash-sales")
                        .file(image)
                        .param("title", "Midnight Phone Deal")
                        .param("description", "Limited stock")
                        .param("originalPrice", "20000")
                        .param("salePrice", "15000")
                        .param("badgeText", "FLASH SALE")
                        .param("highlightStyle", "BLINK_RED")
                        .param("startsAt", startsAt)
                        .param("endsAt", endsAt)
                        .param("displayOrder", "1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Midnight Phone Deal"))
                .andExpect(jsonPath("$.discountPercent").value(25))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.imageUrl", startsWith("/uploads/flash-sales/")))
                .andReturn();

        String body = createResult.getResponse().getContentAsString();
        Number idNum = JsonPath.read(body, "$.id");
        long id = idNum.longValue();
        String imageUrl = JsonPath.read(body, "$.imageUrl");
        String filename = imageUrl.substring("/uploads/flash-sales/".length());
        Path storedFile = tempUploadDir.resolve("flash-sales").resolve(filename);
        assertTrue(Files.exists(storedFile));

        // Public can fetch active flash sales and static image without auth
        mvc.perform(get("/api/flash-sales/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(id));

        mvc.perform(get("/api/flash-sales/active")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(id));

        mvc.perform(get(imageUrl))
                .andExpect(status().isOk());

        mvc.perform(get(imageUrl)
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk());

        // Customer cannot access admin endpoints
        mvc.perform(get("/api/admin/flash-sales")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // Toggle off -> disappears from public active, stays in admin list
        mvc.perform(patch("/api/admin/flash-sales/" + id + "/toggle")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/flash-sales/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mvc.perform(get("/api/admin/flash-sales")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        // Update and replace image
        MockMultipartFile newImage = new MockMultipartFile(
                "image", "banner2.webp", "image/webp", new byte[]{5, 6, 7, 8});

        MvcResult updateResult = mvc.perform(multipart(HttpMethod.PUT, "/api/admin/flash-sales/" + id)
                        .file(newImage)
                        .param("title", "Updated Deal")
                        .param("originalPrice", "20000")
                        .param("salePrice", "10000")
                        .param("startsAt", startsAt)
                        .param("endsAt", endsAt)
                        .param("active", "true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated Deal"))
                .andExpect(jsonPath("$.discountPercent").value(50))
                .andReturn();

        String newImageUrl = JsonPath.read(updateResult.getResponse().getContentAsString(), "$.imageUrl");
        String newFilename = newImageUrl.substring("/uploads/flash-sales/".length());
        Path newStoredFile = tempUploadDir.resolve("flash-sales").resolve(newFilename);
        assertFalse(Files.exists(storedFile));
        assertTrue(Files.exists(newStoredFile));

        // Delete removes record and local image file
        mvc.perform(delete("/api/admin/flash-sales/" + id)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNoContent());

        assertFalse(Files.exists(newStoredFile));
    }

    @Test
    void activeEndpointReturnsTwoActiveRecordsIncludingNullStartsAt() throws Exception {
        LocalDateTime now = LocalDateTime.now();

        mvc.perform(multipart("/api/admin/flash-sales")
                        .param("title", "Deal One")
                        .param("originalPrice", "5000")
                        .param("salePrice", "3500")
                        .param("startsAt", now.minusHours(2).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("endsAt", now.plusHours(4).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("displayOrder", "1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated());

        mvc.perform(multipart("/api/admin/flash-sales")
                        .param("title", "Deal Two (Null StartsAt)")
                        .param("originalPrice", "8000")
                        .param("salePrice", "6000")
                        .param("endsAt", now.plusHours(6).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("displayOrder", "2")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated());

        // Expired deal should not be returned
        mvc.perform(multipart("/api/admin/flash-sales")
                        .param("title", "Expired Deal")
                        .param("originalPrice", "4000")
                        .param("salePrice", "2000")
                        .param("startsAt", now.minusHours(5).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("endsAt", now.minusHours(1).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("displayOrder", "0")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/flash-sales/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].title").value("Deal One"))
                .andExpect(jsonPath("$[1].title").value("Deal Two (Null StartsAt)"));
    }

    @Test
    void rejectsInvalidImageMimeType() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        MockMultipartFile badFile = new MockMultipartFile(
                "image", "notes.txt", "text/plain", "hello".getBytes());

        mvc.perform(multipart("/api/admin/flash-sales")
                        .file(badFile)
                        .param("title", "Bad Upload")
                        .param("originalPrice", "1000")
                        .param("salePrice", "500")
                        .param("startsAt", now.minusHours(1).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("endsAt", now.plusHours(1).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void linkedProductDefaultsAreUsedAndSalePriceFlowsThroughCartAndCheckout()
            throws Exception {
        Category category = new Category();
        category.setName("Flash sale products");
        category.setSlug("flash-sale-" + UUID.randomUUID());
        category = categories.save(category);

        Product product = new Product();
        product.setName("Linked product");
        product.setDescription("Linked description");
        product.setPrice(new BigDecimal("120.00"));
        product.setStock(4);
        product.setImageUrl("https://example.test/product.png");
        product.setCategory(category);
        product = products.save(product);

        LocalDateTime now = LocalDateTime.now();
        String startsAt = now.minusMinutes(1).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        String endsAt = now.plusHours(2).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

        MvcResult createResult = mvc.perform(multipart("/api/admin/flash-sales")
                        .param("productId", product.getId().toString())
                        .param("salePrice", "65.00")
                        .param("discountPercent", "12")
                        .param("startsAt", startsAt)
                        .param("endsAt", endsAt)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Linked product"))
                .andExpect(jsonPath("$.description").value("Linked description"))
                .andExpect(jsonPath("$.originalPrice").value(120.0))
                .andExpect(jsonPath("$.discountPercent").value(46))
                .andExpect(jsonPath("$.imageUrl").value("https://example.test/product.png"))
                .andExpect(jsonPath("$.targetUrl").value("/products/" + product.getId()))
                .andReturn();
        Number saleIdNumber = JsonPath.read(
                createResult.getResponse().getContentAsString(), "$.id");
        long saleId = saleIdNumber.longValue();

        mvc.perform(get("/api/products/" + product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salePrice").value(65.0))
                .andExpect(jsonPath("$.originalPrice").value(120.0))
                .andExpect(jsonPath("$.discountPercent").value(46))
                .andExpect(jsonPath("$.flashSaleEndsAt").isNotEmpty());

        mvc.perform(get("/api/products").param("q", "Linked product"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].salePrice").value(65.0))
                .andExpect(jsonPath("$.content[0].discountPercent").value(46));

        mvc.perform(post("/api/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":1}")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unitPrice").value(65.0))
                .andExpect(jsonPath("$.subtotal").value(65.0));

        String checkout = """
                {"shippingName":"Test","shippingPhone":"0712345678",
                "shippingAddress":"Street 1","shippingCity":"Nairobi",
                "paymentMethod":"CASH_ON_DELIVERY"}
                """;
        mvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(checkout)
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotal").value(65.0))
                .andExpect(jsonPath("$.items[0].unitPrice").value(65.0));

        mvc.perform(multipart("/api/admin/flash-sales")
                        .param("productId", product.getId().toString())
                        .param("salePrice", "70.00")
                        .param("endsAt", endsAt)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message",
                        containsString("already overlaps")));

        mvc.perform(multipart(HttpMethod.PUT, "/api/admin/flash-sales/" + saleId)
                        .param("productId", product.getId().toString())
                        .param("salePrice", "60.00")
                        .param("endsAt", endsAt)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discountPercent").value(50));
    }

    @Test
    void unboundedFlashSaleDatesWorkForCreateUpdateAndOverlapChecks() throws Exception {
        Category category = new Category();
        category.setName("Unbounded flash sale products");
        category.setSlug("unbounded-flash-sale-" + UUID.randomUUID());
        category = categories.save(category);

        Product product = new Product();
        product.setName("Unbounded product");
        product.setPrice(new BigDecimal("100.00"));
        product.setStock(2);
        product.setCategory(category);
        product = products.save(product);

        MvcResult create = mvc.perform(multipart("/api/admin/flash-sales")
                        .param("productId", product.getId().toString())
                        .param("salePrice", "80.00")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.startsAt").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.endsAt").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();
        long saleId = ((Number) JsonPath.read(
                create.getResponse().getContentAsString(), "$.id")).longValue();

        mvc.perform(multipart(HttpMethod.PUT, "/api/admin/flash-sales/" + saleId)
                        .param("productId", product.getId().toString())
                        .param("salePrice", "75.00")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.endsAt").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(get("/api/flash-sales/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/products/" + product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salePrice").value(75.0));

        LocalDateTime now = LocalDateTime.now();
        mvc.perform(multipart("/api/admin/flash-sales")
                        .param("productId", product.getId().toString())
                        .param("salePrice", "70.00")
                        .param("startsAt", now.minusHours(1)
                                .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .param("endsAt", now.plusHours(1)
                                .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("already overlaps")));
    }
}
