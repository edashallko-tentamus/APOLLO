package com.tentamus.lims.core.documents;

import com.lowagie.text.Document;
import com.lowagie.text.pdf.PdfCopy;
import com.lowagie.text.pdf.PdfReader;
import com.tentamus.lims.core.web.RuleException;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRPrintElement;
import net.sf.jasperreports.engine.JRPrintFrame;
import net.sf.jasperreports.engine.JRPrintImage;
import net.sf.jasperreports.engine.JRPrintPage;
import net.sf.jasperreports.engine.JRPrintText;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import net.sf.jasperreports.engine.type.ModeEnum;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Report templates designed in Jaspersoft Studio and uploaded by the labs (2026-11-24). A template may hold only
 * layout, our data fields and simple expressions: no Java beyond a short list of text methods, no queries, scripts,
 * subreports, outside files or charts, so an uploaded template cannot run code or reach anything on the server. After
 * filling, every value the record says must print is looked for on the filled pages, and must be visible: big enough,
 * in a font the PDF embeds, dark enough on its background, on the page and not covered by something drawn after it.
 */
public final class JasperTemplates {
    private JasperTemplates() {}

    /** Fonts the PDF export embeds (the DejaVu fonts shipped with the engine): any other font could lose µ, ≤ or °. */
    public static final Set<String> FONTS = Set.of("DejaVu Sans", "DejaVu Serif", "DejaVu Sans Mono");
    public static final int MAX_BYTES = 2 * 1024 * 1024;

    static final Set<String> KINDS = Set.of("staticText", "textField", "image", "line", "rectangle", "ellipse", "frame", "break");
    static final Set<String> REFUSED = Set.of("query", "queryString", "scriptlet", "import", "template", "subDataset", "datasetRun",
        "connectionExpression", "dataSourceExpression", "subreportExpression", "parametersMapExpression", "component");
    static final Set<String> CLASSES = Set.of("java.lang.String", "java.lang.Integer", "java.lang.Long", "java.lang.Double", "java.lang.Boolean",
        "java.lang.Number", "java.lang.Object", "java.math.BigDecimal", "java.awt.Image");
    static final Set<String> METHODS = Set.of("toUpperCase", "toLowerCase", "trim", "isEmpty", "isBlank", "equals", "equalsIgnoreCase", "contains",
        "startsWith", "endsWith", "length", "substring", "replace", "toString", "intValue", "concat");
    static final Set<String> STATIC = Set.of("String.valueOf", "Boolean.TRUE", "Boolean.FALSE");
    static final Set<String> BUILT_IN_VARIABLES = Set.of("PAGE_NUMBER", "PAGE_COUNT", "COLUMN_NUMBER", "REPORT_COUNT", "COLUMN_COUNT",
        "MASTER_CURRENT_PAGE", "MASTER_TOTAL_PAGES");

    /** What a document type offers a template: its text parameters, its images and its row fields. */
    public record Contract(Set<String> parameters, Set<String> images, Set<String> fields) {}

    /** What an accepted template uses (the photos it prints). */
    public record Checked(int photos) {}

    // ---------------------------------------------------------------- the check at upload
    /** Refuses a template that holds anything but layout, our data and simple expressions (every problem listed). */
    public static Checked check(byte[] jrxml, Contract contract) {
        if (jrxml == null || jrxml.length == 0) throw new RuleException("Choose a .jrxml file saved from Jaspersoft Studio");
        if (jrxml.length > MAX_BYTES) throw new RuleException("The template is larger than 2 MB");
        org.w3c.dom.Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(jrxml));
        } catch (Exception e) {
            throw new RuleException("This is not a template file Jaspersoft Studio saved (.jrxml): " + e.getMessage());
        }
        Element root = doc.getDocumentElement();
        if (!"jasperReport".equals(root.getTagName())) throw new RuleException("This is not a Jasper report template (.jrxml)");
        List<String> problems = new ArrayList<>();
        // names the template declares, so its expressions may use them
        Set<String> variables = new HashSet<>(BUILT_IN_VARIABLES);
        for (Element v : elements(root, "variable")) variables.add(v.getAttribute("name"));
        for (Element g : elements(root, "group")) variables.add(g.getAttribute("name") + "_COUNT");
        Set<String> photos = new LinkedHashSet<>();
        walk(root, contract, variables, problems, photos);
        if (!problems.isEmpty())
            throw new RuleException("The template cannot be used: " + String.join("; ", problems.stream().distinct().limit(12).toList())
                + (problems.size() > 12 ? " (and " + (problems.size() - 12) + " more)" : ""));
        // the highest report photo it prints (photo2 needs the sample's Report photo 2)
        return new Checked(photos.contains("photo2") ? 2 : photos.contains("photo1") ? 1 : 0);
    }

    private static void walk(Element e, Contract c, Set<String> variables, List<String> problems, Set<String> photos) {
        String tag = e.getTagName();
        if (REFUSED.contains(tag)) problems.add("it holds a <" + tag + ">, which uploaded templates may not use (no queries, scripts, subreports, tables or outside files)");
        for (int i = 0; i < e.getAttributes().getLength(); i++) {
            Node a = e.getAttributes().item(i);
            String n = a.getNodeName(), v = a.getNodeValue();
            if (n.endsWith("Class") || n.equals("resourceBundle")) problems.add("the setting " + n + " is not allowed");
            if (n.equals("language") && !v.isBlank() && !v.equalsIgnoreCase("java")) problems.add("expressions must be in Java (simple expressions only), not " + v);
            if (n.equals("class") && !CLASSES.contains(v)) problems.add("the type " + v + " is not allowed (text, numbers, yes/no and images only)");
        }
        switch (tag) {
            case "element" -> {
                String kind = e.getAttribute("kind");
                if (!KINDS.contains(kind)) problems.add("the " + kind + " element is not allowed (text, images, lines, boxes and frames only)");
                if ("image".equals(kind)) {
                    for (Element x : children(e, "expression")) {
                        String ex = x.getTextContent().trim();
                        Matcher m = Pattern.compile("^\\$P\\{(\\w+)}$").matcher(ex);
                        if (!m.matches() || !c.images().contains(m.group(1)))
                            problems.add("an image must show one of " + String.join(", ", c.images().stream().map(s -> "$P{" + s + "}").toList()) + ", not " + ex);
                        else photos.add(m.group(1));
                    }
                }
            }
            case "parameter" -> { if (!c.parameters().contains(e.getAttribute("name")) && !c.images().contains(e.getAttribute("name"))) problems.add("there is no parameter " + e.getAttribute("name") + " (see the field list)"); }
            case "field" -> { if (!c.fields().contains(e.getAttribute("name"))) problems.add("there is no field " + e.getAttribute("name") + " (see the field list)"); }
            case "property" -> {
                if ((e.getAttribute("name") + " " + e.getAttribute("value") + " " + e.getTextContent()).toLowerCase().contains("javascript"))
                    problems.add("PDF JavaScript is not allowed");
            }
            default -> { }
        }
        boolean expression = tag.equals("expression") || tag.endsWith("Expression");
        if (expression && !(tag.equals("expression") && e.getParentNode() instanceof Element p && "image".equals(p.getAttribute("kind")))) {
            String bad = expressionProblem(e.getTextContent(), c, variables);
            if (bad != null) problems.add(bad);
        }
        for (Element ch : children(e, null)) walk(ch, c, variables, problems, photos);
    }

    /**
     * Why an expression is refused, or null. Allowed: our fields ($F), parameters ($P) and the report's variables ($V),
     * text in quotes, numbers, true / false / null, + - * / % == != < > <= >= && || ! ? : ( ) , and a short list of
     * text methods (.toUpperCase(), .trim(), .equals(...) ...), String.valueOf(...), Boolean.TRUE / FALSE.
     */
    public static String expressionProblem(String expr, Contract c, Set<String> variables) {
        String s = expr == null ? "" : expr.trim();
        int i = 0, n = s.length();
        while (i < n) {
            char ch = s.charAt(i);
            if (Character.isWhitespace(ch)) { i++; continue; }
            if (ch == '$' && i + 2 < n && s.charAt(i + 2) == '{') {
                int end = s.indexOf('}', i);
                if (end < 0) return "an expression is not finished: " + s;
                char kind = s.charAt(i + 1);
                String name = s.substring(i + 3, end);
                boolean known = switch (kind) {
                    case 'F' -> c.fields().contains(name);
                    case 'P' -> c.parameters().contains(name);
                    case 'V' -> variables.contains(name);
                    default -> false;
                };
                if (!known) return kind == 'R' ? "text from resource bundles ($R) is not allowed" : "$" + kind + "{" + name + "} is not one of the template's fields (see the field list)";
                i = end + 1;
                continue;
            }
            if (ch == '"') {
                int j = i + 1;
                while (j < n && s.charAt(j) != '"') j += s.charAt(j) == '\\' ? 2 : 1;
                if (j >= n) return "a text in quotes is not closed: " + s;
                i = j + 1;
                continue;
            }
            if (Character.isDigit(ch)) { while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '.')) i++; continue; }
            if (ch == '.') {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(s.charAt(j))) j++;
                String m = s.substring(i + 1, j);
                if (!METHODS.contains(m)) return "." + m + " is not allowed in an expression (allowed: " + String.join(", ", METHODS.stream().sorted().toList()) + ")";
                i = j;
                continue;
            }
            if (Character.isJavaIdentifierStart(ch)) {
                int j = i;
                while (j < n && (Character.isJavaIdentifierPart(s.charAt(j)) || (s.charAt(j) == '.' && j + 1 < n && Character.isJavaIdentifierStart(s.charAt(j + 1))))) j++;
                String w = s.substring(i, j);
                if (!Set.of("true", "false", "null").contains(w) && !STATIC.contains(w)) return "\"" + w + "\" is not allowed in an expression: use the template's fields, text and simple text methods only";
                i = j;
                continue;
            }
            if ("+-*/%=!<>&|?:(),".indexOf(ch) >= 0) { i++; continue; }
            return "the character " + ch + " is not allowed in an expression: " + s;
        }
        return null;
    }

    private static List<Element> children(Element e, String tag) {
        List<Element> out = new ArrayList<>();
        for (Node ch = e.getFirstChild(); ch != null; ch = ch.getNextSibling())
            if (ch instanceof Element x && (tag == null || tag.equals(x.getTagName()))) out.add(x);
        return out;
    }

    private static List<Element> elements(Element root, String tag) {
        List<Element> out = new ArrayList<>();
        var list = root.getElementsByTagName(tag);
        for (int i = 0; i < list.getLength(); i++) out.add((Element) list.item(i));
        return out;
    }

    // ---------------------------------------------------------------- the stored file
    /** An uploaded template file as stored (the database hands file contents over as base64 text). */
    public record Stored(byte[] content, String sha256, String fileName) {}

    public static Stored stored(com.tentamus.lims.core.db.Db db, Object documentId) {
        java.util.Map<String, Object> f = db.one("SELECT file_name, sha256, encode(content, 'base64') AS b64 FROM document_file WHERE id = ?::uuid", documentId);
        if (f == null) throw new RuleException("The template's file is missing");
        return new Stored(java.util.Base64.getMimeDecoder().decode((String) f.get("b64")), (String) f.get("sha256"), (String) f.get("file_name"));
    }

    // ---------------------------------------------------------------- compile, fill, PDF
    private static final Map<String, JasperReport> COMPILED = new ConcurrentHashMap<>();

    // a font the server lacks (Arial on Linux) must not crash the fill: fontProblems() then refuses it with a clear message
    static { net.sf.jasperreports.engine.DefaultJasperReportsContext.getInstance().setProperty("net.sf.jasperreports.awt.ignore.missing.font", "true"); }

    /** The compiled template (kept by its fingerprint: a stored template never changes). */
    public static JasperReport compile(byte[] jrxml, String sha256) {
        return COMPILED.computeIfAbsent(sha256, k -> {
            try { return JasperCompileManager.compileReport(new ByteArrayInputStream(jrxml)); }
            catch (JRException e) { throw new RuleException("The template does not compile: " + e.getMessage()); }
        });
    }

    public static JasperPrint fill(JasperReport report, Map<String, Object> parameters, List<Map<String, ?>> rows) {
        try { return JasperFillManager.fillReport(report, new LinkedHashMap<>(parameters), new JRMapCollectionDataSource(rows)); }
        catch (JRException e) { throw new RuleException("The template could not be filled: " + e.getMessage()); }
    }

    public static byte[] pdf(JasperPrint print) {
        try { return JasperExportManager.exportReportToPdf(print); }
        catch (JRException e) { throw new RuleException("The PDF could not be made: " + e.getMessage()); }
    }

    /** PDFs one after another in one file (a COA in parts drawn by different templates). */
    public static byte[] concat(List<byte[]> pdfs) {
        if (pdfs.size() == 1) return pdfs.get(0);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document();
            PdfCopy copy = new PdfCopy(doc, out);
            doc.open();
            for (byte[] p : pdfs) {
                PdfReader r = new PdfReader(p);
                for (int i = 1; i <= r.getNumberOfPages(); i++) copy.addPage(copy.getImportedPage(r, i));
                r.close();
            }
            doc.close();
            return out.toByteArray();
        } catch (Exception e) { throw new IllegalStateException("The PDF parts could not be joined", e); }
    }

    // ---------------------------------------------------------------- what a reader can see
    /** A text on a page as a reader sees it, or why it cannot be read. */
    record Seen(String text, String hidden) {}

    /**
     * Every value expected (each as often as it is expected) must appear in a visible text of the filled pages; returns
     * what is missing or hidden (empty when everything is there to read).
     */
    public static List<String> check(JasperPrint print, List<String> expected) {
        List<Seen> seen = seen(print);
        List<String> visible = seen.stream().filter(s -> s.hidden() == null).map(Seen::text).toList();
        Map<String, Integer> want = new LinkedHashMap<>();
        for (String v : expected) if (v != null && !v.isBlank() && !"null".equals(v)) want.merge(v.trim(), 1, Integer::sum);
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> w : want.entrySet()) {
            int found = 0;
            for (String t : visible) found += occurrences(t, w.getKey());
            if (found >= w.getValue()) continue;
            String why = seen.stream().filter(s -> s.hidden() != null && s.text().contains(w.getKey())).map(Seen::hidden).findFirst().orElse("not on the page");
            out.add("\"" + w.getKey() + "\": " + why + (w.getValue() > 1 ? " (" + found + " of " + w.getValue() + " found)" : ""));
        }
        return out;
    }

    /** Text elements that use a font the PDF cannot embed (checked at upload, on every text). */
    public static List<String> fontProblems(JasperPrint print) {
        Set<String> out = new LinkedHashSet<>();
        for (Placed p : placed(print)) if (p.e() instanceof JRPrintText t && !t.getFullText().isBlank() && !FONTS.contains(t.getFontName()))
            out.add("the font " + t.getFontName() + " (use DejaVu Sans, DejaVu Serif or DejaVu Sans Mono so every character prints)");
        return new ArrayList<>(out);
    }

    private record Placed(JRPrintElement e, int x, int y, int page, int pageW, int pageH) {}

    private static List<Placed> placed(JasperPrint print) {
        List<Placed> out = new ArrayList<>();
        int pi = 0;
        for (JRPrintPage page : print.getPages()) {
            flatten(page.getElements(), 0, 0, pi++, print.getPageWidth(), print.getPageHeight(), out);
        }
        return out;
    }

    private static void flatten(List<JRPrintElement> els, int ox, int oy, int page, int w, int h, List<Placed> out) {
        for (JRPrintElement e : els) {
            out.add(new Placed(e, ox + e.getX(), oy + e.getY(), page, w, h));
            if (e instanceof JRPrintFrame f) flatten(f.getElements(), ox + e.getX(), oy + e.getY(), page, w, h, out);
        }
    }

    private static List<Seen> seen(JasperPrint print) {
        List<Placed> all = placed(print);
        List<Seen> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Placed p = all.get(i);
            if (!(p.e() instanceof JRPrintText t)) continue;
            String text = t.getFullText() == null ? "" : t.getFullText();
            if (t.getTextTruncateIndex() != null && t.getTextTruncateIndex() < text.length()) text = text.substring(0, t.getTextTruncateIndex());
            out.add(new Seen(text, hiddenWhy(all, i, t)));
        }
        return out;
    }

    private static String hiddenWhy(List<Placed> all, int i, JRPrintText t) {
        Placed p = all.get(i);
        if (t.getWidth() < 3 || t.getHeight() < 3) return "its box is too small to read";
        if (t.getFontSize() < 5) return "its text is smaller than 5 points";
        if (!FONTS.contains(t.getFontName())) return "it uses the font " + t.getFontName() + ", which the PDF may not show correctly";
        if (p.x() < 0 || p.y() < 0 || p.x() + t.getWidth() > p.pageW() + 1 || p.y() + t.getHeight() > p.pageH() + 1) return "it is partly off the page";
        if (t.getRotation() != null && t.getRotation().ordinal() != 0) return "it is rotated";
        Color back = t.getMode() == ModeEnum.OPAQUE && t.getBackcolor() != null ? t.getBackcolor() : Color.WHITE;
        if (t.getForecolor() != null && Math.abs(luminance(t.getForecolor()) - luminance(back)) < 0.4) return "its colour is too faint on its background";
        double area = (double) t.getWidth() * t.getHeight();
        for (int j = i + 1; j < all.size(); j++) {
            Placed q = all.get(j);
            if (q.page() != p.page()) continue;
            // drawn later and solid (a frame holding the text is drawn before it, so it never counts)
            if (!(q.e() instanceof JRPrintImage) && q.e().getMode() != ModeEnum.OPAQUE) continue;
            int ix = Math.max(0, Math.min(p.x() + t.getWidth(), q.x() + q.e().getWidth()) - Math.max(p.x(), q.x()));
            int iy = Math.max(0, Math.min(p.y() + t.getHeight(), q.y() + q.e().getHeight()) - Math.max(p.y(), q.y()));
            if (ix * iy > 0.2 * area) return "something drawn after it covers it";
        }
        return null;
    }

    private static double luminance(Color c) {
        return (0.2126 * c.getRed() + 0.7152 * c.getGreen() + 0.0722 * c.getBlue()) / 255.0;
    }

    private static int occurrences(String text, String v) {
        int n = 0;
        for (int at = text.indexOf(v); at >= 0; at = text.indexOf(v, at + v.length())) n++;
        return n;
    }
}
