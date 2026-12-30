package com.example.shop.repository;

import com.example.shop.model.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductRepository
        extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    List<Product> findTop8ByActiveTrueAndNameContainingIgnoreCase(String name);

    @Query("select p from Product p left join fetch p.category")
    List<Product> findAllForAdmin();

    @Query("select distinct p from Product p left join fetch p.images")
    List<Product> findAllWithImages();

    @Query("select p from Product p left join fetch p.category where p.id = :id")
    Optional<Product> findForAdminById(@Param("id") Long id);

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);
}
