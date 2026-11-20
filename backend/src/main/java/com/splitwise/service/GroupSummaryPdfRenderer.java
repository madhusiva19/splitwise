package com.splitwise.service;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.FontSelector;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import com.splitwise.dto.ExpenseDtos.CategoryBreakdown;
import com.splitwise.dto.ExpenseDtos.ExpenseResponse;
import com.splitwise.dto.ExpenseDtos.SettlementResponse;
import com.splitwise.dto.ExpenseDtos.SettlementSuggestion;
import com.splitwise.dto.ExportDtos.GroupSummary;
import com.splitwise.dto.ExportDtos.MemberTotals;
import com.splitwise.entity.ExpenseCategory;
import com.splitwise.entity.SplitType;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Renders a {@link GroupSummary} as an A4 PDF. A pure function of its input — no database, no
 * Spring context — so it is cheap to test.
 *
 * <p>Text goes through a {@link FontSelector} that falls back from Noto Sans (Latin, currency
 * symbols) to Noto Sans Sinhala and Noto Sans Tamil, so member names and descriptions in those
 * scripts render instead of disappearing. All fonts are embedded from {@code resources/fonts}.
 */
public final class GroupSummaryPdfRenderer {

    public static final String APP_NAME = "Splitwise";

    private static final Color INK = new Color(0x22, 0x26, 0x1F);
    private static final Color MUTED = new Color(0x6B, 0x6F, 0x66);
    private static final Color PRIMARY = new Color(0x2F, 0x6F, 0x4E);
    private static final Color NEGATIVE = new Color(0xB3, 0x49, 0x2F);
    private static final Color RULE = new Color(0xD8, 0xD0, 0xBC);
    private static final Color HEADER_BG = new Color(0xF3, 0xEE, 0xE2);

    private static final BigDecimal SETTLED_EPSILON = new BigDecimal("0.005");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm z", Locale.ENGLISH);

    private final GroupSummary summary;
    private final Fonts fonts;

    private GroupSummaryPdfRenderer(GroupSummary summary) {
        this.summary = summary;
        this.fonts = Fonts.load();
    }

    public static byte[] render(GroupSummary summary) {
        return new GroupSummaryPdfRenderer(summary).render();
    }

    private byte[] render() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 40, 40, 44, 52);
        try {
            PdfWriter writer = PdfWriter.getInstance(doc, out);
            writer.setPageEvent(new Footer());
            doc.addTitle(summary.groupName() + " — group summary");
            doc.addCreator(APP_NAME);
            doc.open();

            addHeader(doc);
            addOverview(doc);
            addBalances(doc);
            addSuggestions(doc);
            addCategories(doc);
            addExpenses(doc);
            addSettlements(doc);

            doc.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("Failed to render group summary PDF", e);
        }
        return out.toByteArray();
    }

    // ---- sections -------------------------------------------------------------------------

    private void addHeader(Document doc) {
        Paragraph brand = new Paragraph(fonts.text(APP_NAME.toUpperCase(Locale.ROOT), 9, true, PRIMARY));
        doc.add(brand);

        Paragraph title = new Paragraph(fonts.text(summary.groupName(), 22, true, INK));
        title.setLeading(28);
        title.setSpacingBefore(4);
        doc.add(title);

        String generated = DATE_TIME.format(summary.generatedAt().atZone(summary.zone()));
        Paragraph sub = new Paragraph(fonts.text(
                "Group summary · " + summary.currency().name() + " · generated " + generated, 9, false, MUTED));
        sub.setLeading(14);
        sub.setSpacingAfter(14);
        doc.add(sub);
    }

    private void addOverview(Document doc) {
        PdfPTable stats = new PdfPTable(3);
        stats.setWidthPercentage(100);
        stats.addCell(statCell("Total spent", money(summary.totalSpent())));
        stats.addCell(statCell("Expenses", String.valueOf(summary.expenses().size())));
        stats.addCell(statCell("Members", String.valueOf(summary.members().size())));
        stats.setSpacingAfter(8);
        doc.add(stats);
    }

    private void addBalances(Document doc) {
        sectionTitle(doc, "Balances");
        if (summary.members().isEmpty()) {
            doc.add(note("No members."));
            return;
        }
        PdfPTable t = table(new float[]{3.2f, 2, 2, 2, 2, 2.2f},
                "Member", "Paid", "Share", "Settled out", "Settled in", "Net");
        for (MemberTotals m : summary.members()) {
            t.addCell(cell(m.name(), false));
            t.addCell(amountCell(m.paid()));
            t.addCell(amountCell(m.share()));
            t.addCell(amountCell(m.settlementsPaid()));
            t.addCell(amountCell(m.settlementsReceived()));
            t.addCell(netCell(m.net()));
        }
        doc.add(t);
        doc.add(note("Net = paid − share + settled out − settled in. Positive means the member is owed money."));
    }

    private void addSuggestions(Document doc) {
        sectionTitle(doc, "Suggested payments");
        List<SettlementSuggestion> suggestions = summary.suggestions();
        if (suggestions.isEmpty()) {
            doc.add(note("Everyone is settled up."));
            return;
        }
        PdfPTable t = table(new float[]{4, 4, 2.4f}, "From", "To", "Amount");
        for (SettlementSuggestion s : suggestions) {
            t.addCell(cell(s.fromUserName(), false));
            t.addCell(cell(s.toUserName(), false));
            t.addCell(amountCell(s.amount()));
        }
        doc.add(t);
        doc.add(note(suggestions.size() + (suggestions.size() == 1 ? " payment" : " payments")
                + " settle every balance in the group."));
    }

    private void addCategories(Document doc) {
        sectionTitle(doc, "Spending by category");
        if (summary.categories().isEmpty()) {
            doc.add(note("No expenses yet."));
            return;
        }
        PdfPTable t = table(new float[]{4, 1.6f, 2.4f, 1.6f}, "Category", "Expenses", "Amount", "Share");
        BigDecimal total = summary.totalSpent();
        for (CategoryBreakdown c : summary.categories()) {
            t.addCell(cell(categoryLabel(c.category()), false));
            t.addCell(rightCell(String.valueOf(c.expenseCount())));
            t.addCell(amountCell(c.totalAmount()));
            t.addCell(rightCell(percent(c.totalAmount(), total)));
        }
        doc.add(t);
    }

    private void addExpenses(Document doc) {
        sectionTitle(doc, "Expenses");
        if (summary.expenses().isEmpty()) {
            doc.add(note("No expenses yet."));
            return;
        }
        PdfPTable t = table(new float[]{1.9f, 4.4f, 2, 2.6f, 2.2f}, "Date", "Description", "Category", "Paid by", "Amount");
        for (ExpenseResponse e : summary.expenses()) {
            t.addCell(cell(DATE.format(e.createdAt().atZone(summary.zone())), false));
            // One phrase with a line break, so the description's first line lines up with the
            // other cells in the row (composite cells add their own top leading).
            Phrase descText = fonts.text(e.description(), 9, false, INK);
            descText.add(Chunk.NEWLINE);
            descText.addAll(fonts.text(splitLabel(e), 7.5f, false, MUTED));
            PdfPCell desc = new PdfPCell(descText);
            styleBodyCell(desc);
            desc.setLeading(0, 1.45f);
            t.addCell(desc);
            t.addCell(cell(categoryLabel(e.category()), false));
            t.addCell(cell(e.paidByName(), false));
            t.addCell(amountCell(e.amount()));
        }
        doc.add(t);
    }

    private void addSettlements(Document doc) {
        sectionTitle(doc, "Recorded settlements");
        if (summary.settlements().isEmpty()) {
            doc.add(note("No settlements recorded yet."));
            return;
        }
        PdfPTable t = table(new float[]{2, 3.6f, 3.6f, 2.4f}, "Date", "From", "To", "Amount");
        for (SettlementResponse s : summary.settlements()) {
            t.addCell(cell(DATE.format(s.settledAt().atZone(summary.zone())), false));
            t.addCell(cell(s.fromUserName(), false));
            t.addCell(cell(s.toUserName(), false));
            t.addCell(amountCell(s.amount()));
        }
        doc.add(t);
    }

    // ---- building blocks ------------------------------------------------------------------

    private void sectionTitle(Document doc, String text) {
        Paragraph p = new Paragraph(fonts.text(text, 12, true, INK));
        p.setSpacingBefore(16);
        p.setSpacingAfter(6);
        doc.add(p);
    }

    private Paragraph note(String text) {
        Paragraph p = new Paragraph(fonts.text(text, 8, false, MUTED));
        p.setSpacingBefore(4);
        return p;
    }

    private PdfPTable table(float[] widths, String... headers) {
        PdfPTable t = new PdfPTable(widths);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        t.setSplitLate(false);
        for (int i = 0; i < headers.length; i++) {
            PdfPCell h = new PdfPCell(fonts.text(headers[i], 8, true, MUTED));
            h.setBackgroundColor(HEADER_BG);
            h.setBorder(Rectangle.BOTTOM);
            h.setBorderColor(RULE);
            h.setPaddingTop(5);
            h.setPaddingBottom(6);
            h.setPaddingLeft(6);
            h.setPaddingRight(6);
            // Text columns left, numeric columns (everything after the first that isn't text) right.
            h.setHorizontalAlignment(i == 0 || isTextHeader(headers[i]) ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            t.addCell(h);
        }
        return t;
    }

    private static boolean isTextHeader(String header) {
        return switch (header) {
            case "Description", "Category", "Paid by", "From", "To", "Date", "Member" -> true;
            default -> false;
        };
    }

    private PdfPCell statCell(String label, String value) {
        PdfPCell c = new PdfPCell();
        c.setBorder(Rectangle.BOX);
        c.setBorderColor(RULE);
        c.setPadding(10);
        c.addElement(new Paragraph(fonts.text(label.toUpperCase(Locale.ROOT), 7.5f, true, MUTED)));
        Paragraph v = new Paragraph(fonts.text(value, 15, true, INK));
        v.setSpacingBefore(2);
        c.addElement(v);
        return c;
    }

    private PdfPCell cell(String text, boolean bold) {
        PdfPCell c = new PdfPCell(fonts.text(text == null ? "" : text, 9, bold, INK));
        styleBodyCell(c);
        return c;
    }

    private PdfPCell rightCell(String text) {
        PdfPCell c = cell(text, false);
        c.setHorizontalAlignment(Element.ALIGN_RIGHT);
        return c;
    }

    private PdfPCell amountCell(BigDecimal amount) {
        return rightCell(money(amount));
    }

    private PdfPCell netCell(BigDecimal net) {
        boolean settled = net.abs().compareTo(SETTLED_EPSILON) < 0;
        Color color = settled ? MUTED : net.signum() > 0 ? PRIMARY : NEGATIVE;
        String text = settled ? "settled" : (net.signum() > 0 ? "+" : "") + money(net);
        PdfPCell c = new PdfPCell(fonts.text(text, 9, true, color));
        styleBodyCell(c);
        c.setHorizontalAlignment(Element.ALIGN_RIGHT);
        return c;
    }

    private static void styleBodyCell(PdfPCell c) {
        c.setBorder(Rectangle.BOTTOM);
        c.setBorderColor(RULE);
        c.setPaddingTop(5);
        c.setPaddingBottom(6);
        c.setPaddingLeft(6);
        c.setPaddingRight(6);
        c.setVerticalAlignment(Element.ALIGN_TOP);
    }

    // ---- formatting -----------------------------------------------------------------------

    String money(BigDecimal amount) {
        DecimalFormat f = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ENGLISH));
        BigDecimal v = amount == null ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP);
        String sign = v.signum() < 0 ? "-" : "";
        return sign + summary.currencySymbol() + f.format(v.abs());
    }

    static String percent(BigDecimal part, BigDecimal total) {
        if (total == null || total.signum() == 0) return "—";
        return part.multiply(BigDecimal.valueOf(100)).divide(total, 0, RoundingMode.HALF_UP) + "%";
    }

    static String categoryLabel(ExpenseCategory category) {
        if (category == null) return "Other";
        String name = category.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String splitLabel(ExpenseResponse e) {
        int n = e.shares().size();
        String people = n + (n == 1 ? " person" : " people");
        SplitType type = e.splitType();
        return switch (type) {
            case EQUAL -> "Split equally between " + people;
            case EXACT -> "Exact amounts, " + people;
            case PERCENTAGE -> "Split by percentage, " + people;
            case WEIGHTED -> "Split by weight, " + people;
        };
    }

    // ---- page footer ----------------------------------------------------------------------

    private class Footer extends PdfPageEventHelper {
        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            Phrase left = fonts.text(APP_NAME + " · " + summary.groupName(), 7.5f, false, MUTED);
            Phrase right = fonts.text("Page " + writer.getPageNumber(), 7.5f, false, MUTED);
            float y = document.bottom() - 24;
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_LEFT, left, document.left(), y, 0);
            ColumnText.showTextAligned(writer.getDirectContent(), Element.ALIGN_RIGHT, right, document.right(), y, 0);
        }
    }

    // ---- fonts ----------------------------------------------------------------------------

    /** Embedded Noto fonts, loaded once per JVM. */
    private record Fonts(BaseFont[] regular, BaseFont[] bold) {

        private static volatile Fonts instance;

        static Fonts load() {
            Fonts f = instance;
            if (f == null) {
                synchronized (Fonts.class) {
                    f = instance;
                    if (f == null) {
                        f = new Fonts(
                                new BaseFont[]{
                                        base("NotoSans-Regular.ttf"),
                                        base("NotoSansSinhala-Regular.ttf"),
                                        base("NotoSansTamil-Regular.ttf")},
                                new BaseFont[]{
                                        base("NotoSans-Bold.ttf"),
                                        base("NotoSansSinhala-Bold.ttf"),
                                        base("NotoSansTamil-Bold.ttf")});
                        instance = f;
                    }
                }
            }
            return f;
        }

        private static BaseFont base(String file) {
            try (InputStream in = GroupSummaryPdfRenderer.class.getResourceAsStream("/fonts/" + file)) {
                if (in == null) throw new IllegalStateException("Missing font resource: /fonts/" + file);
                byte[] bytes = in.readAllBytes();
                return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, bytes, null);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to load font " + file, e);
            }
        }

        Phrase text(String s, float size, boolean isBold, Color color) {
            FontSelector selector = new FontSelector();
            int style = Font.NORMAL;
            for (BaseFont bf : isBold ? bold : regular) {
                selector.addFont(new Font(bf, size, style, color));
            }
            Phrase p = selector.process(s == null ? "" : s);
            // FontSelector drops characters no font covers; an empty phrase still needs a
            // height, or table rows collapse.
            if (p.isEmpty()) p.add(new Chunk(" ", new Font(regular[0], size, style, color)));
            return p;
        }
    }
}
