package com.yourname.gst;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.stream.Collectors;
import com.yourname.gst.PdfService;
// Repositories are accessed via Repos class

/**
 * Bill Controller for billing operations.
 * Implements endpoints from section 8 of plan.md.
 */
@RestController
@RequestMapping("/api/bills")
public class BillController {

    // Removed autowiring of ShopContext - using static methods instead

    @Autowired
    private GstService gstService;
@Autowired
private PdfService pdfService;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoiceItemRepository invoiceItemRepository;

    /**
     * Create a new bill (invoice).
     * Expects a JSON object with bill details and line items.
     * The shop is taken from the logged-in shopkeeper session.
     * @param billData Map containing bill details and line items
     * @return Created invoice
     */
    @PostMapping
    public ResponseEntity<?> createBill(@RequestBody Map<String, Object> billData) {
        // Get the shop from the logged-in shopkeeper session
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
        }

        // Validate customerGstin if present (format only, do not block on checksum for bills)
        Object customerGstinObj = billData.get("customerGstin");
        if (customerGstinObj != null) {
            String customerGstin = customerGstinObj.toString();
            if (!GstService.isValidGstinFormat(customerGstin)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Invalid GSTIN format"));
            }
        }

        // Validate custom fields against billFields configuration
        Object customObj = billData.get("custom");
        Map<String, Object> customFields = (customObj instanceof Map) ? (Map<String, Object>) customObj : null;
        if (!validateCustomFields(shop, customFields)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid custom fields"));
        }

        // Create invoice from the provided data (which should contain customer details and line items)
        Models.Invoice invoice = gstService.createInvoice(shop, billData);
        return ResponseEntity.ok(invoice);
    }

    /**
     * Validate custom fields against the shop's billFields configuration.
     * @param shop the shop to get configuration from
     * @param customFields the custom fields to validate (may be null)
     * @return true if valid, false otherwise
     */
    private boolean validateCustomFields(Models.Shop shop, Map<String, Object> customFields) {
        Map<String, Object> configMap = shop.getConfig();
        if (configMap == null) {
            // If no config, then no custom fields allowed
            return customFields == null || customFields.isEmpty();
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> billFields = (List<Map<String, Object>>) configMap.get("billFields");
        if (billFields == null) {
            // No billFields configured, so no custom fields allowed
            return customFields == null || customFields.isEmpty();
        }

        if (customFields == null) {
            // No custom fields provided, that's fine
            return true;
        }

        // Check each provided custom field against the configuration
        for (Map.Entry<String, Object> entry : customFields.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            // Find the field configuration for this key
            boolean found = false;
            for (Map<String, Object> field : billFields) {
                if (Objects.equals(field.get("key"), key)) {
                    found = true;
                    // Validate required
                    Boolean required = (Boolean) field.get("required");
                    if (required != null && required) {
                        if (value == null || (value instanceof String && ((String) value).isEmpty())) {
                            return false; // required field is empty
                        }
                    }
                    // Validate type
                    String type = (String) field.get("type");
                    if (type != null) {
                        switch (type) {
                            case "text":
                                if (!(value instanceof String)) {
                                    return false;
                                }
                                break;
                            case "number":
                                if (!(value instanceof Number)) {
                                    return false;
                                }
                                break;
                            case "date":
                                // We'll accept string that can be parsed as date, but for simplicity, we'll just check if it's a string
                                // In a real app, we would parse it. We'll accept string.
                                if (!(value instanceof String)) {
                                    return false;
                                }
                                break;
                            case "select":
                                if (!(value instanceof String)) {
                                    return false;
                                }
                                // Check if the value is in the options list
                                @SuppressWarnings("unchecked")
                                List<String> options = (List<String>) field.get("options");
                                if (options != null && !options.contains(value)) {
                                    return false;
                                }
                                break;
                            default:
                                // Unknown type, accept as string
                                if (!(value instanceof String)) {
                                    return false;
                                }
                        }
                    }
                    break;
                }
            }
            if (!found) {
                // Field not configured in billFields
                return false;
            }
        }
        // All provided fields are valid
        return true;
    }

    /**
     * Get a bill by its ID with line items.
     * @param billId The ID of the bill to retrieve
     * @return The bill if found and belongs to the current shop
     */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> getBill(@PathVariable Long id) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }

        // Find the invoice by ID and check that it belongs to the current shop
        return invoiceRepository.findById(id)
                .filter(invoice -> invoice.getShop().getId().equals(shop.getId()))
                .map(invoice -> {
                    Map<String, Object> response = new HashMap<>();
                    response.put("id", invoice.getId());
                    response.put("invoiceNumber", invoice.getInvoiceNumber());
                    response.put("invoiceDate", invoice.getInvoiceDate());
                    response.put("dueDate", invoice.getDueDate());
                    response.put("customerName", invoice.getCustomerName());
                    response.put("customerGstin", invoice.getCustomerGstin());
                    response.put("customerAddress", invoice.getCustomerAddress());
                    response.put("customerStateCode", invoice.getCustomerStateCode());
                    response.put("customFields", invoice.getCustomFields());
                    response.put("type", invoice.getType());
                    response.put("status", invoice.getStatus());
                    response.put("source", invoice.getSource());
                    response.put("taxableAmount", invoice.getTaxableAmount());
                    response.put("cgstAmount", invoice.getCgstAmount());
                    response.put("sgstAmount", invoice.getSgstAmount());
                    response.put("igstAmount", invoice.getIgstAmount());
                    response.put("roundOffAmount", invoice.getRoundOffAmount());
                    response.put("totalAmount", invoice.getTotalAmount());
                    response.put("createdAt", invoice.getCreatedAt());
                    
                    // Add line items
                    List<Models.InvoiceItem> items = invoiceItemRepository.findByInvoice(invoice);
                    List<Map<String, Object>> itemList = new ArrayList<>();
                    for (Models.InvoiceItem item : items) {
                        Map<String, Object> itemMap = new HashMap<>();
                        itemMap.put("id", item.getId());
                        itemMap.put("description", item.getDescription());
                        itemMap.put("hsnCode", item.getHsnCode());
                        itemMap.put("quantity", item.getQuantity());
                        itemMap.put("rate", item.getRate());
                        itemMap.put("discountPercent", item.getDiscountPercent());
                        itemMap.put("gstRate", item.getGstRate());
                        itemMap.put("amount", item.getAmount());
                        itemMap.put("cgstAmount", item.getCgstAmount());
                        itemMap.put("sgstAmount", item.getSgstAmount());
                        itemMap.put("igstAmount", item.getIgstAmount());
                        itemList.add(itemMap);
                    }
                    response.put("items", itemList);
                    
                    return ResponseEntity.ok(response);
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Get the PDF of a bill by its ID.
     * @param billId The ID of the bill to retrieve PDF for
     * @return The PDF bytes
     */
    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> getBillPdf(@PathVariable Long id) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }

        // Find the invoice by ID and check that it belongs to the current shop
        Models.Invoice invoice = invoiceRepository.findById(id)
                .filter(inv -> inv.getShop().getId().equals(shop.getId()))
                .orElse(null);
        if (invoice == null) {
            return ResponseEntity.notFound().build();
        }

        // Generate PDF using PdfService
        byte[] pdfBytes = pdfService.generateInvoicePdf(invoice, shop);
        return ResponseEntity.ok()
                .header("Content-Type", "application/pdf")
                .body(pdfBytes);
    }

    /**
     * Get a list of bills for the current shop with optional filtering.
     * Supports filtering by date range (from, to) and search (customer name or invoice number).
     * Results are ordered by invoice date descending (newest first).
     * @param from Start date for filtering (inclusive, format: yyyy-MM-dd)
     * @param to End date for filtering (inclusive, format: yyyy-MM-dd)
     * @param search Search term for customer name or invoice number
     * @return List of invoices (without shop field)
     */
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getBills(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String search) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }

        LocalDateTime startDate = null;
        LocalDateTime endDate = null;

        // Parse date parameters if provided
        if (from != null && !from.isEmpty()) {
            try {
                startDate = LocalDate.parse(from).atStartOfDay();
            } catch (Exception e) {
                return ResponseEntity.badRequest().build();
            }
        }
        if (to != null && !to.isEmpty()) {
            try {
                endDate = LocalDate.parse(to).atTime(23, 59, 59);
            } catch (Exception e) {
                return ResponseEntity.badRequest().build();
            }
        }

        List<Models.Invoice> invoices;
        if (startDate != null && endDate != null) {
            // Get invoices within date range
            invoices = invoiceRepository.findByShopAndInvoiceDateBetweenAndTypeAndStatusAndSource(shop, startDate, endDate, "SALE", "CONFIRMED", "MANUAL");
        } else if (startDate != null) {
            // Get invoices from start date onwards
            invoices = invoiceRepository.findByShopAndInvoiceDateAfterAndTypeAndStatusAndSource(shop, startDate, "SALE", "CONFIRMED", "MANUAL");
        } else if (endDate != null) {
            // Get invoices up to end date
            invoices = invoiceRepository.findByShopAndInvoiceDateBeforeAndTypeAndStatusAndSource(shop, endDate, "SALE", "CONFIRMED", "MANUAL");
        } else {
            // Get all invoices for the shop
            invoices = invoiceRepository.findByShopAndTypeAndStatusAndSource(shop, "SALE", "CONFIRMED", "MANUAL");
        }

        // Apply search filter if provided
        if (search != null && !search.isEmpty()) {
            String lowerSearch = search.toLowerCase();
            invoices = invoices.stream()
                    .filter(invoice ->
                        (invoice.getCustomerName() != null &&
                         invoice.getCustomerName().toLowerCase().contains(lowerSearch)) ||
                        (invoice.getInvoiceNumber() != null &&
                         invoice.getInvoiceNumber().toLowerCase().contains(lowerSearch)))
                    .collect(Collectors.toList());
        }

        // Sort by invoice date descending (newest first), nulls last
        invoices.sort(Comparator.comparing(Models.Invoice::getInvoiceDate, Comparator.nullsLast(Comparator.naturalOrder())).reversed());

        // Strip shop from responses
        List<Map<String, Object>> result = new ArrayList<>();
        for (Models.Invoice inv : invoices) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", inv.getId());
            map.put("invoiceNumber", inv.getInvoiceNumber());
            map.put("invoiceDate", inv.getInvoiceDate());
            map.put("dueDate", inv.getDueDate());
            map.put("customerName", inv.getCustomerName());
            map.put("customerGstin", inv.getCustomerGstin());
            map.put("customerAddress", inv.getCustomerAddress());
            map.put("customerStateCode", inv.getCustomerStateCode());
            map.put("customFields", inv.getCustomFields());
            map.put("type", inv.getType());
            map.put("status", inv.getStatus());
            map.put("source", inv.getSource());
            map.put("taxableAmount", inv.getTaxableAmount());
            map.put("cgstAmount", inv.getCgstAmount());
            map.put("sgstAmount", inv.getSgstAmount());
            map.put("igstAmount", inv.getIgstAmount());
            map.put("roundOffAmount", inv.getRoundOffAmount());
            map.put("totalAmount", inv.getTotalAmount());
            map.put("createdAt", inv.getCreatedAt());
            result.add(map);
        }

        return ResponseEntity.ok(result);
    }
}
