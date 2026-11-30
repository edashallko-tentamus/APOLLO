package com.tentamus.lims.reports.service;

import com.tentamus.lims.core.db.Db;
import com.tentamus.lims.core.documents.Html;
import com.tentamus.lims.core.documents.JasperTemplates;
import com.tentamus.lims.core.documents.QrCode;
import com.tentamus.lims.core.excel.Js;
import com.tentamus.lims.core.web.RuleException;
import com.tentamus.lims.labsetup.domain.ReportDesign;
import com.tentamus.lims.reports.domain.CoaContent;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import net.sf.jasperreports.engine.JasperPrint;

/**
 * A COA part drawn by an uploaded Jasper template (2026-11-24): the content as the template's parameters (one value
 * each: the lab, client, sample, signature and verification) and rows (one per result, with its test), every value
 * already formatted as the COA prints it. After filling, the values the release check reads back must all be visible.
 */
public final class CoaJasper {
    private CoaJasper() {}

    public static final List<String> PARAMETERS = List.of("lab_name", "lab_address", "accreditation", "report_id", "version_no", "supersedes", "issued", "part",
        "client_name", "client_address", "client_contact", "order_code", "po_number", "license", "sample_code", "client_sample_id", "description",
        "matrix", "product", "lot", "batch", "metrc_id", "category", "serving", "received", "condition", "pending_tests", "notes", "decision_rule",
        "authorized_by", "authorized_title", "signed_at", "verify_url", "verify_code", "watermark");
    public static final List<String> IMAGES = List.of("logo", "mark", "signature", "qr", "photo1", "photo2");
    public static final List<String> FIELDS = List.of("test_name", "test_code", "method", "test_version", "tested", "analyte", "label", "reported",
        "unit", "loq", "uncertainty", "per_serving", "spec", "spec_source", "conformance", "notes");
    public static final JasperTemplates.Contract CONTRACT = new JasperTemplates.Contract(Set.copyOf(PARAMETERS), Set.copyOf(IMAGES), Set.copyOf(FIELDS));

    /** A part drawn: its PDF, how many values were looked for, what is missing or hidden. */
    public record Part(byte[] pdf, int expected, List<String> problems) {}

    public static boolean isJasper(Map<String, Object> section) {
        return "jasper".equals(ReportDesign.asMap(ReportDesign.asMap(section.get("template")).get("design")).get("engine"));
    }

    /** Draws one part with its template: the template file comes from the database by the design's document. */
    public static Part draw(Db db, CoaContent all, Map<String, Object> section, int index, int count, boolean preview) {
        Map<String, Object> design = ReportDesign.asMap(ReportDesign.asMap(section.get("template")).get("design"));
        JasperTemplates.Stored f = JasperTemplates.stored(db, design.get("document_id"));
        CoaContent c = all.withSections(List.of(section));
        String name = Html.text(ReportDesign.asMap(section.get("template")).get("name"));
        JasperPrint print = print(f.content(), f.sha256(), c,
            count > 1 ? "Part " + (index + 1) + " of " + count + (name.isBlank() ? "" : ": " + name) : "", preview);
        List<String> expected = new ArrayList<>(c.expectedCells().values());
        List<String> problems = JasperTemplates.check(print, expected).stream().map(p -> "Part " + (index + 1) + " (" + name + "): " + p).toList();
        return new Part(JasperTemplates.pdf(print), expected.size(), problems);
    }

    /** The template filled with this COA (or this part of it). */
    public static JasperPrint print(byte[] jrxml, String sha256, CoaContent c, String partLabel, boolean preview) {
        return JasperTemplates.fill(JasperTemplates.compile(jrxml, sha256), parameters(c, partLabel, preview), rows(c));
    }

    public static Map<String, Object> parameters(CoaContent c, String partLabel, boolean preview) {
        String tz = (String) c.get("time_zone");
        Map<String, Object> lab = c.part("lab"), client = c.part("client"), order = c.part("order"), sample = c.part("sample"), auth = c.part("authorized");
        Map<String, Object> sup = c.part("supersedes");
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("lab_name", t(lab.get("name")));
        p.put("lab_address", t(lab.get("address")));
        p.put("accreditation", t(lab.get("accreditation")));
        p.put("report_id", c.reportId());
        p.put("version_no", t(c.get("version_no")));
        p.put("supersedes", sup == null ? "" : "supersedes version " + t(sup.get("version_no")) + " issued " + Html.fmtDate(sup.get("issued_at"), tz));
        p.put("issued", Html.fmtDate(auth.get("at"), tz));
        p.put("part", partLabel);
        p.put("client_name", t(client.get("name")));
        p.put("client_address", t(client.get("address")));
        p.put("client_contact", t(client.get("contact")));
        p.put("order_code", t(order.get("order_code")));
        p.put("po_number", t(order.get("po_number")));
        p.put("license", t(order.get("license")));
        for (String k : List.of("sample_code", "client_sample_id", "description", "matrix", "product", "lot", "batch", "metrc_id", "serving", "condition"))
            p.put(k, t(sample.get(k)));
        p.put("category", t(sample.get("compliance_category")));
        p.put("received", Js.truthy(sample.get("received")) ? Html.fmtDate(sample.get("received"), tz) : "");
        p.put("pending_tests", c.list("pending").stream().map(x -> t(x.get("test_name"))).collect(Collectors.joining(", ")));
        p.put("notes", c.list("notes").stream().map(n -> "[" + t(n.get("n")) + "] " + (Js.truthy(n.get("on")) ? t(n.get("on")) + ": " : "") + t(n.get("text")))
            .collect(Collectors.joining("\n")));
        p.put("decision_rule", t(c.get("decision_rule")));
        p.put("authorized_by", t(auth.get("by")));
        p.put("authorized_title", t(auth.get("title")));
        p.put("signed_at", Html.fmtDateTime(auth.get("at"), tz));
        p.put("verify_url", t(c.get("verify_url")));
        p.put("verify_code", t(c.get("verify_code")));
        p.put("watermark", preview ? "PREVIEW, NOT ISSUED" : "");
        p.put("logo", image(c.logo()));
        p.put("mark", image(c.mark()));
        p.put("signature", image(Js.truthy(auth.get("signature")) ? t(auth.get("signature")) : null));
        p.put("qr", qr(t(c.get("verify_url"))));
        p.put("photo1", image(c.photo(1)));
        p.put("photo2", image(c.photo(2)));
        return p;
    }

    /** One row per result, its test's details repeated (group by test_name in the template). */
    public static List<Map<String, ?>> rows(CoaContent c) {
        String tz = (String) c.get("time_zone");
        List<Map<String, ?>> rows = new ArrayList<>();
        for (Map<String, Object> test : c.list("tests")) {
            String from = Js.truthy(test.get("tested_from")) ? Html.fmtDate(test.get("tested_from"), tz) : "";
            String to = Js.truthy(test.get("tested_to")) ? Html.fmtDate(test.get("tested_to"), tz) : "";
            String tested = from.isEmpty() ? "" : to.isEmpty() || to.equals(from) ? from : from + " to " + to;
            for (Map<String, Object> r : CoaContent.results(test)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("test_name", t(test.get("test_name")));
                row.put("test_code", t(test.get("test_code")));
                row.put("method", t(test.get("method")));
                row.put("test_version", t(test.get("version_no")));
                row.put("tested", tested);
                for (String k : List.of("analyte", "label", "reported", "unit", "loq", "uncertainty", "per_serving", "spec", "spec_source")) row.put(k, t(r.get(k)));
                row.put("conformance", Js.truthy(r.get("spec")) ? t(r.get("conformance")) : "");
                row.put("notes", r.get("notes") instanceof List<?> l && !l.isEmpty() ? l.stream().map(n -> "[" + n + "]").collect(Collectors.joining()) : "");
                rows.add(row);
            }
        }
        return rows;
    }

    private static String t(Object v) { return v == null ? "" : Html.text(v); }

    /** A data: URI (PNG or JPEG) as an image; anything else (an SVG logo) prints nothing. */
    static Image image(String dataUri) {
        if (dataUri == null || !dataUri.startsWith("data:")) return null;
        try {
            byte[] b = Base64.getMimeDecoder().decode(dataUri.substring(dataUri.indexOf(',') + 1));
            return ImageIO.read(new ByteArrayInputStream(b));
        } catch (Exception e) { return null; }
    }

    /** The verification link's QR code as an image (black squares on white, a quiet zone of 4). */
    static Image qr(String text) {
        if (text.isEmpty()) return null;
        boolean[][] m;
        try { m = QrCode.matrix(text); } catch (RuntimeException e) { return null; }
        int s = 8, q = 4, n = m.length;
        BufferedImage img = new BufferedImage((n + 2 * q) * s, (n + 2 * q) * s, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setColor(Color.BLACK);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) if (m[y][x]) g.fillRect((x + q) * s, (y + q) * s, s, s);
        g.dispose();
        return img;
    }
}
