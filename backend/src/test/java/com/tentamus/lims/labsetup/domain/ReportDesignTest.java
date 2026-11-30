package com.tentamus.lims.labsetup.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.tentamus.lims.core.web.RuleException;
import com.tentamus.lims.invoicing.service.InvoiceDocument;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The report designer's rules (migration 074): the page as rows of blocks, approval, taking a shared template from a lab. */
class ReportDesignTest {
    private static String refusal(Runnable r) {
        try { r.run(); } catch (RuleException e) { return e.getMessage(); }
        return null;
    }

    private static Map<String, Object> cell(String type, String width, String align) {
        return new LinkedHashMap<>(Map.of("type", type, "width", width, "align", align));
    }

    private static Map<String, Object> row(Map<?, ?>... cells) { return new LinkedHashMap<>(Map.of("cells", new ArrayList<>(List.of(cells)), "line_below", false)); }

    /** The standard COA with its rows replaced. */
    private static Map<String, Object> coaWith(List<Object> rows) {
        Map<String, Object> d = new HashMap<>(ReportDesign.defaults("COA"));
        d.put("rows", rows);
        return d;
    }

    /** The standard COA's rows (a deep enough copy to change). */
    private static List<Object> standardRows() {
        List<Object> out = new ArrayList<>();
        for (Object r : ReportDesign.rows(ReportDesign.defaults("COA"))) {
            List<Object> cells = new ArrayList<>();
            for (Map<String, Object> c : ReportDesign.cells(r)) cells.add(new LinkedHashMap<>(c));
            out.add(new LinkedHashMap<>(Map.of("cells", cells, "line_below", false)));
        }
        return out;
    }

    /** The row holding a block of this type. */
    private static Object rowOf(List<Object> rows, String type) {
        return rows.stream().filter(r -> ReportDesign.cells(r).stream().anyMatch(c -> type.equals(c.get("type")))).findFirst().orElseThrow();
    }

    @Test
    void theStandardDesignsPass() {
        assertNull(refusal(() -> ReportDesign.check("COA", ReportDesign.defaults("COA"))));
        assertNull(refusal(() -> ReportDesign.check("Invoice", ReportDesign.defaults("Invoice"))));
    }

    @Test
    void olderDesignsKeepTheirSettingsOnTheStandardRows() {
        Map<String, Object> d = ReportDesign.normalize("COA", Map.of("layout", "COA with 2 photos", "options", Map.of("show_loq", false, "title", "Short COA")));
        assertEquals("Short COA", d.get("title"));
        assertEquals(2, ReportDesign.photoCount(d));
        assertNull(refusal(() -> ReportDesign.check("COA", d)));
        // the first 074 designer: stacked blocks, a hidden logo and a text block
        Map<String, Object> stacked = ReportDesign.normalize("COA", Map.of("header", Map.of("show_logo", false),
            "blocks", List.of(Map.of("type", "tests", "show_method", false), Map.of("type", "text", "text", "Hello"))));
        assertTrue(ReportDesign.rows(stacked).stream().flatMap(r -> ReportDesign.cells(r).stream()).noneMatch(c -> "logo".equals(c.get("type"))));
        assertTrue(ReportDesign.rows(stacked).stream().flatMap(r -> ReportDesign.cells(r).stream()).anyMatch(c -> "Hello".equals(c.get("text"))));
        assertNull(refusal(() -> ReportDesign.check("COA", stacked)));
        assertEquals(ReportDesign.defaults("COA"), ReportDesign.normalize("COA", null));
    }

    @Test
    void blocksMoveBetweenRows() {
        List<Object> rows = standardRows();
        // the logo on its own row, centred; the title beside the lab name, half and half
        Map<String, Object> logo = ReportDesign.cells(rows.get(0)).remove(0);
        logo.put("align", "center");
        logo.put("width", "1");
        for (Map<String, Object> c : ReportDesign.cells(rows.get(0))) c.put("width", "1/2");
        rows.add(0, row(logo));
        assertNull(refusal(() -> ReportDesign.check("COA", coaWith(rows))));
    }

    @Test
    void theRowsKeepThePageSafe() {
        List<Object> tooWide = standardRows();
        ReportDesign.cells(rowOf(tooWide, "client")).get(0).put("width", "2/3");
        assertEquals("Row 3 is wider than the page: its blocks add up to more than the whole row", refusal(() -> ReportDesign.check("COA", coaWith(tooWide))));

        List<Object> testsBeside = standardRows();
        ReportDesign.cells(rowOf(testsBeside, "tests")).get(0).put("width", "1/2");
        assertEquals("Test results fills its row alone, at full width", refusal(() -> ReportDesign.check("COA", coaWith(testsBeside))));

        List<Object> signFirst = standardRows();
        signFirst.add(0, signFirst.remove(signFirst.size() - 1));
        assertEquals("The notes, statement, signature and verification come after the test results", refusal(() -> ReportDesign.check("COA", coaWith(signFirst))));

        List<Object> noVerify = standardRows();
        ReportDesign.cells(noVerify.get(noVerify.size() - 1)).remove(1);
        assertEquals("The design needs exactly one Verification and QR code block", refusal(() -> ReportDesign.check("COA", coaWith(noVerify))));

        List<Object> four = standardRows();
        ReportDesign.cells(rowOf(four, "client")).add(cell("text", "1/3", "left"));
        ReportDesign.cells(rowOf(four, "client")).add(cell("text", "1/3", "left"));
        assertEquals("Row 3 has more than 3 blocks", refusal(() -> ReportDesign.check("COA", coaWith(four))));
    }

    @Test
    void nothingOutsideTheFixedChoices() {
        Map<String, Object> d = new HashMap<>(ReportDesign.defaults("COA"));
        d.put("html", "<script>alert(1)</script>");
        assertEquals("Unknown design setting \"html\"", refusal(() -> ReportDesign.check("COA", d)));
        Map<String, Object> white = new HashMap<>(ReportDesign.defaults("COA"));
        white.put("theme", Map.of("font", "Sans serif", "size", 10, "accent", "#ffffff"));
        assertEquals("Pick an accent colour from the list", refusal(() -> ReportDesign.check("COA", white)));
        List<Object> iframe = standardRows();
        iframe.add(3, row(cell("iframe", "1", "left")));
        assertEquals("Unknown block \"iframe\"", refusal(() -> ReportDesign.check("COA", coaWith(iframe))));
        List<Object> styled = standardRows();
        ReportDesign.cells(rowOf(styled, "client")).get(0).put("style", "color:white");
        assertEquals("Client: unknown setting \"style\"", refusal(() -> ReportDesign.check("COA", coaWith(styled))));
        List<Object> hideLot = standardRows();
        ReportDesign.cells(rowOf(hideLot, "sample")).get(1).put("fields", Map.of("lot", false));
        assertEquals("Unknown field \"lot\"", refusal(() -> ReportDesign.check("COA", coaWith(hideLot))));
        List<Object> crooked = standardRows();
        ReportDesign.cells(rowOf(crooked, "client")).get(0).put("width", "3/4");
        assertEquals("Client: the width is a third, half, two thirds or the whole row", refusal(() -> ReportDesign.check("COA", coaWith(crooked))));
    }

    @Test
    void approvalIsNeverByAnAuthor() {
        assertNull(refusal(() -> ReportTemplate.checkApproval("Draft", "qa", Set.of("designer"), false)));
        assertEquals("You worked on this version: someone else approves it", refusal(() -> ReportTemplate.checkApproval("Draft", "designer", Set.of("designer"), false)));
        assertNull(refusal(() -> ReportTemplate.checkApproval("Draft", "admin", Set.of("admin"), true)));
        assertEquals("Only a draft version can be approved", refusal(() -> ReportTemplate.checkApproval("Effective", "qa", Set.of("designer"), false)));
        assertEquals("Only a draft version can be approved", refusal(() -> ReportTemplate.checkApproval("Effective", "admin", Set.of("admin"), true)));
    }

    @Test
    void aLabStillUsingASharedTemplateKeepsIt() {
        assertNull(refusal(() -> ReportTemplate.checkWithdraw(false, List.of())));
        assertEquals("The lab still uses this template (it is the lab's default; these tests print with it: HM-01 v2). Change those first",
            refusal(() -> ReportTemplate.checkWithdraw(true, List.of("HM-01 v2"))));
    }

    @Test
    void theInvoiceFollowsItsDesign() {
        Map<String, Object> inv = new HashMap<>(Map.of("status", "Issued", "kind", "Invoice", "invoice_number", "INV-CFL-000001", "site_name", "Lab", "order_code", "LO-1",
            "legal_name", "Client", "total", 10, "list_total", 10, "discount_total", 0, "rush_total", 0));
        Map<String, Object> d = new HashMap<>(ReportDesign.defaults("Invoice"));
        d.put("title", "Tax invoice");
        d.put("show_list_price", false);
        d.put("company_line", "Example Group");
        // the totals moved up beside the order, the terms dropped
        List<Object> rows = new ArrayList<>(List.of(
            row(cell("brand", "1/2", "left"), cell("title", "1/2", "right")),
            row(cell("bill_to", "1/3", "left"), cell("order", "1/3", "left"), cell("totals", "1/3", "right")),
            row(cell("lines", "1", "left")),
            row(cell("payment", "1", "left"))));
        d.put("rows", rows);
        assertNull(refusal(() -> ReportDesign.check("Invoice", d)));
        String h = InvoiceDocument.html(new InvoiceDocument.Data(inv, List.of()), false, null, d);
        assertTrue(h.contains("<h1>Tax invoice</h1>"));
        assertFalse(h.contains("List price</th>"));
        assertFalse(h.contains("<b>Terms</b>"));
        assertTrue(h.contains("Example Group"));
        assertTrue(h.indexOf("Total due") < h.indexOf("<table>"), "the totals print before the lines");
        assertTrue(InvoiceDocument.html(new InvoiceDocument.Data(inv, List.of()), false, null).contains("List price</th>"));
    }
}
