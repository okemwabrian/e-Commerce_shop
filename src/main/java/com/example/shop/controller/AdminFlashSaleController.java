package com.example.shop.controller;

import com.example.shop.dto.FlashSaleDtos.FlashSaleRequest;
import com.example.shop.dto.FlashSaleDtos.FlashSaleResponse;
import com.example.shop.service.FlashSaleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/admin/flash-sales")
@RequiredArgsConstructor
@Tag(name = "Admin Flash Sales", description = "Admin endpoints for managing flash sales")
public class AdminFlashSaleController {
    private final FlashSaleService flashSaleService;

    @GetMapping
    @Operation(summary = "List all flash sales (active, scheduled, expired, inactive)")
    public List<FlashSaleResponse> listAll() {
        return flashSaleService.listAll();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a flash sale with optional image upload")
    public FlashSaleResponse create(
            @Valid @ModelAttribute FlashSaleRequest request,
            @RequestPart(value = "image", required = false) MultipartFile image) {
        return flashSaleService.create(request, image);
    }

    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Update a flash sale and optionally replace its image")
    public FlashSaleResponse update(
            @PathVariable Long id,
            @Valid @ModelAttribute FlashSaleRequest request,
            @RequestPart(value = "image", required = false) MultipartFile image) {
        return flashSaleService.update(id, request, image);
    }

    @PatchMapping("/{id}/toggle")
    @Operation(summary = "Toggle a flash sale active status")
    public FlashSaleResponse toggle(@PathVariable Long id) {
        return flashSaleService.toggle(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a flash sale and remove its local image if present")
    public void delete(@PathVariable Long id) {
        flashSaleService.delete(id);
    }
}
