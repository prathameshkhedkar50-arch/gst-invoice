package com.yourname.gst;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Reports for the logged-in shop: monthly GST sales summary and CSV export of sales.
 * Only SALE invoices are counted. Purchases were removed with the scan feature.
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    @Autowired
    private InvoiceRepository invoiceRepository;

    /**
     * Monthly GST summary of sales (CONFIRMED, MANUAL).
     */
    @GetMapping("/gst-summary")
    public ResponseEntity<Map<String, Object>> gstSummary(@RequestParam String month) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }

        YearMonth ym;
        try {
            ym = YearMonth.parse(month);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid month format. Use YYYY-MM"));
        }

        LocalDateTime start = ym.atDay(1).atStartOfDay();
        LocalDateTime end = ym.plusMonths(1).atDay(1).atStartOfDay(); // exclusive end

        List<Models.Invoice> sales = invoiceRepository.findByShopAndInvoiceDateBetweenAndTypeAndStatusAndSource(
                shop, start, end, "SALE", "CONFIRMED", "MANUAL");

        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;

        for (Models.Invoice inv : sales) {
            taxable = taxable.add(nvl(inv.getTaxableAmount()));
            cgst = cgst.add(nvl(inv.getCgstAmount()));
            sgst = sgst.add(nvl(inv.getSgstAmount()));
            igst = igst.add(nvl(inv.getIgstAmount()));
            total = total.add(nvl(inv.getTotalAmount()));
        }

        return ResponseEntity.ok(Map.of(
                "month", month,
                "sales", Map.of(
                        "count", sales.size(),
                        "taxable", taxable,
                        "cgst", cgst,
                        "sgst", sgst,
                        "igst", igst,
                        "total", total
                )
        ));
    }

    /**
     * CSV export of sales for a date range. UTF-8 with BOM for Excel.
     * Date range: invoiceDate >= from AND invoiceDate <= to (inclusive).
     * Cells starting with = + - @ are prefixed with ' to prevent formula injection.
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportCsv(@RequestParam String from, @RequestParam String to) {
        Models.Shop shop = Security.ShopContext.getShop();
        if (shop == null) {
            return ResponseEntity.status(401).build();
        }

        LocalDateTime start, endExclusive;
        try {
            start = LocalDate.parse(from).atStartOfDay();
            endExclusive = LocalDate.parse(to).plusDays(1).atStartOfDay();
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("Invalid date format. Use YYYY-MM-DD".getBytes(StandardCharsets.UTF_8));
        }

        List<Models.Invoice> invoices = invoiceRepository.findByShopAndInvoiceDateBetweenAndTypeAndStatusAndSource(
                shop, start, endExclusive, "SALE", "CONFIRMED", "MANUAL");

        StringBuilder csv = new StringBuilder();
        csv.append("Invoice Number,Invoice Date,Customer Name,Customer GSTIN,Customer State Code,");
        csv.append("Taxable Amount,CGST,SGST,IGST,Round Off,Total Amount\n");

        for (Models.Invoice inv : invoices) {
            csv.append(escapeCsv(inv.getInvoiceNumber())).append(",");
            csv.append(escapeCsv(inv.getInvoiceDate() != null ? inv.getInvoiceDate().toLocalDate().toString() : "")).append(",");
            csv.append(escapeCsv(inv.getCustomerName())).append(",");
            csv.append(escapeCsv(inv.getCustomerGstin())).append(",");
            csv.append(escapeCsv(inv.getCustomerStateCode())).append(",");
            csv.append(escapeCsv(nvl(inv.getTaxableAmount()).toString())).append(",");
            csv.append(escapeCsv(nvl(inv.getCgstAmount()).toString())).append(",");
            csv.append(escapeCsv(nvl(inv.getSgstAmount()).toString())).append(",");
            csv.append(escapeCsv(nvl(inv.getIgstAmount()).toString())).append(",");
            csv.append(escapeCsv(nvl(inv.getRoundOffAmount()).toString())).append(",");
            csv.append(escapeCsv(nvl(inv.getTotalAmount()).toString())).append("\n");
        }

        byte[] content = csv.toString().getBytes(StandardCharsets.UTF_8);
        byte[] bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] withBom = new byte[bom.length + content.length];
        System.arraycopy(bom, 0, withBom, 0, bom.length);
        System.arraycopy(content, 0, withBom, bom.length, content.length);

        String filename = "sales_export_" + from + "_to_" + to + ".csv";

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(withBom);
    }

    private BigDecimal nvl(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        String escaped = value.replace("\"", "\"\"");
        if (escaped.length() > 0) {
            char first = escaped.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                escaped = "'" + escaped;
            }
        }
        if (escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n") || escaped.startsWith("'")) {
            return "\"" + escaped + "\"";
        }
        return escaped;
    }
}
