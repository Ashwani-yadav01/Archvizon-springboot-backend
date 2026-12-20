package com.archvizon.service.impl;

import com.archvizon.entity.ChangeOrder;
import com.archvizon.entity.Project;
import com.archvizon.entity.Workspace;
import com.archvizon.service.interfaces.InvoiceService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class InvoiceServiceImpl implements InvoiceService {

    private static final Map<String, String> CURRENCY_PREFIX = Map.of(
        "INR", "INR ",
        "USD", "$",
        "EUR", "EUR ",
        "GBP", "GBP ",
        "AED", "AED "
    );

    private record PdfLine(String text, int size, boolean bold, int gap, int x) {}

    @Override
    public byte[] generateProjectInvoicePdf(Project project, List<ChangeOrder> changeOrders, Workspace workspace, String ownerName) {
        String studioName = "Archvizon Visualization Studio";
        if (workspace != null) {
            if (workspace.getBranding() != null && StringUtils.hasText(workspace.getBranding().getBrandName())) {
                studioName = workspace.getBranding().getBrandName();
            } else if (StringUtils.hasText(workspace.getName())) {
                studioName = workspace.getName();
            }
        }

        Project.Agreement agreement = project != null ? project.getAgreement() : null;
        String currency = agreement != null && StringUtils.hasText(agreement.getCurrency()) ? agreement.getCurrency() : "INR";
        double baseBudget = agreement != null && agreement.getBudget() != null ? agreement.getBudget() : 0.0;

        List<ChangeOrder> safeOrders = changeOrders != null ? changeOrders : List.of();
        List<ChangeOrder> approvedOrders = safeOrders.stream().filter(co -> "APPROVED".equals(co.getStatus())).toList();

        double approvedExtraTotal = approvedOrders.stream()
            .mapToDouble(co -> co.getAdditionalAmount() != null ? co.getAdditionalAmount() : 0.0)
            .sum();
        double paidExtraTotal = approvedOrders.stream()
            .filter(co -> "PAID".equals(co.getPaymentStatus()) || "WAIVED".equals(co.getPaymentStatus()))
            .mapToDouble(co -> co.getAdditionalAmount() != null ? co.getAdditionalAmount() : 0.0)
            .sum();
        double revisedTotal = baseBudget + approvedExtraTotal;
        double outstandingExtra = Math.max(0.0, approvedExtraTotal - paidExtraTotal);
        String invoiceDate = LocalDate.now(ZoneOffset.UTC).toString();

        String clientName = agreement != null && StringUtils.hasText(agreement.getClientName())
            ? agreement.getClientName()
            : (StringUtils.hasText(ownerName) ? ownerName : "Client");
        String projectName = project != null && StringUtils.hasText(project.getName()) ? project.getName() : "Project";
        String projectCode = project != null && StringUtils.hasText(project.getProjectCode()) ? project.getProjectCode() : "N/A";
        String projectStatus = project != null && StringUtils.hasText(project.getStatus()) ? project.getStatus() : "ACTIVE";
        boolean clientAccepted = agreement != null && Boolean.TRUE.equals(agreement.getClientAccepted());

        List<PdfLine> lines = new ArrayList<>();
        lines.add(new PdfLine(studioName, 18, true, 22, 48));
        lines.add(new PdfLine("PROJECT COMMERCIAL SUMMARY & INVOICE", 10, true, 24, 48));
        lines.add(new PdfLine("Project: " + projectName + " (" + projectCode + ")", 10, false, 16, 48));
        lines.add(new PdfLine("Client: " + clientName, 10, false, 16, 48));
        lines.add(new PdfLine("Invoice Date: " + invoiceDate + "   |   Status: " + projectStatus, 10, false, 26, 48));
        lines.add(new PdfLine("LINE ITEMS", 11, true, 18, 48));
        lines.add(new PdfLine(
            "1. Base Scope Agreement (" + (clientAccepted ? "ACCEPTED" : "AGREED") + "): " + formatCurrency(baseBudget, currency),
            10, false, 18, 48
        ));

        for (int i = 0; i < approvedOrders.size(); i++) {
            ChangeOrder co = approvedOrders.get(i);
            String coCurrency = StringUtils.hasText(co.getCurrency()) ? co.getCurrency() : currency;
            String payStatus = StringUtils.hasText(co.getPaymentStatus()) ? co.getPaymentStatus() : "UNPAID";
            double amt = co.getAdditionalAmount() != null ? co.getAdditionalAmount() : 0.0;
            lines.add(new PdfLine(
                (i + 2) + ". Change Order - " + co.getTitle() + " [" + payStatus + "]: " + formatCurrency(amt, coCurrency),
                10, false, 16, 48
            ));
        }

        lines.add(new PdfLine("--------------------------------------------------------------------", 10, false, 18, 48));
        lines.add(new PdfLine("Revised Project Total: " + formatCurrency(revisedTotal, currency), 11, true, 18, 48));
        lines.add(new PdfLine("Approved Change Orders Paid: " + formatCurrency(paidExtraTotal, currency), 10, false, 16, 48));
        lines.add(new PdfLine("Change Orders Balance Due: " + formatCurrency(outstandingExtra, currency), 10, true, 28, 48));
        lines.add(new PdfLine("Generated by Archvizon Visualization Platform", 8, false, 14, 48));

        return buildPdfFromLines(lines);
    }

    private String formatCurrency(double amount, String currency) {
        String prefix = CURRENCY_PREFIX.getOrDefault(currency, currency + " ");
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"));
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return prefix + nf.format(amount);
    }

    private String escapePdfText(String text) {
        if (text == null) return "";
        return text
            .replaceAll("[^\\x20-\\x7E]", " ")
            .replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)");
    }

    private byte[] buildPdfFromLines(List<PdfLine> lines) {
        List<String> ops = new ArrayList<>();
        ops.add("BT");
        int y = 760;
        for (PdfLine item : lines) {
            if (y < 60) break;
            String font = item.bold() ? "/F2" : "/F1";
            ops.add(font + " " + item.size() + " Tf");
            ops.add("1 0 0 1 " + item.x() + " " + y + " Tm");
            ops.add("(" + escapePdfText(item.text()) + ") Tj");
            y -= item.gap();
        }
        ops.add("ET");

        String streamContent = String.join("\n", ops);
        int streamBytes = streamContent.getBytes(StandardCharsets.UTF_8).length;

        List<String> objects = List.of(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>\nendobj\n",
            "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n",
            "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n",
            "6 0 obj\n<< /Length " + streamBytes + " >>\nstream\n" + streamContent + "\nendstream\nendobj\n"
        );

        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);
        for (String obj : objects) {
            offsets.add(pdf.toString().getBytes(StandardCharsets.UTF_8).length);
            pdf.append(obj);
        }

        int xrefPos = pdf.toString().getBytes(StandardCharsets.UTF_8).length;
        pdf.append("xref\n0 ").append(objects.size() + 1).append("\n0000000000 65535 f \n");
        for (int i = 1; i < offsets.size(); i++) {
            pdf.append(String.format("%010d 00000 n \n", offsets.get(i)));
        }
        pdf.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
            .append(xrefPos).append("\n%%EOF\n");

        return pdf.toString().getBytes(StandardCharsets.UTF_8);
    }
}
