package com.tentamus.lims.labsetup.service;

import static org.junit.jupiter.api.Assertions.*;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.tentamus.lims.core.documents.JasperTemplates;
import com.tentamus.lims.core.files.DocumentStore;
import com.tentamus.lims.core.web.RuleException;
import com.tentamus.lims.invoicing.service.InvoiceDocument;
import com.tentamus.lims.invoicing.service.InvoiceJasper;
import com.tentamus.lims.labsetup.domain.ReportDesign;
import com.tentamus.lims.reports.domain.CoaContent;
import com.tentamus.lims.reports.service.CoaJasper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.sf.jasperreports.engine.JasperPrint;
import org.junit.jupiter.api.Test;

/** Templates designed in Jaspersoft Studio (2026-11-24): what an upload may hold, and that every checked value shows. */
class JasperTemplatesTest {
    private static final Map<String, Object> LAB = Map.of("site_name", "Example Lab", "address", "1 Lab Street", "accreditation_statement", "");

    private static byte[] starter(String type) { return new ReportTemplateService(null, null, null, null, null, null).starter(type); }

    private static String refusal(Runnable r) {
        try { r.run(); } catch (RuleException e) { return e.getMessage(); }
        return null;
    }

    private static CoaContent specimen() { return Specimen.coa(LAB, null, Map.of("id", "x", "template_name", "Specimen"), ReportDesign.defaults("COA")); }

    private static JasperPrint coaPrint(byte[] jrxml) {
        JasperTemplates.check(jrxml, CoaJasper.CONTRACT);
        return CoaJasper.print(jrxml, DocumentStore.sha256(jrxml), specimen(), "", true);
    }

    @Test
    void theStartersPassAndShowEverything() throws Exception {
        byte[] coa = starter("COA");
        assertEquals(0, JasperTemplates.check(coa, CoaJasper.CONTRACT).photos());
        JasperPrint print = coaPrint(coa);
        assertEquals(List.of(), JasperTemplates.fontProblems(print));
        assertEquals(List.of(), JasperTemplates.check(print, new ArrayList<>(specimen().expectedCells().values())));
        // the PDF really holds the special characters (the DejaVu fonts are embedded)
        PdfReader r = new PdfReader(JasperTemplates.pdf(print));
        String text = new PdfTextExtractor(r).getTextFromPage(1);
        assertTrue(text.contains("µg/g"), text);
        assertTrue(text.contains("≤ 0.5"), text);

        byte[] inv = starter("Invoice");
        JasperTemplates.check(inv, InvoiceJasper.CONTRACT);
        InvoiceDocument.Data data = Specimen.invoice(LAB);
        JasperPrint ip = InvoiceJasper.print(inv, DocumentStore.sha256(inv), data, true, null, "Tentamus North America");
        assertEquals(List.of(), JasperTemplates.check(ip, InvoiceJasper.expected(data)));
        assertEquals(List.of(), JasperTemplates.fontProblems(ip));
    }

    @Test
    void noCodeQueriesOrOutsideFiles() {
        JasperTemplates.Contract c = CoaJasper.CONTRACT;
        Set<String> vars = Set.of("PAGE_NUMBER");
        assertNull(JasperTemplates.expressionProblem("\"Report \" + $P{report_id}.toUpperCase() + ($F{label}.isEmpty() ? \"\" : \" (\" + $F{label} + \")\")", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("new java.io.File(\"C:/secret\").delete()", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("Runtime.getRuntime().exec(\"calc\")", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("$F{analyte}.getClass().getClassLoader()", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("$P{REPORT_CONNECTION}", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("$R{secret.key}", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("$F{password}", c, vars));
        assertNotNull(JasperTemplates.expressionProblem("System.getenv(\"DATABASE_URL\")", c, vars));

        String coa = new String(starter("COA"), StandardCharsets.UTF_8);
        String query = coa.replace("<field name=\"test_name\"", "<query language=\"sql\"><![CDATA[SELECT * FROM app_user]]></query>\n\t<field name=\"test_name\"");
        assertTrue(refusal(() -> JasperTemplates.check(query.getBytes(StandardCharsets.UTF_8), c)).contains("<query>"));
        String fileImage = coa.replace("<expression><![CDATA[$P{logo}]]></expression>", "<expression><![CDATA[\"C:/Windows/win.ini\"]]></expression>");
        assertTrue(refusal(() -> JasperTemplates.check(fileImage.getBytes(StandardCharsets.UTF_8), c)).contains("an image must show one of"));
        String sub = coa.replace("<element kind=\"line\" x=\"0\" y=\"90\"", "<element kind=\"subreport\" x=\"0\" y=\"90\"");
        assertTrue(refusal(() -> JasperTemplates.check(sub.getBytes(StandardCharsets.UTF_8), c)).contains("subreport element is not allowed"));
        String scriptlet = coa.replace("<jasperReport name=\"LIMS3 COA\"", "<jasperReport scriptletClass=\"evil.Scriptlet\" name=\"LIMS3 COA\"");
        assertTrue(refusal(() -> JasperTemplates.check(scriptlet.getBytes(StandardCharsets.UTF_8), c)).contains("scriptletClass"));
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///C:/Windows/win.ini\">]><jasperReport>&e;</jasperReport>";
        assertTrue(refusal(() -> JasperTemplates.check(xxe.getBytes(StandardCharsets.UTF_8), c)).contains("not a template file"));
    }

    @Test
    void aHiddenResultIsCaught() {
        String coa = new String(starter("COA"), StandardCharsets.UTF_8);
        String reported = "<element kind=\"textField\" x=\"150\" y=\"2\" width=\"70\" height=\"12\" bold=\"true\" hTextAlign=\"Right\">";
        assertTrue(coa.contains(reported));
        // white on white
        JasperPrint white = coaPrint(coa.replace(reported, reported.replace("bold=\"true\"", "bold=\"true\" forecolor=\"#FFFFFF\"")).getBytes(StandardCharsets.UTF_8));
        List<String> w = JasperTemplates.check(white, new ArrayList<>(specimen().expectedCells().values()));
        assertTrue(w.stream().anyMatch(p -> p.contains("0.012") && p.contains("too faint")), w.toString());
        // covered by a box drawn after it
        String box = "<element kind=\"rectangle\" mode=\"Opaque\" x=\"150\" y=\"0\" width=\"70\" height=\"16\" backcolor=\"#FFFFFF\"/>";
        String covered = coa.replace("<element kind=\"line\" positionType=\"Float\" x=\"0\" y=\"15\" width=\"540\"", box + "\n\t\t\t<element kind=\"line\" positionType=\"Float\" x=\"0\" y=\"15\" width=\"540\"");
        List<String> cv = JasperTemplates.check(coaPrint(covered.getBytes(StandardCharsets.UTF_8)), new ArrayList<>(specimen().expectedCells().values()));
        assertTrue(cv.stream().anyMatch(p -> p.contains("0.012") && p.contains("covers it")), cv.toString());
        // a result left off the template
        String missing = coa.replace("<expression><![CDATA[$F{reported}]]></expression>", "<expression><![CDATA[$F{analyte}]]></expression>");
        assertFalse(JasperTemplates.check(coaPrint(missing.getBytes(StandardCharsets.UTF_8)), new ArrayList<>(specimen().expectedCells().values())).isEmpty());
        // a font the PDF cannot embed
        String arial = coa.replace("fontName=\"DejaVu Sans\" fontSize=\"8.5\"", "fontName=\"Arial\" fontSize=\"8.5\"");
        assertFalse(JasperTemplates.fontProblems(coaPrint(arial.getBytes(StandardCharsets.UTF_8))).isEmpty());
        // a font this computer does not have is refused the same way, not a crash (Arial on the Linux server)
        String absent = coa.replace("fontName=\"DejaVu Sans\" fontSize=\"8.5\"", "fontName=\"No Such Font\" fontSize=\"8.5\"");
        assertFalse(JasperTemplates.fontProblems(coaPrint(absent.getBytes(StandardCharsets.UTF_8))).isEmpty());
    }
}
