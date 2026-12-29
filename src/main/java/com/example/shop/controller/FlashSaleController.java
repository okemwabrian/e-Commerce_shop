package com.example.shop.controller;

import com.example.shop.dto.FlashSaleDtos.FlashSaleResponse;
import com.example.shop.service.FlashSaleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/flash-sales")
@RequiredArgsConstructor
@Tag(name = "Flash Sales", description = "Public flash sale endpoints")
public class FlashSaleController {
    private final FlashSaleService flashSaleService;

    @GetMapping("/active")
    @Operation(summary = "List currently active flash sales")
    public List<FlashSaleResponse> listActive() {
        return flashSaleService.listActive();
    }
}
