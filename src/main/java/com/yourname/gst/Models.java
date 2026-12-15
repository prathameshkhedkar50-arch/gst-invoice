package com.yourname.gst;

import jakarta.persistence.*;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.io.Serializable;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Formula;

/**
 * JPA Entities for the GST Invoice Processor.
 * All tenant entities include shop_id for multi-tenancy.
 */
public class Models {

    @Entity(name = "Shop")
    @Table(name = "shops", uniqueConstraints = @UniqueConstraint(columnNames = "code"))
    public static class Shop {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        private String code; // short unique identifier (e.g., "sharma01")
        private String name;

        @JdbcTypeCode(SqlTypes.JSON)
        private Map<String, Object> config; // JSONB column for shop configuration (includes GSTIN, address, etc.)

        private boolean active = true;

        // Getters and setters
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Map<String, Object> getConfig() { return config; }
        public void setConfig(Map<String, Object> config) { this.config = config; }

        public String getGstin() {
            if (config != null) {
                Object gstinObj = config.get("gstin");
                return gstinObj != null ? gstinObj.toString() : null;
            }
            return null;
        }

        public boolean isActive() { return active; }
        public void setActive(boolean active) { this.active = active; }
    }

    @Entity(name = "AppUser")
    @Table(name = "users", uniqueConstraints = @UniqueConstraint(columnNames = "username"))
    public static class AppUser {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        @Column(nullable = false)
        private String username;

        @Column(nullable = false)
        private String passwordHash; // BCrypt, stored as {bcrypt}...

        private String name;
        private String mobile;

        @Column(nullable = false)
        private String role; // ADMIN or SHOP

        private boolean active = true;

        // Set for SHOP accounts; null for ADMIN accounts
        @ManyToOne
        @JoinColumn(name = "shop_id")
        private Shop shop;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPasswordHash() { return passwordHash; }
        public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getMobile() { return mobile; }
        public void setMobile(String mobile) { this.mobile = mobile; }
        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
        public boolean isActive() { return active; }
        public void setActive(boolean active) { this.active = active; }
        public Shop getShop() { return shop; }
        public void setShop(Shop shop) { this.shop = shop; }
    }

    @Entity(name = "Product")
    @Table(name = "products")
    public static class Product {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        private String name;
        private String description;
        private BigDecimal price;
        private String hsnCode;
        private String unit;
        private BigDecimal gstRate = new BigDecimal("18"); // default 18%

        @JdbcTypeCode(SqlTypes.JSON)
        private Map<String, Object> customFields; // JSONB column for custom fields

        @ManyToOne
        @JoinColumn(name = "shop_id", nullable = false)
        private Shop shop;

        private boolean active = true;

        // Getters and setters
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal price) { this.price = price; }
        public String getHsnCode() { return hsnCode; }
        public void setHsnCode(String hsnCode) { this.hsnCode = hsnCode; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }

        public BigDecimal getGstRate() {
            return gstRate;
        }

        public void setGstRate(BigDecimal gstRate) {
            this.gstRate = gstRate;
        }

        public Map<String, Object> getCustomFields() { return customFields; }
        public void setCustomFields(Map<String, Object> customFields) { this.customFields = customFields; }
        public Shop getShop() { return shop; }
        public void setShop(Shop shop) { this.shop = shop; }
        public boolean isActive() { return active; }
        public void setActive(boolean active) { this.active = active; }
    }

    @Entity(name = "Invoice")
    @Table(name = "invoices")
    public static class Invoice {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        private String invoiceNumber;
        private LocalDateTime invoiceDate;
        private LocalDateTime dueDate;
        private String customerName;
        private String customerGstin;
        private String customerAddress;
        private String customerStateCode;

        @JdbcTypeCode(SqlTypes.JSON)
        private Map<String, Object> customFields; // JSONB column for custom fields

        @ManyToOne
        @JoinColumn(name = "shop_id", nullable = false)
        private Shop shop;
        private BigDecimal taxableAmount = BigDecimal.ZERO;
        private BigDecimal cgstAmount = BigDecimal.ZERO;
        private BigDecimal sgstAmount = BigDecimal.ZERO;
        private BigDecimal igstAmount = BigDecimal.ZERO;
        private BigDecimal roundOffAmount = BigDecimal.ZERO;
        private BigDecimal totalAmount = BigDecimal.ZERO;
        private String type; // SALE
        private String status; // DRAFT|CONFIRMED
        private String source; // MANUAL
        private LocalDateTime createdAt;

        // Getters and setters
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getInvoiceNumber() { return invoiceNumber; }
        public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
        public LocalDateTime getInvoiceDate() { return invoiceDate; }
        public void setInvoiceDate(LocalDateTime invoiceDate) { this.invoiceDate = invoiceDate; }
        public LocalDateTime getDueDate() { return dueDate; }
        public void setDueDate(LocalDateTime dueDate) { this.dueDate = dueDate; }
        public String getCustomerName() { return customerName; }
        public void setCustomerName(String customerName) { this.customerName = customerName; }
        public String getCustomerGstin() { return customerGstin; }
        /**
         * For PURCHASE invoices, this field holds the supplier's GSTIN.
         * For SALE invoices, this field holds the customer's GSTIN.
         */
        public void setCustomerGstin(String customerGstin) { this.customerGstin = customerGstin; }
        public String getCustomerAddress() { return customerAddress; }
        public void setCustomerAddress(String customerAddress) { this.customerAddress = customerAddress; }
        public String getCustomerStateCode() { return customerStateCode; }
        public void setCustomerStateCode(String customerStateCode) { this.customerStateCode = customerStateCode; }
        public Map<String, Object> getCustomFields() { return customFields; }
        public void setCustomFields(Map<String, Object> customFields) { this.customFields = customFields; }
        public Shop getShop() { return shop; }
        public void setShop(Shop shop) { this.shop = shop; }

        public BigDecimal getTaxableAmount() {
            return taxableAmount;
        }

        public void setTaxableAmount(BigDecimal taxableAmount) {
            this.taxableAmount = taxableAmount;
        }

        public BigDecimal getCgstAmount() {
            return cgstAmount;
        }

        public void setCgstAmount(BigDecimal cgstAmount) {
            this.cgstAmount = cgstAmount;
        }

        public BigDecimal getSgstAmount() {
            return sgstAmount;
        }

        public void setSgstAmount(BigDecimal sgstAmount) {
            this.sgstAmount = sgstAmount;
        }

        public BigDecimal getIgstAmount() {
            return igstAmount;
        }

        public void setIgstAmount(BigDecimal igstAmount) {
            this.igstAmount = igstAmount;
        }

        public BigDecimal getRoundOffAmount() {
            return roundOffAmount;
        }

        public void setRoundOffAmount(BigDecimal roundOffAmount) {
            this.roundOffAmount = roundOffAmount;
        }

        public BigDecimal getTotalAmount() {
            return totalAmount;
        }

        public void setTotalAmount(BigDecimal totalAmount) {
            this.totalAmount = totalAmount;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }


        public LocalDateTime getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(LocalDateTime createdAt) {
            this.createdAt = createdAt;
        }
    }

    @Entity(name = "InvoiceItem")
    @Table(name = "invoice_items")
    public static class InvoiceItem {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        private String description;
        private String hsnCode;
        private BigDecimal quantity;
        private BigDecimal rate;
        private BigDecimal amount;
        private BigDecimal gstRate;
        private BigDecimal cgstAmount;
        private BigDecimal sgstAmount;
        private BigDecimal igstAmount;
        private BigDecimal discountPercent = BigDecimal.ZERO; // optional line discount percent

        @ManyToOne
        @JoinColumn(name = "invoice_id", nullable = false)
        private Invoice invoice;

        @ManyToOne
        @JoinColumn(name = "product_id")
        private Product product;

        // Getters and setters
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getHsnCode() { return hsnCode; }
        public void setHsnCode(String hsnCode) { this.hsnCode = hsnCode; }
        public BigDecimal getQuantity() { return quantity; }
        public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public BigDecimal getGstRate() { return gstRate; }
        public void setGstRate(BigDecimal gstRate) { this.gstRate = gstRate; }
        public BigDecimal getCgstAmount() { return cgstAmount; }
        public void setCgstAmount(BigDecimal cgstAmount) { this.cgstAmount = cgstAmount; }
        public BigDecimal getSgstAmount() { return sgstAmount; }
        public void setSgstAmount(BigDecimal sgstAmount) { this.sgstAmount = sgstAmount; }
        public BigDecimal getIgstAmount() { return igstAmount; }
        public void setIgstAmount(BigDecimal igstAmount) { this.igstAmount = igstAmount; }
        public BigDecimal getDiscountPercent() {
            return discountPercent;
        }

        public void setDiscountPercent(BigDecimal discountPercent) {
            this.discountPercent = discountPercent;
        }

        public Invoice getInvoice() { return invoice; }
        public void setInvoice(Invoice invoice) { this.invoice = invoice; }
        public Product getProduct() { return product; }
        public void setProduct(Product product) { this.product = product; }
    }

    @Entity(name = "InvoiceSeq")
    @Table(name = "invoice_seq", uniqueConstraints = @UniqueConstraint(columnNames = {"shop_id", "financial_year"}))
    public static class InvoiceSeq {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;

        private String prefix;
        private Long currentValue;
        @Column(name = "financial_year")
        private String financialYear;

        @ManyToOne
        @JoinColumn(name = "shop_id", nullable = false)
        private Shop shop;

        // Getters and setters
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getPrefix() { return prefix; }
        public void setPrefix(String prefix) { this.prefix = prefix; }
        public Long getCurrentValue() { return currentValue; }
        public void setCurrentValue(Long currentValue) { this.currentValue = currentValue; }
        public String getFinancialYear() { return financialYear; }
        public void setFinancialYear(String financialYear) { this.financialYear = financialYear; }
        public Shop getShop() { return shop; }
        public void setShop(Shop shop) { this.shop = shop; }
    }

}