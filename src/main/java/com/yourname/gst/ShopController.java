package com.yourname.gst;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Shop Controller for product management.
 * Implements endpoints from section 8 of plan.md.
 */
@RestController
@RequestMapping("/api")
public class ShopController {

    @Autowired
    private ProductRepository productRepository;

    // ShopContext is accessed via static methods, not as a bean

    // Product management endpoints
    @GetMapping("/products")
    public ResponseEntity<List<Models.Product>> getProducts(@RequestParam(required = false) String search) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }
        List<Models.Product> products;
        if (search == null || search.isBlank()) {
            products = productRepository.findByShopAndActiveTrue(shop);
        } else {
            // DB-level search by name or description (case-insensitive), only active products
            products = productRepository.searchByShopAndTerm(shop, search);
        }
        return ResponseEntity.ok(products);
    }

    @PostMapping("/products")
    public ResponseEntity<?> createProduct(@RequestBody Models.Product product) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
        }
        // Validate required fields
        if (product.getName() == null || product.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Product name is required"));
        }
        if (product.getHsnCode() == null || product.getHsnCode().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "HSN code is required"));
        }
        if (product.getUnit() == null || product.getUnit().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unit is required"));
        }
        if (product.getPrice() == null || product.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Price must be >= 0"));
        }
        if (product.getGstRate() != null && (product.getGstRate().compareTo(BigDecimal.ZERO) < 0 || product.getGstRate().compareTo(new BigDecimal("100")) > 0)) {
            return ResponseEntity.badRequest().body(Map.of("error", "GST rate must be between 0 and 100"));
        }
        // Validate custom fields against shop's productFields configuration
        if (!validateCustomFields(shop, product.getCustomFields())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid custom fields"));
        }
        // Never trust client-sent id or shop
        product.setId(null);
        product.setShop(shop);
        Models.Product savedProduct = productRepository.save(product);
        return ResponseEntity.ok(savedProduct);
    }

    @PutMapping("/products/{id}")
    public ResponseEntity<?> updateProduct(@PathVariable Long id, @RequestBody Models.Product productDetails) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
        }

        Models.Product product = productRepository.findById(id)
                .filter(p -> p.getShop().getId().equals(shop.getId()))
                .orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Product not found or access denied"));

        // Validate required fields if provided
        if (productDetails.getName() != null && productDetails.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Product name cannot be empty"));
        }
        if (productDetails.getHsnCode() != null && productDetails.getHsnCode().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "HSN code cannot be empty"));
        }
        if (productDetails.getUnit() != null && productDetails.getUnit().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unit cannot be empty"));
        }
        if (productDetails.getPrice() != null && productDetails.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Price must be >= 0"));
        }
        if (productDetails.getGstRate() != null && (productDetails.getGstRate().compareTo(BigDecimal.ZERO) < 0 || productDetails.getGstRate().compareTo(new BigDecimal("100")) > 0)) {
            return ResponseEntity.badRequest().body(Map.of("error", "GST rate must be between 0 and 100"));
        }
        // Validate custom fields if provided
        if (productDetails.getCustomFields() != null && !validateCustomFields(shop, productDetails.getCustomFields())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid custom fields"));
        }

        // Update fields (never trust client-sent id or shop)
        if (productDetails.getName() != null) product.setName(productDetails.getName());
        if (productDetails.getDescription() != null) product.setDescription(productDetails.getDescription());
        if (productDetails.getPrice() != null) product.setPrice(productDetails.getPrice());
        if (productDetails.getHsnCode() != null) product.setHsnCode(productDetails.getHsnCode());
        if (productDetails.getUnit() != null) product.setUnit(productDetails.getUnit());
        if (productDetails.getGstRate() != null) product.setGstRate(productDetails.getGstRate());
        if (productDetails.getCustomFields() != null) {
            product.setCustomFields(productDetails.getCustomFields());
        }
        // Update active field from the request (client can activate/deactivate product via PUT)
        product.setActive(productDetails.isActive());

        Models.Product updatedProduct = productRepository.save(product);
        return ResponseEntity.ok(updatedProduct);
    }

    @DeleteMapping("/products/{id}")
    public ResponseEntity<?> deleteProduct(@PathVariable Long id) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Unauthorized"));
        }

        Models.Product product = productRepository.findById(id)
                .filter(p -> p.getShop().getId().equals(shop.getId()))
                .orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Product not found or access denied"));

        // Soft delete: set active to false
        product.setActive(false);
        productRepository.save(product);
        return ResponseEntity.noContent().build();
    }

    // Configuration endpoint
    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> getConfig() {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }

        // Return shop name and config as a map - use HashMap to avoid NPE if name/config is null
        Map<String, Object> config = new java.util.HashMap<>();
        config.put("shopName", shop.getName());
        config.put("config", shop.getConfig());
        return ResponseEntity.ok(config);
    }

    // Ping endpoint for testing - no auth required
    @GetMapping("/ping")
    public ResponseEntity<String> ping() {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop != null) {
            return ResponseEntity.ok(shop.getCode());
        }
        return ResponseEntity.ok("ok");
    }

    /**
     * Validates the given custom fields object against the shop's productFields configuration.
     * @param shop the shop to get configuration from
     * @param customFieldsObject the custom fields to validate (may be null or any object)
     * @return true if valid, false otherwise
     */
    private boolean validateCustomFields(Models.Shop shop, Object customFieldsObject) {
        Map<String, Object> customFields;
        if (customFieldsObject == null) {
            customFields = new java.util.HashMap<>();
        } else {
            // We assume the customFieldsObject is a Map (as stored in the database)
            @SuppressWarnings("unchecked")
            Map<String, Object> temp = (Map<String, Object>) customFieldsObject;
            customFields = temp;
        }

        Map<String, Object> configMap = shop.getConfig();
        if (configMap == null) {
            // If no config, then no custom fields allowed
            return customFields.isEmpty();
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> productFields = (List<Map<String, Object>>) configMap.get("productFields");
        if (productFields == null) {
            // No productFields configured, so no custom fields allowed
            return customFields.isEmpty();
        }

        // Check each provided custom field against the configuration
        for (Map.Entry<String, Object> entry : customFields.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            // Find the field configuration for this key
            boolean found = false;
            for (Map<String, Object> field : productFields) {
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
                // Field not configured in productFields
                return false;
            }
        }
        // All provided fields are valid
        return true;
    }
}