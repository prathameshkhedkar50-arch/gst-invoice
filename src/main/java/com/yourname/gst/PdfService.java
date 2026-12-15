package com.yourname.gst;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
// Repositories are accessed via Repos class

/**
 * Service for PDF invoice generation.
 * Implements methods from section 8 of plan.md.
 * Uses DejaVu Sans font for full Unicode/UTF-8 support.
 */
@Service
public class PdfService {

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoiceItemRepository invoiceItemRepository;

    private Font unicodeFont;
    private Font unicodeFontBold;
    private Font unicodeFontSmall;

    /**
     * Initialize Unicode fonts (DejaVu Sans) for UTF-8 support.
     */
    private void initFonts() {
        if (unicodeFont != null) return;
        try {
            // Try to load DejaVu Sans from classpath (should be in resources/fonts)
            // Fallback to built-in Helvetica if not available (limited Unicode support)
            String fontPath = "fonts/DejaVuSans.ttf";
            String fontPathBold = "fonts/DejaVuSans-Bold.ttf";
            
            BaseFont baseFont;
            BaseFont baseFontBold;
            
            try (InputStream is = new ClassPathResource(fontPath).getInputStream();
                 InputStream isBold = new ClassPathResource(fontPathBold).getInputStream()) {
                byte[] fontBytes = is.readAllBytes();
                byte[] fontBytesBold = isBold.readAllBytes();
                baseFont = BaseFont.createFont(fontPath, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, fontBytes, null);
                baseFontBold = BaseFont.createFont(fontPathBold, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, fontBytesBold, null);
            } catch (IOException e) {
                // Font not found in classpath, use Helvetica as fallback
                baseFont = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
                baseFontBold = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.CP1252, BaseFont.NOT_EMBEDDED);
            }
            
            unicodeFont = new Font(baseFont, 10);
            unicodeFontBold = new Font(baseFontBold, 12);
            unicodeFontSmall = new Font(baseFont, 8);
        } catch (Exception e) {
            // Final fallback to Helvetica
            unicodeFont = FontFactory.getFont(FontFactory.HELVETICA, 10);
            unicodeFontBold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12);
            unicodeFontSmall = FontFactory.getFont(FontFactory.HELVETICA, 8);
        }
    }

    /**
     * Generate PDF invoice from invoice data.
     * @param invoice The invoice to generate PDF for
     * @param shop The shop associated with the invoice
     * @return PDF content as byte array
     */
    public byte[] generateInvoicePdf(Models.Invoice invoice, Models.Shop shop) {
        initFonts();
        try {
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            Document document = new Document(PageSize.A4);
            PdfWriter.getInstance(document, outputStream);
            document.open();

            // Add shop details
            document.add(new Paragraph(shop.getName() == null ? "" : shop.getName(), unicodeFontBold));
            document.add(new Paragraph(getShopAddress(shop), unicodeFont));
            String shopGstin = shop.getGstin();
            document.add(new Paragraph("GSTIN: " + (shopGstin == null ? "" : shopGstin), unicodeFont));
            document.add(new Paragraph(" ")); // Empty line

            // Add invoice details
            document.add(new Paragraph("Invoice Number: " + invoice.getInvoiceNumber(), unicodeFontBold));
            document.add(new Paragraph("Invoice Date: " + formatDate(invoice.getInvoiceDate()), unicodeFont));
            document.add(new Paragraph("Due Date: " + formatDate(invoice.getDueDate()), unicodeFont));
            document.add(new Paragraph(" ")); // Empty line

            // Add customer details
            document.add(new Paragraph("Bill To:", unicodeFontBold));
            document.add(new Paragraph(invoice.getCustomerName() == null ? "" : invoice.getCustomerName(), unicodeFont));
            document.add(new Paragraph(invoice.getCustomerAddress() == null ? "" : invoice.getCustomerAddress(), unicodeFont));
            document.add(new Paragraph("GSTIN: " + (invoice.getCustomerGstin() == null ? "" : invoice.getCustomerGstin()), unicodeFont));
            document.add(new Paragraph("State Code: " + (invoice.getCustomerStateCode() == null ? "" : invoice.getCustomerStateCode()), unicodeFont));

            // Add custom fields block
            addCustomFieldsBlock(document, invoice);

            document.add(new Paragraph(" ")); // Empty line

            // Add items table
            PdfPTable table = new PdfPTable(8);
            table.setWidthPercentage(100);
            table.setSpacingBefore(10f);
            table.setSpacingAfter(10f);

            // Define column widths
            float[] columnWidths = {1f, 3f, 1f, 1f, 1f, 1f, 1f, 1f};
            table.setWidths(columnWidths);

            // Add table header
            addTableHeader(table);

            // Add items
            List<Models.InvoiceItem> items = invoiceItemRepository.findByInvoice(invoice);
            if (items != null) {
                int index = 1;
                for (Models.InvoiceItem item : items) {
                    addItemRow(table, item, index);
                    index++;
                }
            }

            document.add(table);

            // Add totals
            document.add(new Paragraph(" "));
            addTotals(document, invoice);

            // Add grand total in words
            addGrandTotalInWords(document, invoice);

            document.close();
            return outputStream.toByteArray();
        } catch (Exception e) {
            e.printStackTrace();
            return new byte[0];
        }
    }

    /**
     * Get PDF invoice as byte array by invoice ID.
     * @param invoiceId The ID of the invoice
     * @param shop The shop requesting the PDF
     * @return PDF content as byte array
     */
    public byte[] getInvoicePdfById(Long invoiceId, Models.Shop shop) {
        Models.Invoice invoice = invoiceRepository.findById(invoiceId)
                .filter(inv -> inv.getShop().getId().equals(shop.getId()))
                .orElse(null);
        if (invoice == null) {
            return new byte[0];
        }
        return generateInvoicePdf(invoice, shop);
    }

    // Helper methods

    private String getShopAddress(Models.Shop shop) {
        if (shop.getConfig() == null) {
            return "";
        }
        Map<String, Object> config = shop.getConfig();
        StringBuilder address = new StringBuilder();
        Object addressObj = config.get("address");
        if (addressObj != null) {
            address.append(addressObj.toString());
        }
        Object cityObj = config.get("city");
        if (cityObj != null) {
            address.append(", ").append(cityObj.toString());
        }
        Object stateObj = config.get("state");
        if (stateObj != null) {
            address.append(", ").append(stateObj.toString());
        }
        Object pincodeObj = config.get("pincode");
        if (pincodeObj != null) {
            address.append(" - ").append(pincodeObj.toString());
        }
        return address.toString();
    }

    private String formatDate(LocalDateTime date) {
        if (date == null) {
            return "";
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy");
        return date.format(formatter);
    }

    private void addTableHeader(PdfPTable table) {
        table.addCell(createCell("S.No", unicodeFontBold));
        table.addCell(createCell("Description", unicodeFontBold));
        table.addCell(createCell("HSN", unicodeFontBold));
        table.addCell(createCell("Qty", unicodeFontBold));
        table.addCell(createCell("Rate", unicodeFontBold));
        table.addCell(createCell("Discount %", unicodeFontBold));
        table.addCell(createCell("Tax Amount", unicodeFontBold));
        table.addCell(createCell("Amount", unicodeFontBold));
    }

    private PdfPCell createCell(String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        return cell;
    }

    private void addItemRow(PdfPTable table, Models.InvoiceItem item, int index) {
        table.addCell(createCell(String.valueOf(index), unicodeFont));
        table.addCell(createCell(item.getDescription() == null ? "" : item.getDescription(), unicodeFont));
        table.addCell(createCell(item.getHsnCode() == null ? "" : item.getHsnCode(), unicodeFont));
        table.addCell(createCell(item.getQuantity() == null ? "" : item.getQuantity().toString(), unicodeFont));
        table.addCell(createCell(item.getRate() == null ? "" : item.getRate().toString(), unicodeFont));
        table.addCell(createCell(item.getDiscountPercent() == null ? "" : item.getDiscountPercent().toString(), unicodeFont));
        BigDecimal taxAmount = item.getCgstAmount().add(item.getSgstAmount()).add(item.getIgstAmount());
        table.addCell(createCell(taxAmount == null ? "" : taxAmount.toString(), unicodeFont));
        table.addCell(createCell(item.getAmount() == null ? "" : item.getAmount().toString(), unicodeFont));
    }

    private void addTotals(Document document, Models.Invoice invoice) throws DocumentException {
        // We'll add a table for totals aligned to the right
        PdfPTable totalsTable = new PdfPTable(2);
        totalsTable.setWidthPercentage(30);
        totalsTable.setHorizontalAlignment(Element.ALIGN_RIGHT);
        totalsTable.setSpacingBefore(10f);

        addTotalsRow(totalsTable, "Taxable Amount:", invoice.getTaxableAmount(), unicodeFont);
        addTotalsRow(totalsTable, "CGST:", invoice.getCgstAmount(), unicodeFont);
        addTotalsRow(totalsTable, "SGST:", invoice.getSgstAmount(), unicodeFont);
        addTotalsRow(totalsTable, "IGST:", invoice.getIgstAmount(), unicodeFont);
        addTotalsRow(totalsTable, "Round Off:", invoice.getRoundOffAmount(), unicodeFont);
        addTotalsRow(totalsTable, "Total Amount:", invoice.getTotalAmount(), unicodeFontBold);

        document.add(totalsTable);
    }

    private void addTotalsRow(PdfPTable table, String label, BigDecimal amount, Font font) {
        table.addCell(createCell(label, font));
        table.addCell(createCell(amount == null ? "" : amount.toString(), font));
    }

    /**
     * Add custom fields block to the PDF.
     * @param document The PDF document
     * @param invoice The invoice containing custom fields
     */
    private void addCustomFieldsBlock(Document document, Models.Invoice invoice) {
        Object customFieldsObj = invoice.getCustomFields();
        if (customFieldsObj != null && customFieldsObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> customFields = (Map<String, Object>) customFieldsObj;
            if (!customFields.isEmpty()) {
                document.add(new Paragraph("Custom Fields:", unicodeFontBold));
                for (Map.Entry<String, Object> entry : customFields.entrySet()) {
                    String key = entry.getKey();
                    Object value = entry.getValue();
                    String valueStr = value != null ? value.toString() : "";
                    document.add(new Paragraph(key + ": " + valueStr, unicodeFont));
                }
                document.add(new Paragraph(" ")); // Empty line after custom fields
            }
        }
    }

    /**
     * Add grand total in words (Indian format) to the PDF.
     * @param document The PDF document
     * @param invoice The invoice containing the total amount
     */
    private void addGrandTotalInWords(Document document, Models.Invoice invoice) {
        BigDecimal totalAmount = invoice.getTotalAmount();
        if (totalAmount != null) {
            String totalInWords = convertToIndianWords(totalAmount);
            document.add(new Paragraph(" "));
            document.add(new Paragraph("Amount in Words: " + totalInWords + " Only", unicodeFontBold));
            document.add(new Paragraph(" ")); // Empty line
        }
    }

    /**
     * Convert a number to Indian words format (lakhs, crores).
     * @param number The number to convert
     * @return The number in words using Indian numbering system
     */
    private String convertToIndianWords(BigDecimal number) {
        // Extract the decimal part (paise)
        long amount = number.longValue();
        int decimalPart = number.multiply(new BigDecimal(100)).remainder(new BigDecimal(100)).intValue();

        if (amount == 0) {
            return "Zero";
        }

        String words = "";

        // Handle crores
        if (amount >= 10000000) {
            long crores = amount / 10000000;
            words += convertThreeDigitNumber((int) crores) + " Crore ";
            amount %= 10000000;
        }

        // Handle lakhs
        if (amount >= 100000) {
            long lakhs = amount / 100000;
            words += convertThreeDigitNumber((int) lakhs) + " Lakh ";
            amount %= 100000;
        }

        // Handle thousands
        if (amount >= 1000) {
            long thousands = amount / 1000;
            words += convertThreeDigitNumber((int) thousands) + " Thousand ";
            amount %= 1000;
        }

        // Handle hundreds
        if (amount >= 100) {
            long hundreds = amount / 100;
            words += convertThreeDigitNumber((int) hundreds) + " Hundred ";
            amount %= 100;
        }

        // Handle tens and units
        if (amount > 0) {
            if (!words.isEmpty()) {
                words += "and ";
            }
            words += convertThreeDigitNumber((int) amount);
        }

        // Add paise if any
        if (decimalPart > 0) {
            if (!words.isEmpty()) {
                words += " and ";
            }
            words += convertThreeDigitNumber(decimalPart) + " Paise";
        }

        return words.isEmpty() ? "Zero" : words;
    }

    /**
     * Convert a three-digit number to words.
     * @param number The three-digit number (0-999)
     * @return The number in words
     */
    private String convertThreeDigitNumber(int number) {
        String[] units = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten",
                         "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
        String[] tens = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

        if (number == 0) {
            return "";
        } else if (number < 20) {
            return units[number];
        } else if (number < 100) {
            return tens[number / 10] + (number % 10 != 0 ? " " + units[number % 10] : "");
        } else {
            return units[number / 100] + " Hundred" + (number % 100 != 0 ? " and " + convertThreeDigitNumber(number % 100) : "");
        }
    }
}