package com.book.core.product.infrastructure.persistence.repository;

import com.book.core.product.application.result.ProductDetail;
import com.book.core.product.domain.Product;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ProductJpaRepository extends JpaRepository<Product, Long> {
    @Query("""
            select product
            from Product product
            join fetch product.book
            left join fetch product.inventory
            where product.id in :productIds
            """)
    List<Product> findByIdInWithBook(@Param("productIds") List<Long> productIds);

    @Query("""
            select product
            from Product product
            join fetch product.book book
            left join fetch product.inventory
            where product.id = :productId
              and product.deletedAt is null
              and book.deletedAt is null
            """)
    Optional<Product> findActiveById(@Param("productId") Long productId);

    @Query("""
            select new com.book.core.product.application.result.ProductDetail(
                product.id, product.name, product.thumbnailUrl, book.author, book.publisher, book.publishedAt,
                book.category, book.description, product.salePrice, product.discountedPrice
            )
            from Product product
            join product.book book
            where product.id = :productId
              and product.deletedAt is null
              and book.deletedAt is null
            """)
    Optional<ProductDetail> findActiveDetail(@Param("productId") Long productId);

    @Query("select product.id from Product product where product.book.id = :bookId")
    Optional<Long> findProductIdByBookId(@Param("bookId") Long bookId);

    @Query("""
            select product
            from Product product
            join fetch product.book book
            left join fetch product.inventory
            where book.id = :bookId
              and product.deletedAt is null
              and book.deletedAt is null
            """)
    Optional<Product> findActiveByBookId(@Param("bookId") Long bookId);

    @Query("""
            select product
            from Product product
            join fetch product.book book
            left join fetch product.inventory
            where book.id in :bookIds
              and product.deletedAt is null
              and book.deletedAt is null
            """)
    List<Product> findActiveByBookIdIn(@Param("bookIds") List<Long> bookIds);
}
