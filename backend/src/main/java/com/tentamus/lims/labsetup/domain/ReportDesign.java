package com.tentamus.lims.labsetup.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tentamus.lims.core.web.RuleException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A report template's design (migration 074): the page as rows, each row holding 1 to 3 blocks side by side with a
 * width (a third, half, two thirds or the whole row) and an alignment, drawn by the server's own renderers
 * (CoaDocument, InvoiceDocument). Nothing in a design is HTML, a script, a link or a free position: blocks never
 * overlap, long tables flow onto the next page, and every COA keeps its checked values visible and in place (the
 * data-check read-back). Fixed rules: the test results, tests in progress and invoice lines each fill a row alone;
 * the COA's notes, statement, signature and verification come after the test results (printed once at the end of a
 * COA in several parts); every block that carries checked values is required, once.
 */
public final class ReportDesign {
    private ReportDesign() {}

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Fonts as CSS stacks, by the name the designer shows. */
    public static final Map<String, String> FONTS = Map.of(
        "Sans serif", "\"Helvetica Neue\", Arial, sans-serif",
        "Serif", "Georgia, \"Times New Roman\", serif");
    /** Accent colours (headings, rules, table heads): all dark enough to read on white; values are always near-black. */
    public static final List<String> ACCENTS = List.of("#1f3a2c", "#1b3a5c", "#0f4c4c", "#3d2a5c", "#5c1f1f", "#6b3e00", "#3b3b3b", "#000000");
    public static final List<Integer> SIZES = List.of(9, 10, 11);
    /** Block widths as the share of the row they take. */
    public static final Map<String, Double> WIDTHS = Map.of("1/3", 1 / 3.0, "1/2", 0.5, "2/3", 2 / 3.0, "1", 1.0);
    public static final List<String> ALIGNS = List.of("left", "center", "right");

    public static final String COA_TITLE = "CERTIFICATE OF ANALYSIS";
    public static final String DISCLAIMER = "The results relate only to the sample tested, as received. This certificate may not be reproduced except in full without the laboratory's written approval.";
    /** Fields a COA design may hide; the checked ones (order, sample ID, client sample ID, lot) and the client's name always print. */
    public static final List<String> CLIENT_FIELDS = List.of("address", "contact", "po", "license");
    public static final List<String> SAMPLE_FIELDS = List.of("description", "matrix", "product", "batch", "metrc_id", "category", "serving", "received", "condition");
    public static final List<String> TEST_OPTIONS = List.of("show_method", "show_test_version", "show_tested_dates", "show_loq");
    public static final List<String> LAB_OPTIONS = List.of("show_address", "show_accreditation");
    public static final List<String> INVOICE_FLAGS = List.of("show_list_price", "show_discount", "show_rush", "show_date");

    public static final List<String> COA_BLOCKS = List.of("logo", "lab", "title", "client", "sample", "photos", "tests", "pending", "notes", "disclaimer", "text", "signature", "verification");
    public static final List<String> INVOICE_BLOCKS = List.of("brand", "title", "bill_to", "order", "terms", "lines", "totals", "note", "payment", "text");
    static final Set<String> COA_REQUIRED = Set.of("title", "client", "sample", "tests", "pending", "notes", "disclaimer", "signature", "verification");
    static final Set<String> INVOICE_REQUIRED = Set.of("title", "bill_to", "order", "lines", "totals", "payment");
    /** Blocks that fill a row alone (tables that run onto the next page). */
    public static final Set<String> ALONE = Set.of("tests", "pending", "lines");
    /** COA blocks printed once after every part (after the test results). */
    public static final Set<String> COA_END = Set.of("notes", "disclaimer", "signature", "verification");
    static final int MAX_TEXT = 2000, MAX_TEXT_BLOCKS = 5, MAX_CELLS = 3;

    // ---------------------------------------------------------------- defaults
    public static Map<String, Object> defaults(String type) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("theme", map("font", "Sans serif", "size", 10, "accent", ACCENTS.get(0)));
        List<Object> rows = new ArrayList<>();
        if ("Invoice".equals(type)) {
            d.put("title", "Invoice");
            d.put("credit_title", "Credit note");
            d.put("company_line", "Tentamus North America");
            for (String f : INVOICE_FLAGS) d.put(f, true);
            d.put("payment_text", "");
            d.put("footer_text", "");
            rows.add(row(true, cell("brand", "1/2", "left"), cell("title", "1/2", "right")));
            rows.add(row(false, cell("bill_to", "1/3", "left"), cell("order", "1/3", "left"), cell("terms", "1/3", "left")));
            rows.add(row(false, cell("lines", "1", "left")));
            rows.add(row(false, cell("note", "1/2", "left"), cell("totals", "1/2", "right")));
            rows.add(row(false, cell("payment", "1", "left")));
            d.put("rows", rows);
            return d;
        }
        d.put("title", COA_TITLE);
        d.put("disclaimer", DISCLAIMER);
        Map<String, Object> lab = cell("lab", "1", "left");
        for (String o : LAB_OPTIONS) lab.put(o, true);
        Map<String, Object> client = cell("client", "1/2", "left");
        client.put("fields", allTrue(CLIENT_FIELDS));
        Map<String, Object> sample = cell("sample", "1/2", "left");
        sample.put("fields", allTrue(SAMPLE_FIELDS));
        Map<String, Object> photos = cell("photos", "1", "left");
        photos.put("count", 0);
        Map<String, Object> tests = cell("tests", "1", "left");
        for (String o : TEST_OPTIONS) tests.put(o, true);
        rows.add(row(false, cell("logo", "1/3", "left"), cell("title", "2/3", "right")));
        rows.add(row(true, lab));
        rows.add(row(false, client, sample));
        rows.add(row(false, photos));
        rows.add(row(false, tests));
        rows.add(row(false, cell("pending", "1", "left")));
        rows.add(row(false, cell("notes", "1", "left")));
        rows.add(row(false, cell("disclaimer", "1", "left")));
        rows.add(row(false, cell("signature", "1/2", "left"), cell("verification", "1/2", "right")));
        d.put("rows", rows);
        return d;
    }

    /**
     * The design as the renderers use it: the stored one filled out with the defaults. Older designs are converted:
     * {layout, options} (templates from before 074) and a list of stacked blocks (the first 074 designer), keeping
     * their settings on the standard rows.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> normalize(String type, Object raw) {
        Map<String, Object> in = asMap(raw);
        Map<String, Object> d = defaults(type);
        if (in.isEmpty()) return d;
        if (isJasper(in)) return in; // an uploaded Jasper template: the file draws the page
        if (!in.containsKey("rows")) return fromOlder(type, in, d);
        for (Map.Entry<String, Object> e : in.entrySet()) {
            Object v = e.getValue() instanceof JsonNode n ? JSON.convertValue(n, Object.class) : e.getValue();
            if ("theme".equals(e.getKey())) ((Map<String, Object>) d.get("theme")).putAll(asMap(v));
            else d.put(e.getKey(), v);
        }
        return d;
    }

    /** A design saved before rows: its settings put onto the standard rows. */
    private static Map<String, Object> fromOlder(String type, Map<String, Object> in, Map<String, Object> d) {
        if ("Invoice".equals(type)) {
            for (String k : List.of("title", "credit_title", "company_line", "payment_text", "footer_text")) if (in.get(k) instanceof String s) d.put(k, s);
            for (String f : INVOICE_FLAGS) if (in.get(f) instanceof Boolean b) d.put(f, b);
            d.put("theme", mergeTheme(d, in));
            return d;
        }
        d.put("theme", mergeTheme(d, in));
        if (in.get("title") instanceof String s && !s.isBlank()) d.put("title", s);
        if (in.get("disclaimer") instanceof String s && !s.isBlank()) d.put("disclaimer", s);
        Map<String, Object> options = asMap(in.get("options"));
        Map<String, Object> header = asMap(in.get("header"));
        List<Map<String, Object>> oldBlocks = new ArrayList<>();
        if (in.get("blocks") instanceof List<?> l) for (Object o : l) oldBlocks.add(asMap(o));
        else if (in.get("blocks") instanceof JsonNode n) for (JsonNode o : n) oldBlocks.add(asMap(o));
        if (options.get("title") instanceof String s && !s.isBlank()) d.put("title", s);
        List<Object> rows = rows(d);
        for (Object r : rows) for (Map<String, Object> c : cells(r)) {
            String t = String.valueOf(c.get("type"));
            Map<String, Object> old = oldBlocks.stream().filter(b -> t.equals(b.get("type"))).findFirst().orElse(null);
            if ("tests".equals(t)) for (String k : TEST_OPTIONS) {
                Object v = old != null ? old.get(k) : options.get(k);
                if (v != null) c.put(k, !Boolean.FALSE.equals(v) && !"false".equals(String.valueOf(v)));
            }
            if ("photos".equals(t)) c.put("count", old != null && old.get("count") instanceof Number n ? n.intValue()
                : "COA with 2 photos".equals(in.get("layout")) ? 2 : "COA with 1 photo".equals(in.get("layout")) ? 1 : 0);
            if (("client".equals(t) || "sample".equals(t)) && old != null && old.get("fields") != null) c.put("fields", asMap(old.get("fields")));
            if ("lab".equals(t)) for (String k : LAB_OPTIONS) if (header.get(k) instanceof Boolean b) c.put(k, b);
        }
        if (Boolean.FALSE.equals(header.get("show_logo"))) for (Object r : rows) cells(r).removeIf(c -> "logo".equals(c.get("type")));
        // free text blocks of the stacked layout: a row each, before the notes
        int at = 0;
        for (int i = 0; i < rows.size(); i++) if (cells(rows.get(i)).stream().anyMatch(c -> "notes".equals(c.get("type")))) at = i;
        for (Map<String, Object> b : oldBlocks) if ("text".equals(b.get("type"))) {
            Map<String, Object> t = cell("text", "1", "left");
            t.put("text", b.get("text"));
            rows.add(at++, row(false, t));
        }
        return d;
    }

    private static Map<String, Object> mergeTheme(Map<String, Object> d, Map<String, Object> in) {
        Map<String, Object> t = asMap(d.get("theme"));
        t.putAll(asMap(in.get("theme")));
        return t;
    }

    // ---------------------------------------------------------------- the check before a draft is saved
    /** Refuses a design the renderers cannot draw safely; returns it normalized. */
    public static Map<String, Object> check(String type, Object raw) {
        boolean invoice = "Invoice".equals(type);
        Map<String, Object> in = asMap(raw);
        if (isJasper(in)) return checkJasper(in);
        Map<String, Object> d = normalize(type, raw);
        Set<String> known = defaults(type).keySet();
        for (String k : in.keySet()) if (!known.contains(k)) throw RuleException.database("Unknown design setting \"" + k + "\"");
        Map<String, Object> theme = asMap(d.get("theme"));
        if (!FONTS.containsKey(String.valueOf(theme.get("font")))) throw RuleException.database("Pick a font from the list");
        if (!(theme.get("size") instanceof Number n) || !SIZES.contains(n.intValue())) throw RuleException.database("Text size is 9, 10 or 11 points");
        if (!ACCENTS.contains(String.valueOf(theme.get("accent")))) throw RuleException.database("Pick an accent colour from the list");
        text(d, "title", 80, true);
        if (invoice) {
            text(d, "credit_title", 80, true);
            text(d, "company_line", 120, false);
            text(d, "payment_text", MAX_TEXT, false);
            text(d, "footer_text", MAX_TEXT, false);
            for (String f : INVOICE_FLAGS) bool(d, f);
        } else text(d, "disclaimer", MAX_TEXT, true);
        if (!(d.get("rows") instanceof List<?> rows) || rows.isEmpty()) throw RuleException.database("The design has no rows");
        List<String> allowed = invoice ? INVOICE_BLOCKS : COA_BLOCKS;
        Map<String, Integer> count = new LinkedHashMap<>();
        int testsRow = -1, firstEndRow = -1;
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> r = asMap(rows.get(i));
            for (String k : r.keySet()) if (!List.of("cells", "line_below").contains(k)) throw RuleException.database("Unknown row setting \"" + k + "\"");
            if (r.containsKey("line_below")) bool(r, "line_below");
            List<Map<String, Object>> cells = cells(r);
            if (cells.isEmpty()) throw RuleException.database("Row " + (i + 1) + " is empty: remove it or put a block in it");
            if (cells.size() > MAX_CELLS) throw RuleException.database("Row " + (i + 1) + " has more than " + MAX_CELLS + " blocks");
            double total = 0;
            boolean end = false, part = false;
            for (Map<String, Object> c : cells) {
                String t = String.valueOf(c.get("type"));
                if (!allowed.contains(t)) throw RuleException.database("Unknown block \"" + t + "\"");
                count.merge(t, 1, Integer::sum);
                String w = String.valueOf(c.get("width"));
                if (!WIDTHS.containsKey(w)) throw RuleException.database(blockName(t) + ": the width is a third, half, two thirds or the whole row");
                if (!ALIGNS.contains(String.valueOf(c.get("align")))) throw RuleException.database(blockName(t) + ": align it left, centre or right");
                total += WIDTHS.get(w);
                if (ALONE.contains(t) && (cells.size() > 1 || !"1".equals(w))) throw RuleException.database(blockName(t) + " fills its row alone, at full width");
                if (COA_END.contains(t)) end = true; else if (!"text".equals(t)) part = true;
                if ("tests".equals(t)) testsRow = i;
                settings(t, c);
            }
            if (total > 1.0001) throw RuleException.database("Row " + (i + 1) + " is wider than the page: its blocks add up to more than the whole row");
            if (!invoice && end && part) throw RuleException.database("Row " + (i + 1) + ": the notes, statement, signature and verification go in rows of their own (with text, if you like)");
            if (end && firstEndRow < 0) firstEndRow = i;
        }
        Set<String> required = invoice ? INVOICE_REQUIRED : COA_REQUIRED;
        for (String r : required) if (count.getOrDefault(r, 0) != 1) throw RuleException.database("The design needs exactly one " + blockName(r) + " block");
        for (String t : count.keySet()) if (!"text".equals(t) && count.get(t) > 1) throw RuleException.database("The design has more than one " + blockName(t) + " block");
        if (count.getOrDefault("text", 0) > MAX_TEXT_BLOCKS) throw RuleException.database("At most " + MAX_TEXT_BLOCKS + " text blocks");
        if (!invoice) for (int i = 0; i < rows.size(); i++) {
            boolean end = cells(rows.get(i)).stream().anyMatch(c -> COA_END.contains(String.valueOf(c.get("type"))));
            if (end && i < testsRow) throw RuleException.database("The notes, statement, signature and verification come after the test results");
            boolean part = cells(rows.get(i)).stream().anyMatch(c -> !COA_END.contains(String.valueOf(c.get("type"))) && !"text".equals(c.get("type")));
            if (part && firstEndRow >= 0 && i > firstEndRow) throw RuleException.database(blockName(String.valueOf(cells(rows.get(i)).get(0).get("type")))
                + " cannot come after the notes, statement, signature or verification");
        }
        return d;
    }

    /** A block's own settings: only the ones it has, of the right kind. */
    private static void settings(String t, Map<String, Object> c) {
        List<String> keys = new ArrayList<>(List.of("type", "width", "align"));
        switch (t) {
            case "lab" -> { keys.addAll(LAB_OPTIONS); for (String k : LAB_OPTIONS) if (c.containsKey(k)) bool(c, k); }
            case "client" -> { keys.add("fields"); fields(c, CLIENT_FIELDS); }
            case "sample" -> { keys.add("fields"); fields(c, SAMPLE_FIELDS); }
            case "photos" -> {
                keys.add("count");
                if (!(c.get("count") instanceof Number n) || n.intValue() < 0 || n.intValue() > 2) throw RuleException.database("A photo block prints 0, 1 or 2 photos");
            }
            case "tests" -> { keys.addAll(TEST_OPTIONS); for (String k : TEST_OPTIONS) bool(c, k); }
            case "text" -> { keys.add("text"); text(c, "text", MAX_TEXT, true); }
            default -> { }
        }
        for (String k : c.keySet()) if (!keys.contains(k)) throw RuleException.database(blockName(t) + ": unknown setting \"" + k + "\"");
    }

    /**
     * A design that is an uploaded Jasper template (2026-11-24): {engine: "jasper", document_id, sha256, file_name,
     * photos}. The file itself was checked when it was uploaded (JasperTemplates.check and a filled specimen).
     */
    public static boolean isJasper(Map<String, Object> design) { return "jasper".equals(design.get("engine")); }

    static Map<String, Object> checkJasper(Map<String, Object> d) {
        for (String k : d.keySet()) if (!List.of("engine", "document_id", "sha256", "file_name", "photos").contains(k)) throw RuleException.database("Unknown design setting \"" + k + "\"");
        if (!(d.get("document_id") instanceof String id) || !id.matches("[0-9a-f-]{36}")) throw RuleException.database("Upload the template file again");
        if (!(d.get("sha256") instanceof String sha) || !sha.matches("[0-9a-f]{64}")) throw RuleException.database("Upload the template file again");
        if (!(d.get("photos") instanceof Number p) || p.intValue() < 0 || p.intValue() > 2) throw RuleException.database("Upload the template file again");
        return d;
    }

    /** How many report photos a COA design prints (0, 1 or 2). */
    public static int photoCount(Map<String, Object> design) {
        if (isJasper(design)) return design.get("photos") instanceof Number n ? n.intValue() : 0;
        for (Object r : rows(design)) for (Map<String, Object> c : cells(r))
            if ("photos".equals(c.get("type")) && c.get("count") instanceof Number n) return n.intValue();
        return 0;
    }

    public static String blockName(String type) {
        return switch (type) {
            case "logo" -> "Logo"; case "lab" -> "Lab name and address"; case "title" -> "Title and report details";
            case "client" -> "Client"; case "sample" -> "Sample"; case "photos" -> "Photos"; case "tests" -> "Test results";
            case "pending" -> "Tests in progress"; case "notes" -> "Notes"; case "disclaimer" -> "Statement"; case "signature" -> "Signature";
            case "verification" -> "Verification and QR code"; case "brand" -> "Lab name"; case "bill_to" -> "Bill to"; case "order" -> "Order";
            case "terms" -> "Terms"; case "lines" -> "Invoice lines"; case "totals" -> "Totals"; case "note" -> "Note"; case "payment" -> "Payment text";
            default -> "Text";
        };
    }

    // ---------------------------------------------------------------- reading rows
    /** The design's rows (each {cells, line_below}). */
    public static List<Object> rows(Map<String, Object> design) {
        Object r = design.get("rows");
        if (r instanceof List<?> l) {
            @SuppressWarnings("unchecked") List<Object> out = (List<Object>) l;
            return out;
        }
        return new ArrayList<>();
    }

    /** A row's blocks, each {type, width, align, its settings}. */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> cells(Object row) {
        Map<String, Object> r = row instanceof Map<?, ?> m ? (Map<String, Object>) m : asMap(row);
        if (!(r.get("cells") instanceof List<?> l)) return new ArrayList<>();
        // the list itself when it already holds maps, so callers can change it in place
        if (l.stream().allMatch(o -> o instanceof Map<?, ?>)) return (List<Map<String, Object>>) l;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : l) out.add(asMap(o));
        return out;
    }

    // ---------------------------------------------------------------- drawing rows
    /** A row of blocks side by side: each block its width and alignment, a rule under the row when asked. */
    public static String rowHtml(Object row, java.util.function.Function<Map<String, Object>, String> draw) {
        StringBuilder b = new StringBuilder("<div class=\"prow").append(Boolean.TRUE.equals(asMap(row).get("line_below")) ? " ruled" : "").append("\">");
        for (Map<String, Object> cell : cells(row)) {
            double w = WIDTHS.getOrDefault(String.valueOf(cell.get("width")), 1.0);
            String align = ALIGNS.contains(String.valueOf(cell.get("align"))) ? String.valueOf(cell.get("align")) : "left";
            b.append("<div class=\"pcell al-").append(align).append("\" style=\"width:").append(String.format(java.util.Locale.ROOT, "%.4f", w * 100)).append("%\">")
                .append(draw.apply(cell)).append("</div>");
        }
        return b.append("</div>\n  ").toString();
    }

    // ---------------------------------------------------------------- helpers
    private static Map<String, Object> row(boolean lineBelow, Map<?, ?>... cells) {
        List<Object> c = new ArrayList<>(List.of(cells));
        return map("cells", c, "line_below", lineBelow);
    }

    private static Map<String, Object> cell(String type, String width, String align) { return map("type", type, "width", width, "align", align); }

    private static void text(Map<String, Object> m, String k, int max, boolean required) {
        Object v = m.get(k);
        if (v != null && !(v instanceof String)) throw RuleException.database("\"" + k + "\" must be text");
        String s = v == null ? "" : (String) v;
        if (required && s.isBlank()) throw RuleException.database("Type the " + k.replace('_', ' '));
        if (s.length() > max) throw RuleException.database("\"" + k.replace('_', ' ') + "\" is longer than " + max + " characters");
    }

    private static void bool(Map<String, Object> m, String k) {
        if (!(m.get(k) instanceof Boolean)) throw RuleException.database("\"" + k + "\" must be yes or no");
    }

    private static void fields(Map<String, Object> b, List<String> allowed) {
        Map<String, Object> f = asMap(b.get("fields"));
        for (String k : f.keySet()) if (!allowed.contains(k)) throw RuleException.database("Unknown field \"" + k + "\"");
        for (String k : f.keySet()) bool(f, k);
    }

    private static Map<String, Object> allTrue(List<String> keys) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : keys) m.put(k, true);
        return m;
    }

    /** A design value as a Map (JSON object, JsonNode or JSON text); anything else is empty. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object v) {
        try {
            if (v instanceof Map<?, ?> m) return new LinkedHashMap<>((Map<String, Object>) m);
            if (v instanceof JsonNode n && n.isObject()) return JSON.convertValue(n, LinkedHashMap.class);
            if (v instanceof String s && s.trim().startsWith("{")) return JSON.readValue(s, LinkedHashMap.class);
        } catch (Exception e) {
            throw RuleException.database("The design is not readable");
        }
        return new LinkedHashMap<>();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
