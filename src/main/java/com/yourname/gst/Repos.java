package com.yourname.gst;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data Repository interfaces for all entities.
 * Every query on tenant data filters by shop_id for multi-tenancy.
 * These are package-private so they can be in the same file but still be detectable by Spring Data JPA.
 */
interface UserRepository extends JpaRepository<Models.AppUser, Long> {
    Optional<Models.AppUser> findByUsername(String username);
    Optional<Models.AppUser> findByShop(Models.Shop shop);
}


interface InvoiceItemRepository extends JpaRepository<Models.InvoiceItem, Long> {
    List<Models.InvoiceItem> findByInvoice(Models.Invoice invoice);
    void deleteByInvoice(Models.Invoice invoice);
}

interface InvoiceRepository extends JpaRepository<Models.Invoice, Long> {
    List<Models.Invoice> findByShop(Models.Shop shop);
    List<Models.Invoice> findByShopAndInvoiceNumber(Models.Shop shop, String invoiceNumber);
    List<Models.Invoice> findByShopAndInvoiceDateBetween(Models.Shop shop, java.time.LocalDateTime start, java.time.LocalDateTime end);
    List<Models.Invoice> findByShopAndInvoiceDateAfter(Models.Shop shop, java.time.LocalDateTime startDate);
    List<Models.Invoice> findByShopAndInvoiceDateBefore(Models.Shop shop, java.time.LocalDateTime endDate);
    List<Models.Invoice> findByShopAndTypeAndStatusAndSource(Models.Shop shop, String type, String status, String source);
    List<Models.Invoice> findByShopAndInvoiceDateBetweenAndTypeAndStatusAndSource(Models.Shop shop, java.time.LocalDateTime start, java.time.LocalDateTime end, String type, String status, String source);
    List<Models.Invoice> findByShopAndInvoiceDateAfterAndTypeAndStatusAndSource(Models.Shop shop, java.time.LocalDateTime startDate, String type, String status, String source);
    List<Models.Invoice> findByShopAndInvoiceDateBeforeAndTypeAndStatusAndSource(Models.Shop shop, java.time.LocalDateTime endDate, String type, String status, String source);
    List<Models.Invoice> findByShopAndTypeAndSource(Models.Shop shop, String type, String source);
    List<Models.Invoice> findByShopAndInvoiceDateBetweenAndTypeAndSource(Models.Shop shop, java.time.LocalDateTime start, java.time.LocalDateTime end, String type, String source);
    List<Models.Invoice> findByShopAndInvoiceDateAfterAndTypeAndSource(Models.Shop shop, java.time.LocalDateTime startDate, String type, String source);
    List<Models.Invoice> findByShopAndInvoiceDateBeforeAndTypeAndSource(Models.Shop shop, java.time.LocalDateTime endDate, String type, String source);
    // Custom methods for multi-tenancy and specific lookups
    Optional<Models.Invoice> findByIdAndShop(Long id, Models.Shop shop);
    List<Models.Invoice> findByShopAndCustomerGstinAndInvoiceNumberAndType(Models.Shop shop, String customerGstin, String invoiceNumber, String type);
}

interface InvoiceSeqRepository extends JpaRepository<Models.InvoiceSeq, Long> {
    Optional<Models.InvoiceSeq> findByShop(Models.Shop shop);
    Optional<Models.InvoiceSeq> findByShop_Id(Long shopId);
    @Query(value = "select * from invoice_seq where shop_id = ?1 for update", nativeQuery = true)
    Optional<Models.InvoiceSeq> findByShopIdWithLock(Long shopId);
    Optional<Models.InvoiceSeq> findByShopAndFinancialYear(Models.Shop shop, String financialYear);
    @Query(value = "select * from invoice_seq where shop_id = ?1 and financial_year = ?2 for update", nativeQuery = true)
    Optional<Models.InvoiceSeq> findByShopIdAndFinancialYearWithLock(Long shopId, String financialYear);
}

interface ProductRepository extends JpaRepository<Models.Product, Long> {
    List<Models.Product> findByShop(Models.Shop shop);
    List<Models.Product> findByShopAndActiveTrue(Models.Shop shop);
    Optional<Models.Product> findByShopAndHsnCode(Models.Shop shop, String hsnCode);
    @Query("SELECT p FROM Product p WHERE p.shop = :shop AND (LOWER(p.name) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(p.description) LIKE LOWER(CONCAT('%', :search, '%')))")
    List<Models.Product> searchByShopAndTerm(@Param("shop") Models.Shop shop, @Param("search") String search);
}


interface ShopRepository extends JpaRepository<Models.Shop, Long> {
    List<Models.Shop> findByActive(boolean active);
    Optional<Models.Shop> findByCode(String code);
}
