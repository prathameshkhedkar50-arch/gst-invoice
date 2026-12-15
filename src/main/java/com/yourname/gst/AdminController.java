package com.yourname.gst;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Admin controller: shop management and shopkeeper accounts.
 */
@RestController
@RequestMapping("/admin-api")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private static final Pattern GSTIN_PATTERN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");

    @Autowired
    private ShopRepository shopRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /**
     * Request body for creating a shop together with its shopkeeper login.
     */
    public static class CreateShopRequest {
        public String code;
        public String name;
        public Map<String, Object> config;
        public boolean active = true;
        public String username;
        public String password;
    }

    @PostMapping("/shops")
    @Transactional
    public ResponseEntity<Models.Shop> createShop(@RequestBody CreateShopRequest req) {
        Models.Shop shop = new Models.Shop();
        shop.setCode(req.code);
        shop.setName(req.name);
        shop.setConfig(req.config);
        shop.setActive(req.active);

        validateShop(shop, null);

        // Shopkeeper login is required
        if (req.username == null || req.username.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Shopkeeper username is required");
        }
        if (req.password == null || req.password.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters");
        }
        if (userRepository.findByUsername(req.username.trim()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");
        }

        Models.Shop savedShop = shopRepository.save(shop);

        Models.AppUser shopUser = new Models.AppUser();
        shopUser.setUsername(req.username.trim());
        shopUser.setPasswordHash(passwordEncoder.encode(req.password));
        shopUser.setName(savedShop.getName());
        shopUser.setRole("SHOP");
        shopUser.setActive(true);
        shopUser.setShop(savedShop);
        userRepository.save(shopUser);

        return ResponseEntity.ok(savedShop);
    }

    @PutMapping("/shops/{id}")
    public ResponseEntity<Models.Shop> updateShop(@PathVariable Long id, @RequestBody Models.Shop shopDetails) {
        Models.Shop shop = shopRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found"));

        validateShop(shopDetails, id);

        shop.setCode(shopDetails.getCode());
        shop.setName(shopDetails.getName());
        shop.setConfig(shopDetails.getConfig());
        shop.setActive(shopDetails.isActive());

        return ResponseEntity.ok(shopRepository.save(shop));
    }

    private void validateShop(Models.Shop shop, Long excludeId) {
        String code = shop.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Shop code is required");
        }

        String name = shop.getName();
        if (name == null || name.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Shop name is required");
        }

        Optional<Models.Shop> existing = shopRepository.findByCode(code.trim());
        if (existing.isPresent() && !Objects.equals(existing.get().getId(), excludeId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Shop code already exists");
        }

        if (shop.getConfig() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "config is required and must be a Map");
        }

        String gstin = shop.getGstin();
        if (gstin != null && !gstin.isBlank() && !GSTIN_PATTERN.matcher(gstin).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid GSTIN format");
        }
    }

    /**
     * Enable or disable a shop. A disabled shop's shopkeeper cannot log in.
     * Data is kept; re-enabling restores access.
     */
    @PutMapping("/shops/{id}/active")
    public ResponseEntity<Models.Shop> setShopActive(@PathVariable Long id, @RequestBody Map<String, Boolean> body) {
        Boolean active = body.get("active");
        if (active == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "active (true/false) is required");
        }
        Models.Shop shop = shopRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found"));
        shop.setActive(active);
        return ResponseEntity.ok(shopRepository.save(shop));
    }

    /**
     * Reset the shopkeeper password for a shop. The old password stops working.
     */
    @PutMapping("/shops/{id}/password")
    public ResponseEntity<Map<String, String>> resetShopPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        String password = body.get("password");
        if (password == null || password.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters");
        }
        Models.AppUser shopUser = userRepository.findByShop(
                shopRepository.findById(id)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found")))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No shopkeeper account for this shop"));
        shopUser.setPasswordHash(passwordEncoder.encode(password));
        userRepository.save(shopUser);
        return ResponseEntity.ok(Map.of("status", "password reset"));
    }

    @GetMapping("/shops")
    public ResponseEntity<List<Models.Shop>> listShops() {
        return ResponseEntity.ok(shopRepository.findAll());
    }

    @GetMapping("/shops/usage")
    public ResponseEntity<List<Map<String, Object>>> getAllShopsUsage() {
        List<Models.Shop> shops = shopRepository.findAll();
        List<Map<String, Object>> result = shops.stream().map(shop -> {
            Map<String, Object> usage = new HashMap<>();
            usage.put("shopId", shop.getId());
            usage.put("shopName", shop.getName());
            usage.put("shopCode", shop.getCode());

            long billsCount = invoiceRepository.findByShopAndTypeAndStatusAndSource(shop, "SALE", "CONFIRMED", "MANUAL").size();
            usage.put("billsCreated", billsCount);

            return usage;
        }).collect(Collectors.toList());
        return ResponseEntity.ok(result);
    }
}
