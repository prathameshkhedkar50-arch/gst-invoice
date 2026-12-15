package com.yourname.gst;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
// Repositories are accessed via Repos class

/**
 * Service for GST processing logic.
 * Implements methods from section 8 of plan.md.
 */
@Service
public class GstService {

    private static final Pattern GSTIN_PATTERN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoiceItemRepository invoiceItemRepository;

    @Autowired
    private InvoiceSeqRepository invoiceSeqRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // Helper to get config value as String from typed Map config
    private String getConfigValue(Map<String, Object> config, String key) {
        if (config == null) return null;
        Object val = config.get(key);
        return val != null ? val.toString() : null;
    }

    /**
     * Calculate GST amounts for an invoice item.
     * Rounds each item's taxable, CGST, SGST, IGST to 2dp (HALF_UP) before summing.
     * If customerStateCode is missing, derive it from the first 2 chars of customerGstin before falling back to IGST.
     * @param item The invoice item to calculate GST for
     */
    public void calculateGst(Models.InvoiceItem item) {
        // 1. Calculate base amount = quantity * rate
        BigDecimal baseAmount = item.getQuantity().multiply(item.getRate());
        // 2. Calculate discount amount
        BigDecimal discountAmount = baseAmount.multiply(item.getDiscountPercent().divide(new BigDecimal("100")));
        // 3. Taxable amount = base amount - discount amount, rounded to 2dp
        BigDecimal taxableAmount = baseAmount.subtract(discountAmount).setScale(2, RoundingMode.HALF_UP);
        item.setAmount(taxableAmount);

        // 4. Determine if intra-state or inter-state
        // Get shop state code from shop config
        String shopStateCode = "";
        if (item.getInvoice() != null && item.getInvoice().getShop() != null &&
            item.getInvoice().getShop().getConfig() != null) {
            shopStateCode = getConfigValue(item.getInvoice().getShop().getConfig(), "stateCode");
            if (shopStateCode == null) shopStateCode = "";
        }

        // Get customer state code from invoice
        String customerStateCode = item.getInvoice() != null ? item.getInvoice().getCustomerStateCode() : "";

        // If customerStateCode is missing, derive from first 2 chars of customerGstin
        if ((customerStateCode == null || customerStateCode.isBlank()) && item.getInvoice() != null) {
            String customerGstin = item.getInvoice().getCustomerGstin();
            if (customerGstin != null && customerGstin.length() >= 2) {
                customerStateCode = customerGstin.substring(0, 2);
            }
        }
        if (customerStateCode == null) customerStateCode = "";

        // Determine if intra-state (same state) or inter-state (different state)
        boolean isIntraState = shopStateCode.equalsIgnoreCase(customerStateCode) && !shopStateCode.isEmpty();

        // 5. Calculate GST based on state, rounded to 2dp
        BigDecimal gstRateDecimal = item.getGstRate().divide(new BigDecimal("100")); // Convert percentage to decimal
        BigDecimal gstAmount = taxableAmount.multiply(gstRateDecimal).setScale(2, RoundingMode.HALF_UP); // Total GST amount

        if (isIntraState) {
            // Same state: CGST + SGST
            // cgst = round(gst/2), sgst = gst - cgst so CGST+SGST equals total GST exactly
            BigDecimal halfGst = gstAmount.divide(new BigDecimal("2"), RoundingMode.HALF_UP);
            item.setCgstAmount(halfGst);
            item.setSgstAmount(gstAmount.subtract(halfGst));
            item.setIgstAmount(BigDecimal.ZERO);
        } else {
            // Different state: IGST
            item.setCgstAmount(BigDecimal.ZERO);
            item.setSgstAmount(BigDecimal.ZERO);
            item.setIgstAmount(gstAmount);
        }
    }

    /**
     * Generate next invoice number for a shop using invoice date for FY.
     * Uses native INSERT ... ON CONFLICT DO NOTHING to avoid race conditions.
     * @param shop The shop to generate invoice number for
     * @param invoiceDate The invoice date to determine FY
     * @return Generated invoice number
     */
    @Transactional
    public String generateInvoiceNumber(Models.Shop shop, LocalDateTime invoiceDate) {
        // 1. Get invoice prefix from shop config, default to "INV"
        String prefix = "INV";
        String configPrefix = getConfigValue(shop.getConfig(), "invoicePrefix");
        if (configPrefix != null) {
            prefix = configPrefix;
        }

        // 2. Determine financial year (FY) based on shop's financialYearStart (default April) and invoice date
        String fyStartMonthStr = "04"; // default to April
        String configFyStart = getConfigValue(shop.getConfig(), "financialYearStart");
        if (configFyStart != null) {
            fyStartMonthStr = configFyStart;
        }
        int fyStartMonth = Integer.parseInt(fyStartMonthStr);
        int year = invoiceDate.getYear();
        int month = invoiceDate.getMonthValue();
        String fy;
        if (month >= fyStartMonth) {
            // Financial year has started
            fy = year + "-" + String.valueOf(year + 1).substring(2);
        } else {
            // Financial year is from previous year
            fy = (year - 1) + "-" + String.valueOf(year).substring(2);
        }

        Long shopId = shop.getId();

        // 3. Use native INSERT ... ON CONFLICT DO NOTHING to create sequence row if not exists
        String insertSql = "INSERT INTO invoice_seq (shop_id, financial_year, prefix, current_value) VALUES (?, ?, ?, 0) ON CONFLICT (shop_id, financial_year) DO NOTHING";
        jdbcTemplate.update(insertSql, shopId, fy, prefix);

        // 4. Select the row FOR UPDATE to lock it and increment
        String selectSql = "SELECT current_value FROM invoice_seq WHERE shop_id = ? AND financial_year = ? FOR UPDATE";
        Long currentValue = jdbcTemplate.queryForObject(selectSql, Long.class, shopId, fy);

        if (currentValue == null) {
            throw new RuntimeException("Failed to lock invoice sequence after upsert");
        }

        // 5. Increment current value
        Long newValue = currentValue + 1;

        // 6. Update the sequence
        String updateSql = "UPDATE invoice_seq SET current_value = ? WHERE shop_id = ? AND financial_year = ?";
        jdbcTemplate.update(updateSql, newValue, shopId, fy);

        // 7. Format invoice number: PREFIX/FY/XXXXXX (padded to 4 digits as per example)
        String paddedValue = String.format("%04d", newValue);
        return prefix + "/" + fy + "/" + paddedValue;
    }

    /**
     * Create an invoice (sales bill) with full validation.
     * Returns 400 with JSON {"error":"..."} on validation failure.
     * @param shop The shop creating the invoice
     * @param billData Data from the bill request
     * @return Created invoice
     */
    @Transactional
    public Models.Invoice createInvoice(Models.Shop shop, java.util.Map<String, Object> billData) {
        // 1. Validate input
        validateBillInput(billData);

        // 2. Create Invoice entity
        Models.Invoice invoice = new Models.Invoice();
        invoice.setShop(shop);
        invoice.setType("SALE");
        invoice.setStatus("CONFIRMED");
        invoice.setSource("MANUAL");

        // 3. Set invoice number using invoice date for FY
        LocalDateTime invoiceDateTime;
        Object invoiceDateObj = billData.get("invoiceDate");
        if (invoiceDateObj != null) {
            try {
                invoiceDateTime = java.time.LocalDate.parse(invoiceDateObj.toString()).atStartOfDay();
            } catch (Exception e) {
                invoiceDateTime = LocalDateTime.now();
            }
        } else {
            invoiceDateTime = LocalDateTime.now();
        }
        String invoiceNumber = generateInvoiceNumber(shop, invoiceDateTime);
        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setInvoiceDate(invoiceDateTime);
        
        // Set due date to 30 days from invoice date (or configurable)
        invoice.setDueDate(invoiceDateTime.plusDays(30));
        invoice.setCreatedAt(LocalDateTime.now());

        // 4. Set customer details from billData
        invoice.setCustomerName((String) billData.get("customerName"));
        invoice.setCustomerGstin((String) billData.get("customerGstin"));
        invoice.setCustomerAddress((String) billData.get("customerAddress"));
        // Set customer state code (required for GST calculation)
        String customerStateCode = (String) billData.get("customerStateCode");
        invoice.setCustomerStateCode(customerStateCode);

        // Set custom fields from billData
        Object customObj = billData.get("custom");
        if (customObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> customMap = (Map<String, Object>) customObj;
            invoice.setCustomFields(customMap);
        }

        // 5. Save invoice to get ID
        invoice = invoiceRepository.save(invoice);

        // 6. Create InvoiceItem entities from line items in billData
        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> lineItems = (List<java.util.Map<String, Object>>) billData.get("lineItems");
        for (java.util.Map<String, Object> itemData : lineItems) {
            Models.InvoiceItem item = new Models.InvoiceItem();
            item.setDescription((String) itemData.get("description"));
            item.setHsnCode((String) itemData.get("hsnCode"));
            item.setQuantity(new BigDecimal(itemData.get("quantity").toString()));
            item.setRate(new BigDecimal(itemData.get("rate").toString()));
            // Set discount percent (default 0)
            Object discountObj = itemData.get("discountPercent");
            item.setDiscountPercent(discountObj != null ? new BigDecimal(discountObj.toString()) : BigDecimal.ZERO);
            
            // Link to Product if productId provided and belongs to current shop
            Object productIdObj = itemData.get("productId");
            if (productIdObj != null) {
                Long productId = Long.valueOf(productIdObj.toString());
                productRepository.findById(productId)
                    .filter(p -> p.getShop().getId().equals(shop.getId()))
                    .ifPresent(item::setProduct);
            }
            
            // Set gstRate from product (if linked) or from item data or default from shop config
            Object gstRateObj = itemData.get("gstRate");
            if (gstRateObj != null) {
                item.setGstRate(new BigDecimal(gstRateObj.toString()));
            } else if (item.getProduct() != null && item.getProduct().getGstRate() != null) {
                item.setGstRate(item.getProduct().getGstRate());
            } else {
                // Default gst rate from shop config (null-safe)
                BigDecimal defaultGstRate = new BigDecimal("18");
                String configDefaultGst = getConfigValue(shop.getConfig(), "defaultGstRate");
                if (configDefaultGst != null) {
                    defaultGstRate = new BigDecimal(configDefaultGst);
                }
                item.setGstRate(defaultGstRate);
            }
            item.setInvoice(invoice);

            // 7. Calculate GST for each item (rounds to 2dp internally)
            calculateGst(item);

            // 8. Save invoice item
            invoiceItemRepository.save(item);
        }

        // 9. Recalculate invoice totals (items already have rounded amounts)
        List<Models.InvoiceItem> items = invoiceItemRepository.findByInvoice(invoice);
        BigDecimal taxableAmount = BigDecimal.ZERO;
        BigDecimal cgstAmount = BigDecimal.ZERO;
        BigDecimal sgstAmount = BigDecimal.ZERO;
        BigDecimal igstAmount = BigDecimal.ZERO;

        for (Models.InvoiceItem item : items) {
            taxableAmount = taxableAmount.add(item.getAmount());
            cgstAmount = cgstAmount.add(item.getCgstAmount());
            sgstAmount = sgstAmount.add(item.getSgstAmount());
            igstAmount = igstAmount.add(item.getIgstAmount());
        }

        invoice.setTaxableAmount(taxableAmount);
        invoice.setCgstAmount(cgstAmount);
        invoice.setSgstAmount(sgstAmount);
        invoice.setIgstAmount(igstAmount);

        // 10. Calculate round off amount (round to nearest rupee)
        BigDecimal unroundedTotal = taxableAmount.add(cgstAmount).add(sgstAmount).add(igstAmount);
        BigDecimal roundedTotal = unroundedTotal.setScale(0, RoundingMode.HALF_UP);
        BigDecimal roundOffAmount = roundedTotal.subtract(unroundedTotal);
        invoice.setRoundOffAmount(roundOffAmount);

        // 11. Total amount
        invoice.setTotalAmount(roundedTotal);

        // 12. Save updated invoice
        invoiceRepository.save(invoice);

        return invoice;
    }

    /**
     * Validate bill input data.
     * Throws ResponseStatusException with 400 and JSON error on failure.
     */
    private void validateBillInput(java.util.Map<String, Object> billData) {
        // Check at least 1 line item
        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> lineItems = (List<java.util.Map<String, Object>>) billData.get("lineItems");
        if (lineItems == null || lineItems.isEmpty()) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, 
                "{\"error\":\"At least one line item is required\"}");
        }

        // Validate each line item
        for (int i = 0; i < lineItems.size(); i++) {
            java.util.Map<String, Object> itemData = lineItems.get(i);
            
            // quantity > 0
            Object qtyObj = itemData.get("quantity");
            if (qtyObj == null) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "{\"error\":\"Line " + (i+1) + ": quantity is required\"}");
            }
            BigDecimal qty = new BigDecimal(qtyObj.toString());
            if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "{\"error\":\"Line " + (i+1) + ": quantity must be greater than 0\"}");
            }

            // rate >= 0
            Object rateObj = itemData.get("rate");
            if (rateObj == null) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "{\"error\":\"Line " + (i+1) + ": rate is required\"}");
            }
            BigDecimal rate = new BigDecimal(rateObj.toString());
            if (rate.compareTo(BigDecimal.ZERO) < 0) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "{\"error\":\"Line " + (i+1) + ": rate must be >= 0\"}");
            }

            // gstRate 0-100
            Object gstRateObj = itemData.get("gstRate");
            if (gstRateObj != null) {
                BigDecimal gstRate = new BigDecimal(gstRateObj.toString());
                if (gstRate.compareTo(BigDecimal.ZERO) < 0 || gstRate.compareTo(new BigDecimal("100")) > 0) {
                    throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                        "{\"error\":\"Line " + (i+1) + ": gstRate must be between 0 and 100\"}");
                }
            }

            // description required
            Object descObj = itemData.get("description");
            if (descObj == null || descObj.toString().trim().isEmpty()) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "{\"error\":\"Line " + (i+1) + ": description is required\"}");
            }
        }
    }

    /**
     * Get GST summary for a shop.
     * @param shop The shop to get summary for
     * @param startDate Start date for summary
     * @param endDate End date for summary
     * @return GST summary data
     */
    public java.util.Map<String, Object> getGstSummary(Models.Shop shop, java.time.LocalDateTime startDate, java.time.LocalDateTime endDate) {
        // 1. Query invoices for shop in date range
        List<Models.Invoice> invoices = invoiceRepository.findByShopAndInvoiceDateBetween(shop, startDate, endDate);

        // 2. Calculate totals
        BigDecimal totalSales = BigDecimal.ZERO;
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;

        for (Models.Invoice invoice : invoices) {
            totalSales = totalSales.add(invoice.getTaxableAmount());
            totalCgst = totalCgst.add(invoice.getCgstAmount());
            totalSgst = totalSgst.add(invoice.getSgstAmount());
            totalIgst = totalIgst.add(invoice.getIgstAmount());
        }

        // 3. Return summary map
        return java.util.Map.of(
            "totalSales", totalSales,
            "totalCgst", totalCgst,
            "totalSgst", totalSgst,
            "totalIgst", totalIgst
        );
    }

    /**
     * Validates the format of a GSTIN.
     * @param gstin the GSTIN string to validate
     * @return true if the format is valid, false otherwise
     */
    public static boolean isValidGstinFormat(String gstin) {
        if (gstin == null) {
            return false;
        }
        return GSTIN_PATTERN.matcher(gstin).matches();
    }

    /**
     * Validates the checksum of a GSTIN.
     * @param gstin the GSTIN string to validate (must be 15 characters)
     * @return true if the checksum is valid, false otherwise
     */
    public static boolean isValidGstinChecksum(String gstin) {
        if (gstin == null || gstin.length() != 15) {
            return false;
        }
        // map chars 0-9 -> 0-9 and A-Z -> 10-35
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            char c = gstin.charAt(i);
            int value;
            if (Character.isDigit(c)) {
                value = c - '0';
            } else if (Character.isUpperCase(c)) {
                value = c - 'A' + 10;
            } else {
                // invalid character (should not happen if format is valid)
                return false;
            }
            int factor = (i % 2 == 0) ? 1 : 2; // factor alternates 1,2,1,2... from the left (index 0: factor 1, index 1: factor 2, ...)
            int p = value * factor;
            int digit = p / 36 + p % 36; // (p / 36) + (p % 36)
            sum += digit;
        }
        int expectedCheck = (36 - (sum % 36)) % 36;
        // map expectedCheck back to a char: 0-9 -> '0'-'9', 10-35 -> 'A'-'Z'
        char expectedChar;
        if (expectedCheck < 10) {
            expectedChar = (char) ('0' + expectedCheck);
        } else {
            expectedChar = (char) ('A' + (expectedCheck - 10));
        }
        char actualChar = gstin.charAt(14);
        return actualChar == expectedChar;
    }
}