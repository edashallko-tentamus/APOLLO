package com.tentamus.lims.invoicing.service;

import static com.tentamus.lims.core.documents.Html.num;
import static com.tentamus.lims.core.documents.Html.text;

import com.tentamus.lims.core.db.Db;
import com.tentamus.lims.core.documents.Html;
import com.tentamus.lims.core.documents.JasperTemplates;
import com.tentamus.lims.core.excel.Js;
import com.tentamus.lims.core.web.RuleException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.sf.jasperreports.engine.JasperPrint;

/**
 * An invoice or credit note drawn by an uploaded Jasper template (2026-11-24): the invoice as parameters, its lines as
 * rows, every amount already formatted. The number, the total and every line's test and amount must be visible, or
 * the invoice is not made.
 */
public final class InvoiceJasper {
    private InvoiceJasper() {}

    public static final List<String> PARAMETERS = List.of("lab_name", "company_line", "lab_address", "doc_title", "number", "invoice_date", "due_text",
        "bill_to_name", "bill_to_address", "order_code", "po_number", "terms", "reason", "list_total", "discount_total", "rush_total", "total",
        "total_label", "note", "payment_text", "banner");
    public static final List<String> FIELDS = List.of("sample_code", "client_sample_id", "test_name", "line_note", "retest", "date", "list_price",
        "discount", "price", "rush", "rush_tier", "amount");
    public static final JasperTemplates.Contract CONTRACT = new JasperTemplates.Contract(Set.copyOf(PARAMETERS), Set.of(), Set.copyOf(FIELDS));

    /** Draws the invoice; refuses when anything it must show is missing or hidden. */
    public static byte[] pdf(Db db, InvoiceDocument.Data data, Map<String, Object> design, boolean preview, InvoiceDocument.Corrected corrected, String companyLine) {
        JasperTemplates.Stored f = JasperTemplates.stored(db, design.get("document_id"));
        return pdf(f.content(), f.sha256(), data, preview, corrected, companyLine);
    }

    public static byte[] pdf(byte[] jrxml, String sha256, InvoiceDocument.Data data, boolean preview, InvoiceDocument.Corrected corrected, String companyLine) {
        JasperPrint print = print(jrxml, sha256, data, preview, corrected, companyLine);
        List<String> problems = JasperTemplates.check(print, expected(data));
        if (!problems.isEmpty()) throw new RuleException("The invoice template does not show everything it must: " + String.join("; ", problems));
        return JasperTemplates.pdf(print);
    }

    public static JasperPrint print(byte[] jrxml, String sha256, InvoiceDocument.Data data, boolean preview, InvoiceDocument.Corrected corrected, String companyLine) {
        return JasperTemplates.fill(JasperTemplates.compile(jrxml, sha256), parameters(data, preview, corrected, companyLine), rows(data));
    }

    /** What must be readable: the number (or draft code), the total, and each line's test and amount. */
    public static List<String> expected(InvoiceDocument.Data data) {
        Map<String, Object> inv = data.inv();
        List<String> out = new ArrayList<>();
        out.add("Draft".equals(inv.get("status")) ? text(inv.get("draft_code")) : text(inv.get("invoice_number")));
        out.add(InvoiceDocument.money(inv.get("total")));
        for (Map<String, ?> r : rows(data)) { out.add((String) r.get("test_name")); out.add((String) r.get("amount")); }
        return out;
    }

    public static Map<String, Object> parameters(InvoiceDocument.Data data, boolean preview, InvoiceDocument.Corrected corrected, String companyLine) {
        Map<String, Object> inv = data.inv();
        boolean credit = "Credit note".equals(inv.get("kind"));
        boolean draft = "Draft".equals(inv.get("status"));
        Object terms = inv.get("payment_terms_days") != null ? inv.get("payment_terms_days") : inv.get("client_terms");
        boolean charges = data.lines().stream().anyMatch(l -> Js.truthy(l.get("order_charge_id"))), retests = data.lines().stream().anyMatch(l -> Js.truthy(l.get("retest_of_id")));
        List<String> banners = new ArrayList<>();
        if (preview || draft) banners.add("DRAFT: not issued. This is a preview for checking; the invoice number and date are given when it is issued.");
        if (corrected != null) banners.add("CORRECTED COPY (" + dOnly(corrected.at()) + "): the PO number has changed from " + (Js.truthy(corrected.oldValue()) ? text(corrected.oldValue()) : "none")
            + " to " + (Js.truthy(corrected.newValue()) ? text(corrected.newValue()) : "none") + ". Nothing else on this invoice has changed.");
        if (Js.truthy(inv.get("catchup"))) banners.add("Catch-up invoice: work completed before invoicing moved into LIMS3, dated the Friday of the week its report was issued. Not sent to the client.");
        Object billAddr = Js.truthy(inv.get("bill_to_address")) ? inv.get("bill_to_address") : inv.get("billing_address");
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("lab_name", text(inv.get("site_name")));
        p.put("company_line", companyLine == null ? "" : companyLine);
        p.put("lab_address", Js.truthy(inv.get("site_address")) ? text(inv.get("site_address")) : "");
        p.put("doc_title", credit ? "Credit note" : "Invoice");
        p.put("number", draft ? text(inv.get("draft_code")) + " (draft)" : text(inv.get("invoice_number")));
        p.put("invoice_date", Js.truthy(inv.get("invoice_date")) ? dOnly(inv.get("invoice_date")) : "when issued");
        p.put("due_text", credit ? "Credits invoice " + text(Js.orBlank(inv.get("credits_number"))) + (Js.truthy(inv.get("credits_date")) ? " of " + dOnly(inv.get("credits_date")) : "")
            : "Due: " + (Js.truthy(inv.get("due_date")) ? dOnly(inv.get("due_date")) : "net " + text(terms) + " days from the invoice date"));
        p.put("bill_to_name", text(Js.truthy(inv.get("bill_to_name")) ? inv.get("bill_to_name") : inv.get("legal_name")));
        p.put("bill_to_address", Js.truthy(billAddr) ? text(billAddr) : "");
        p.put("order_code", text(inv.get("order_code")));
        p.put("po_number", Js.truthy(inv.get("po_number")) ? text(inv.get("po_number")) : "");
        p.put("terms", credit ? "" : num(terms) == 0 ? "Due on receipt" : "Net " + text(terms) + " days");
        p.put("reason", credit && Js.truthy(inv.get("reason")) ? text(inv.get("reason")) : "");
        p.put("list_total", InvoiceDocument.money(inv.get("list_total")));
        p.put("discount_total", InvoiceDocument.money(-num(inv.get("discount_total"))));
        p.put("rush_total", InvoiceDocument.money(inv.get("rush_total")));
        p.put("total", InvoiceDocument.money(inv.get("total")));
        p.put("total_label", credit ? "Total credited" : "Total due");
        p.put("note", Js.truthy(inv.get("note")) ? text(inv.get("note")) : "");
        p.put("payment_text", (credit ? "This credit note reduces the amount owed on the invoice named above." : "Payment. "
            + (Js.truthy(inv.get("invoice_remit_to")) ? text(inv.get("invoice_remit_to")) : "Please quote the invoice number with your payment. Payment details are available from our accounts team."))
            + " Prices are in USD per sample and test, as quoted. Work is invoiced once its report has been issued" + (charges ? "; kits, shipping and other charges when they are added" : "") + "."
            + (retests ? " Retests are listed with the test they repeat; a retest ordered by the laboratory for its own investigation is not charged." : ""));
        p.put("banner", String.join("\n", banners));
        return p;
    }

    public static List<Map<String, ?>> rows(InvoiceDocument.Data data) {
        int sign = "Credit note".equals(data.inv().get("kind")) ? -1 : 1;
        List<Map<String, ?>> out = new ArrayList<>();
        for (Map<String, Object> l : data.lines()) {
            double list = num(l.get("list_price")), price = num(l.get("price")), rush = num(l.get("rush_fee"));
            List<String> notes = new ArrayList<>();
            if (Js.truthy(l.get("line_note"))) notes.add(text(l.get("line_note")));
            if (Js.truthy(l.get("price_note"))) notes.add(text(l.get("price_note")));
            if (Js.truthy(l.get("rush_ordered")) && num(l.get("late_days")) > 0) notes.add("Rush ordered: " + text(l.get("rush_ordered")) + ", due " + dOnly(l.get("due_date"))
                + "; reported " + dOnly(l.get("completed_on")) + " (" + text(l.get("late_days")) + " working day" + (num(l.get("late_days")) == 1 ? "" : "s") + " late)."
                + (Objects.equals(l.get("rush_billed"), l.get("rush_ordered")) ? "" : " Billed " + (Js.truthy(l.get("rush_billed")) ? "at the " + text(l.get("rush_billed")) + " rush rate" : "without a rush fee") + "."));
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("sample_code", Js.truthy(l.get("sample_code")) ? text(l.get("sample_code")) : Js.truthy(l.get("order_charge_id")) ? "Order" : "");
            r.put("client_sample_id", text(Js.orBlank(l.get("client_sample_id"))));
            r.put("test_name", text(l.get("test_name")));
            r.put("line_note", String.join("\n", notes));
            r.put("retest", Js.truthy(l.get("retest_of_id")) ? "Retest" : "");
            r.put("date", dOnly(l.get("completed_on")));
            r.put("list_price", InvoiceDocument.money(sign * list));
            r.put("discount", list - price != 0 ? InvoiceDocument.money(sign * (list - price)) : "-");
            r.put("price", InvoiceDocument.money(sign * price));
            r.put("rush", rush != 0 && !Double.isNaN(rush) ? InvoiceDocument.money(sign * rush) : "-");
            r.put("rush_tier", text(Js.orBlank(l.get("rush_billed"))));
            r.put("amount", InvoiceDocument.money(l.get("amount")));
            out.add(r);
        }
        return out;
    }

    private static String dOnly(Object d) { return Html.dOnly(d, Html::text); }
}
