package com.splitwise.service;

import com.splitwise.dto.ExpenseDtos.CategoryBreakdown;
import com.splitwise.dto.ExpenseDtos.ExpenseResponse;
import com.splitwise.dto.ExpenseDtos.ExpenseShareResponse;
import com.splitwise.dto.ExpenseDtos.SettlementResponse;
import com.splitwise.dto.ExpenseDtos.SettlementSuggestion;
import com.splitwise.dto.ExportDtos.GroupSummary;
import com.splitwise.dto.ExportDtos.MemberTotals;
import com.splitwise.entity.Currency;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.SplitType;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GroupSummaryPdfRendererTest {

    private static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");
    private static final Instant T0 = Instant.parse("2026-11-01T18:45:00Z"); // 2 Nov 00:15 in Colombo

    private static ExpenseResponse expense(String id, String desc, String amount, ExpenseCategory cat,
                                           String payerId, String payerName, Instant at) {
        return new ExpenseResponse(id, "g1", desc, new BigDecimal(amount), SplitType.EQUAL, cat,
                payerId, payerName, at, false,
                List.of(new ExpenseShareResponse("a", "Alice", new BigDecimal(amount).divide(BigDecimal.valueOf(2))),
                        new ExpenseShareResponse("b", "Bob", new BigDecimal(amount).divide(BigDecimal.valueOf(2)))));
    }

    private static GroupSummary summary(List<ExpenseResponse> expenses, List<SettlementSuggestion> suggestions,
                                        List<SettlementResponse> settlements) {
        BigDecimal total = expenses.stream().map(ExpenseResponse::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new GroupSummary(
                "Goa Trip", Currency.INR, "₹", COLOMBO, T0, total,
                List.of(
                        new MemberTotals("a", "Alice", new BigDecimal("1200.00"), new BigDecimal("600.00"),
                                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("600.00")),
                        new MemberTotals("b", "Bob", BigDecimal.ZERO, new BigDecimal("600.00"),
                                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("-600.00"))),
                suggestions,
                expenses.isEmpty() ? List.of()
                        : List.of(new CategoryBreakdown(ExpenseCategory.FOOD, total, expenses.size())),
                expenses,
                settlements);
    }

    private static String text(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private static int pages(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        }
    }

    @Test
    void rendersEverySectionWithFormattedAmounts() throws IOException {
        byte[] pdf = GroupSummaryPdfRenderer.render(summary(
                List.of(expense("e1", "Beach shack dinner", "1200", ExpenseCategory.FOOD, "a", "Alice", T0)),
                List.of(new SettlementSuggestion("b", "Bob", "a", "Alice", new BigDecimal("600.00"))),
                List.of()));

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        String text = text(pdf);
        assertThat(text)
                .contains("Goa Trip")
                .contains("Balances")
                .contains("Suggested payments")
                .contains("Spending by category")
                .contains("Beach shack dinner")
                .contains("₹1,200.00")
                .contains("+₹600.00")
                .contains("-₹600.00")
                .contains("Food")
                .contains("100%")
                .contains("Split equally between 2 people")
                .contains("No settlements recorded yet.")
                .contains("Page 1");
    }

    @Test
    void datesUseTheRequestedZone() throws IOException {
        byte[] pdf = GroupSummaryPdfRenderer.render(summary(
                List.of(expense("e1", "Late snack", "100", ExpenseCategory.FOOD, "a", "Alice", T0)),
                List.of(), List.of()));
        // 18:45 UTC on 1 Nov is already 2 Nov in Colombo (UTC+5:30).
        assertThat(text(pdf)).contains("2 Nov 2026");
    }

    @Test
    void emptyGroupSaysSoInsteadOfDrawingEmptyTables() throws IOException {
        String text = text(GroupSummaryPdfRenderer.render(summary(List.of(), List.of(), List.of())));
        assertThat(text).contains("No expenses yet.").contains("Everyone is settled up.");
    }

    @Test
    void nonLatinNamesDoNotBreakRendering() throws IOException {
        List<ExpenseResponse> expenses = List.of(
                expense("e1", "කෑම", "500", ExpenseCategory.FOOD, "a", "සුනිල්", T0),
                expense("e2", "சாப்பாடு", "300", ExpenseCategory.FOOD, "b", "முருகன்", T0));
        byte[] pdf = GroupSummaryPdfRenderer.render(summary(expenses, List.of(), List.of()));
        assertThat(pdf.length).isGreaterThan(1000);
        assertThat(pages(pdf)).isEqualTo(1);
    }

    @Test
    void longExpenseListFlowsOntoMorePagesWithFooters() throws IOException {
        List<ExpenseResponse> expenses = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            expenses.add(expense("e" + i, "Expense " + i, "10", ExpenseCategory.OTHER, "a", "Alice", T0.plusSeconds(i)));
        }
        byte[] pdf = GroupSummaryPdfRenderer.render(summary(expenses, List.of(), List.of()));
        int pages = pages(pdf);
        assertThat(pages).isGreaterThan(1);
        assertThat(text(pdf)).contains("Page " + pages).contains("Expense 119");
    }

    @Test
    void percentAndCategoryHelpers() {
        assertThat(GroupSummaryPdfRenderer.percent(new BigDecimal("1"), new BigDecimal("3"))).isEqualTo("33%");
        assertThat(GroupSummaryPdfRenderer.percent(BigDecimal.ONE, BigDecimal.ZERO)).isEqualTo("—");
        assertThat(GroupSummaryPdfRenderer.categoryLabel(ExpenseCategory.HEALTHCARE)).isEqualTo("Healthcare");
        assertThat(GroupSummaryPdfRenderer.categoryLabel(null)).isEqualTo("Other");
    }
}
