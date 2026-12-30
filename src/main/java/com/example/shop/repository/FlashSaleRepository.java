package com.example.shop.repository;

import com.example.shop.model.FlashSale;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface FlashSaleRepository extends JpaRepository<FlashSale, Long> {

    @Query("""
            select f from FlashSale f
            where f.active = true
              and (f.startsAt is null or f.startsAt <= :now)
              and (f.endsAt is null or f.endsAt >= :now)
            order by f.displayOrder asc, f.endsAt asc
            """)
    List<FlashSale> findActiveAt(@Param("now") LocalDateTime now);

    @Query("""
            select f from FlashSale f
            where f.productId = :productId
              and f.active = true
              and (f.startsAt is null or f.startsAt <= :now)
              and (f.endsAt is null or f.endsAt >= :now)
            order by f.displayOrder asc, f.endsAt asc
            """)
    List<FlashSale> findActiveForProductAt(@Param("productId") Long productId,
                                           @Param("now") LocalDateTime now);

    List<FlashSale> findByProductIdAndActiveTrue(Long productId);

    List<FlashSale> findAllByOrderByDisplayOrderAscCreatedAtDesc();
}
