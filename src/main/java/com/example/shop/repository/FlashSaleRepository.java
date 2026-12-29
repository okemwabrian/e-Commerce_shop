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
              and f.endsAt >= :now
            order by f.displayOrder asc, f.endsAt asc
            """)
    List<FlashSale> findActiveForProductAt(@Param("productId") Long productId,
                                           @Param("now") LocalDateTime now);

    @Query("""
            select case when count(f) > 0 then true else false end
            from FlashSale f
            where f.productId = :productId
              and f.active = true
              and (:excludedId is null or f.id <> :excludedId)
              and (f.startsAt is null or f.startsAt <= :endsAt)
              and (:startsAt is null or f.endsAt >= :startsAt)
            """)
    boolean existsOverlappingActiveProductSale(
            @Param("productId") Long productId,
            @Param("startsAt") LocalDateTime startsAt,
            @Param("endsAt") LocalDateTime endsAt,
            @Param("excludedId") Long excludedId);

    List<FlashSale> findAllByOrderByDisplayOrderAscCreatedAtDesc();
}
