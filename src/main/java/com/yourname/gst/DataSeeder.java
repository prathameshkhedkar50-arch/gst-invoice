package com.yourname.gst;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Seeds sample data when app.seed=true.
 * Creates two sample shops, each with a shopkeeper login.
 * Idempotent: if shop KIRANA001 exists, nothing is created.
 * All-or-nothing: runs in a TransactionTemplate and rolls back on failure.
 */
@Component
@Order(1)
public class DataSeeder implements CommandLineRunner {

    @Autowired
    private ShopRepository shopRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoiceItemRepository invoiceItemRepository;

    @Autowired
    private GstService gstService;

    @Autowired
    private Environment environment;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) throws Exception {
        if (!environment.getProperty("app.seed", Boolean.class, false)) {
            return;
        }

        System.out.println("Seeding sample data...");

        try {
            transactionTemplate.executeWithoutResult(status -> {
                if (shopRepository.findByCode("KIRANA001").isPresent()) {
                    System.out.println("already seeded");
                    return;
                }

                Models.Shop savedKirana = createShop("KIRANA001", "Kirana Store", createKiranaConfig());
                Models.Shop savedPharmacy = createShop("PHARMA001", "Pharmacy Store", createPharmaConfig());

                createShopkeeper("kirana", "shop@123", savedKirana);
                createShopkeeper("pharma", "shop@123", savedPharmacy);

                List<Models.Product> kiranaProducts = createProducts(savedKirana, List.of(
                    productData("Rice", "Basmati Rice", "60.0", "1006", "Kg", new BigDecimal("5"), null),
                    productData("Wheat", "Whole Wheat", "40.0", "1001", "Kg", new BigDecimal("5"), null),
                    productData("Cooking Oil", "Refined Sunflower Oil", "120.0", "1512", "L", new BigDecimal("5"), null)
                ));

                createProducts(savedPharmacy, List.of(
                    productData("Paracetamol", "500mg Tablet", "25.0", "3004", "Strip", new BigDecimal("12"), Map.of("batchNo", "BATCH001", "expiry", "2026-12-31")),
                    productData("Amoxicillin", "250mg Capsule", "80.0", "3004", "Strip", new BigDecimal("12"), Map.of("batchNo", "BATCH002", "expiry", "2027-06-30"))
                ));

                createSampleBills(savedKirana, kiranaProducts);

                System.out.println("Seeding completed. Shopkeeper logins: kirana / pharma (password: shop@123)");
            });
        } catch (Exception e) {
            System.err.println("Seeding failed, rolled back: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void createShopkeeper(String username, String password, Models.Shop shop) {
        Models.AppUser user = new Models.AppUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setName(shop.getName());
        user.setRole("SHOP");
        user.setActive(true);
        user.setShop(shop);
        userRepository.save(user);
    }

    private Models.Shop createShop(String code, String name, Map<String, Object> config) {
        Models.Shop shop = new Models.Shop();
        shop.setCode(code);
        shop.setName(name);
        shop.setActive(true);
        shop.setConfig(config);
        return shopRepository.save(shop);
    }

    private Map<String, Object> createKiranaConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("shopName", "Kirana Store");
        config.put("gstin", "27AAPFU0939F1ZV"); // Valid checksum
        config.put("stateCode", "27");
        config.put("address", "123 Main Street, City");
        config.put("city", "City");
        config.put("state", "Maharashtra");
        config.put("pincode", "400001");
        config.put("phone", "9876543210");
        config.put("invoicePrefix", "KIR");
        config.put("financialYearStart", "04");
        config.put("defaultGstRate", 5);
        config.put("billFields", new ArrayList<>());
        config.put("productFields", new ArrayList<>());
        return config;
    }

    private Map<String, Object> createPharmaConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("shopName", "Pharmacy Store");
        config.put("gstin", "27ABCPD1234E1ZE"); // Valid checksum
        config.put("stateCode", "27");
        config.put("address", "456 Health Avenue, City");
        config.put("city", "City");
        config.put("state", "Maharashtra");
        config.put("pincode", "400002");
        config.put("phone", "9876543211");
        config.put("invoicePrefix", "PHM");
        config.put("financialYearStart", "04");
        config.put("defaultGstRate", 12);
        config.put("billFields", new ArrayList<>());
        List<Map<String, Object>> productFields = new ArrayList<>();
        productFields.add(Map.of("key", "batchNo", "label", "Batch No", "type", "text", "required", false));
        productFields.add(Map.of("key", "expiry", "label", "Expiry Date", "type", "date", "required", true));
        config.put("productFields", productFields);
        return config;
    }

    private List<Models.Product> createProducts(Models.Shop shop, List<Map<String, Object>> productDataList) {
        List<Models.Product> products = new ArrayList<>();
        for (Map<String, Object> data : productDataList) {
            Models.Product product = new Models.Product();
            product.setName((String) data.get("name"));
            product.setDescription((String) data.get("description"));
            product.setPrice(new BigDecimal((String) data.get("price")));
            product.setHsnCode((String) data.get("hsnCode"));
            product.setUnit((String) data.get("unit"));
            product.setGstRate((BigDecimal) data.get("gstRate"));
            product.setCustomFields((Map<String, Object>) data.get("customFields"));
            product.setActive(true);
            product.setShop(shop);
            products.add(product);
        }
        for (Models.Product product : products) {
            productRepository.save(product);
        }
        return products;
    }

    private Map<String, Object> productData(String name, String description, String price, String hsnCode, String unit, BigDecimal gstRate, Map<String, Object> customFields) {
        Map<String, Object> data = new HashMap<>();
        data.put("name", name);
        data.put("description", description);
        data.put("price", price);
        data.put("hsnCode", hsnCode);
        data.put("unit", unit);
        data.put("gstRate", gstRate);
        data.put("customFields", customFields);
        return data;
    }

    /**
     * Create sample sales bills for a shop.
     */
    private void createSampleBills(Models.Shop shop, List<Models.Product> products) {
        if (products.isEmpty()) return;

        for (int i = 1; i <= 3; i++) {
            LocalDateTime invoiceDate = LocalDateTime.now().minusDays(3 - i);
            Models.Invoice invoice = new Models.Invoice();
            invoice.setShop(shop);
            invoice.setType("SALE");
            invoice.setStatus("CONFIRMED");
            invoice.setSource("MANUAL");
            invoice.setInvoiceNumber(gstService.generateInvoiceNumber(shop, invoiceDate));
            invoice.setInvoiceDate(invoiceDate);
            invoice.setDueDate(invoiceDate.plusDays(30));
            invoice.setCreatedAt(LocalDateTime.now());
            invoice.setCustomerName("Customer " + i);
            invoice.setCustomerGstin(i == 1 ? "27CUSTM3333C3ZA" : null); // Valid checksum
            invoice.setCustomerAddress("Customer Address " + i);
            invoice.setCustomerStateCode("27");

            invoice = invoiceRepository.save(invoice);

            for (int j = 0; j < Math.min(2, products.size()); j++) {
                Models.Product product = products.get(j);
                Models.InvoiceItem item = new Models.InvoiceItem();
                item.setInvoice(invoice);
                item.setProduct(product);
                item.setDescription(product.getName());
                item.setHsnCode(product.getHsnCode());
                item.setQuantity(new BigDecimal(j == 0 ? "10" : "5"));
                item.setRate(product.getPrice());
                item.setDiscountPercent(BigDecimal.ZERO);
                item.setGstRate(product.getGstRate());
                gstService.calculateGst(item);
                invoiceItemRepository.save(item);
            }

            List<Models.InvoiceItem> items = invoiceItemRepository.findByInvoice(invoice);
            BigDecimal taxable = BigDecimal.ZERO;
            BigDecimal cgst = BigDecimal.ZERO;
            BigDecimal sgst = BigDecimal.ZERO;
            BigDecimal igst = BigDecimal.ZERO;

            for (Models.InvoiceItem item : items) {
                taxable = taxable.add(item.getAmount());
                cgst = cgst.add(item.getCgstAmount());
                sgst = sgst.add(item.getSgstAmount());
                igst = igst.add(item.getIgstAmount());
            }

            invoice.setTaxableAmount(taxable);
            invoice.setCgstAmount(cgst);
            invoice.setSgstAmount(sgst);
            invoice.setIgstAmount(igst);

            BigDecimal unrounded = taxable.add(cgst).add(sgst).add(igst);
            BigDecimal rounded = unrounded.setScale(0, java.math.RoundingMode.HALF_UP);
            invoice.setRoundOffAmount(rounded.subtract(unrounded));
            invoice.setTotalAmount(rounded);

            invoiceRepository.save(invoice);
        }

        System.out.println("Created 3 sample bills for " + shop.getName());
    }
}
