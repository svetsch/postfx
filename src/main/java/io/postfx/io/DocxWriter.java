package io.postfx.io;

import io.postfx.io.MarkdownBlocks.Block;
import io.postfx.io.MarkdownBlocks.Caption;
import io.postfx.io.MarkdownBlocks.Code;
import io.postfx.io.MarkdownBlocks.Heading;
import io.postfx.io.MarkdownBlocks.ListBlock;
import io.postfx.io.MarkdownBlocks.ListItem;
import io.postfx.io.MarkdownBlocks.Paragraph;
import io.postfx.io.MarkdownBlocks.Quote;
import io.postfx.io.MarkdownBlocks.Rule;
import io.postfx.io.MarkdownBlocks.Run;
import io.postfx.io.MarkdownBlocks.Table;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a test document as a Word file (Office Open XML, .docx): styled headings that show in the navigation pane,
 * tables with a repeated header row, shaded code blocks, check boxes, links between the summary and the test cases,
 * A4 pages numbered in the footer. No library: the few XML parts are written here.
 */
public final class DocxWriter {
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    /** Width of the text on an A4 page with 2 cm margins, in twentieths of a point. */
    private static final int TEXT_WIDTH = 11906 - 2 * 1134;

    private final StringBuilder body = new StringBuilder();
    /** Heading anchor → bookmark name. */
    private final Map<String, String> bookmarks = new HashMap<>();
    /** External link URL → relationship id. */
    private final Map<String, String> links = new LinkedHashMap<>();
    private int bookmarkId;

    private DocxWriter() {}

    public static byte[] fromMarkdown(String markdown, String title) throws IOException {
        DocxWriter w = new DocxWriter();
        List<Block> blocks = MarkdownBlocks.parse(markdown);
        w.nameBookmarks(blocks);
        for (Block b : blocks) w.block(b);
        return w.zip(title == null ? "" : title);
    }

    // ------------------------------------------------------------------ blocks

    private void nameBookmarks(List<Block> blocks) {
        Set<String> used = new HashSet<>();
        for (Block b : blocks) {
            if (!(b instanceof Heading h) || h.anchor().isEmpty() || bookmarks.containsKey(h.anchor())) continue;
            // hidden bookmark (leading "_"), letters, digits and "_", at most 40 characters
            String base = "_h" + h.anchor().replaceAll("[^A-Za-z0-9]", "_");
            if (base.length() > 36) base = base.substring(0, 36);
            String name = base;
            for (int k = 2; !used.add(name); k++) name = base + k;
            bookmarks.put(h.anchor(), name);
        }
    }

    private void block(Block b) {
        switch (b) {
            case Heading h -> heading(h);
            case Paragraph p -> paragraph("Normal", "", runs(p.text(), ""));
            case Table t -> table(t);
            case Code c -> code(c.text());
            case ListBlock l -> {
                for (int k = 0; k < l.items().size(); k++) listItem(l.items().get(k), k == l.items().size() - 1);
            }
            case Quote q -> paragraph("Quote", "", runs(q.text(), ""));
            case Rule r -> paragraph("Rule", "", "");
            case Caption c -> paragraph("CodeCaption", "", runs(c.text(), ""));
        }
    }

    private void heading(Heading h) {
        String style = switch (h.level()) {
            case 1 -> "Title";
            case 2 -> "Heading1";
            case 3 -> "Heading2";
            case 4 -> "Heading3";
            default -> "Heading4";
        };
        String bookmark = bookmarks.get(h.anchor());
        StringBuilder content = new StringBuilder();
        int id = bookmarkId++;
        if (bookmark != null) content.append("<w:bookmarkStart w:id=\"").append(id).append("\" w:name=\"").append(bookmark).append("\"/>");
        content.append(runs(h.text(), ""));
        if (bookmark != null) content.append("<w:bookmarkEnd w:id=\"").append(id).append("\"/>");
        paragraph(style, "", content.toString());
    }

    /** One list item; the last one keeps the usual space after a paragraph. */
    private void listItem(ListItem item, boolean last) {
        String marker = switch (item.marker()) {
            case "-" -> "•";
            case "[ ]" -> "☐";
            case "[x]" -> "☑";
            default -> item.marker();
        };
        String markerRun = "<w:r>" + (marker.length() == 1 && !marker.equals("•") ? "<w:rPr><w:rFonts w:ascii=\"Segoe UI Symbol\" w:hAnsi=\"Segoe UI Symbol\"/></w:rPr>" : "")
                + "<w:t xml:space=\"preserve\">" + esc(marker) + "</w:t></w:r><w:r><w:tab/></w:r>";
        paragraph("ListItem", last ? "<w:spacing w:after=\"160\"/>" : "", markerRun + runs(item.text(), ""));
    }

    private void code(String text) {
        StringBuilder sb = new StringBuilder();
        String[] lines = text.replace("\t", "    ").split("\n", -1);
        for (int k = 0; k < lines.length; k++) {
            if (k > 0) sb.append("<w:r><w:br/></w:r>");
            if (!lines[k].isEmpty()) sb.append("<w:r><w:t xml:space=\"preserve\">").append(esc(lines[k])).append("</w:t></w:r>");
        }
        paragraph("CodeBlock", "", sb.toString());
    }

    private void paragraph(String style, String extraProps, String content) {
        body.append("<w:p><w:pPr><w:pStyle w:val=\"").append(style).append("\"/>").append(extraProps).append("</w:pPr>")
                .append(content).append("</w:p>\n");
    }

    private void table(Table t) {
        int n = t.columns();
        if (n == 0) return;
        int[] widths = columnWidths(t, n);
        body.append("<w:tbl><w:tblPr><w:tblStyle w:val=\"PostFxTable\"/><w:tblW w:w=\"").append(TEXT_WIDTH).append("\" w:type=\"dxa\"/>")
                .append("<w:tblLayout w:type=\"fixed\"/><w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"0\" ")
                .append("w:lastColumn=\"0\" w:noHBand=\"1\" w:noVBand=\"1\"/></w:tblPr><w:tblGrid>");
        for (int w : widths) body.append("<w:gridCol w:w=\"").append(w).append("\"/>");
        body.append("</w:tblGrid>\n");
        if (t.hasHeader()) row(t.header(), t.align(), widths, true);
        for (List<String> r : t.rows()) row(r, t.align(), widths, false);
        body.append("</w:tbl>\n");
        paragraph("AfterTable", "", "");
    }

    private void row(List<String> cells, List<Character> align, int[] widths, boolean header) {
        body.append("<w:tr>");
        if (header) body.append("<w:trPr><w:tblHeader/><w:cantSplit/></w:trPr>");
        else body.append("<w:trPr><w:cantSplit/></w:trPr>");
        for (int c = 0; c < widths.length; c++) {
            String text = c < cells.size() ? cells.get(c) : "";
            body.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(widths[c]).append("\" w:type=\"dxa\"/>");
            if (header) body.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EEF1F5\"/>");
            body.append("</w:tcPr>");
            char a = c < align.size() ? align.get(c) : 'L';
            String jc = a == 'R' ? "<w:jc w:val=\"right\"/>" : a == 'C' ? "<w:jc w:val=\"center\"/>" : "";
            body.append("<w:p><w:pPr><w:pStyle w:val=\"TableText\"/>").append(jc).append("</w:pPr>")
                    .append(runs(text, header ? "<w:b/>" : "")).append("</w:p></w:tc>");
        }
        body.append("</w:tr>\n");
    }

    /** Approximate width of one character of table text (9.5 pt), in twentieths of a point, and the cell margins. */
    private static final int CHAR = 100, PADDING = 220;

    /**
     * Column widths from their content: every column is at least as wide as its longest word (so "Method" or "POST"
     * never break), what is left goes to the columns with long text, in proportion to it.
     */
    static int[] columnWidths(Table t, int n) {
        int[] min = new int[n];
        int[] natural = new int[n];
        List<List<String>> all = new ArrayList<>();
        if (t.hasHeader()) all.add(t.header());
        all.addAll(t.rows());
        for (List<String> r : all) {
            for (int c = 0; c < n && c < r.size(); c++) {
                String plain = MarkdownBlocks.plain(r.get(c));
                int longestWord = 0;
                for (String word : plain.split("\\s+")) longestWord = Math.max(longestWord, word.codePointCount(0, word.length()));
                min[c] = Math.max(min[c], Math.min(longestWord, 24) * CHAR + PADDING);
                natural[c] = Math.max(natural[c], Math.min(plain.codePointCount(0, plain.length()), 80) * CHAR + PADDING);
            }
        }
        int[] widths = new int[n];
        int minSum = 0, naturalSum = 0;
        for (int c = 0; c < n; c++) {
            min[c] = Math.max(min[c], 3 * CHAR + PADDING);
            natural[c] = Math.max(natural[c], min[c]);
            minSum += min[c];
            naturalSum += natural[c];
        }
        if (naturalSum <= TEXT_WIDTH) {
            // everything fits on one line: share the spare width in proportion
            for (int c = 0; c < n; c++) widths[c] = (int) ((long) natural[c] * TEXT_WIDTH / naturalSum);
        } else if (minSum >= TEXT_WIDTH) {
            for (int c = 0; c < n; c++) widths[c] = (int) ((long) min[c] * TEXT_WIDTH / minSum);
        } else {
            int extra = TEXT_WIDTH - minSum, wanted = naturalSum - minSum;
            for (int c = 0; c < n; c++) widths[c] = min[c] + (int) ((long) (natural[c] - min[c]) * extra / wanted);
        }
        int sum = 0;
        for (int w : widths) sum += w;
        widths[n - 1] += TEXT_WIDTH - sum;
        return widths;
    }

    // ------------------------------------------------------------------ runs

    /** The runs of inline Markdown; {@code baseProps} (e.g. bold) applies to all of them. */
    private String runs(String markdown, String baseProps) {
        StringBuilder sb = new StringBuilder();
        for (Run r : MarkdownBlocks.inline(markdown)) {
            StringBuilder props = new StringBuilder();
            if (r.link() != null) props.append("<w:rStyle w:val=\"Hyperlink\"/>");
            else if (r.code()) props.append("<w:rStyle w:val=\"InlineCode\"/>");
            props.append(baseProps);
            if (r.bold() && !baseProps.contains("<w:b/>")) props.append("<w:b/>");
            if (r.italic()) props.append("<w:i/>");
            String run = textRuns(r.text(), props.toString());
            if (r.link() == null) {
                sb.append(run);
            } else if (r.link().startsWith("#")) {
                String bm = bookmarks.get(r.link().substring(1));
                sb.append(bm == null ? run : "<w:hyperlink w:anchor=\"" + bm + "\" w:history=\"1\">" + run + "</w:hyperlink>");
            } else if (r.link().matches("(?i)https?://.*|mailto:.*")) {
                String id = links.computeIfAbsent(r.link(), u -> "rIdLink" + (links.size() + 1));
                sb.append("<w:hyperlink r:id=\"").append(id).append("\" w:history=\"1\">").append(run).append("</w:hyperlink>");
            } else {
                sb.append(run);
            }
        }
        return sb.toString();
    }

    /** One run per line of {@code text}, with line breaks between them. */
    private static String textRuns(String text, String props) {
        StringBuilder sb = new StringBuilder();
        String rPr = props.isEmpty() ? "" : "<w:rPr>" + props + "</w:rPr>";
        String[] lines = text.split("\n", -1);
        for (int k = 0; k < lines.length; k++) {
            sb.append("<w:r>").append(rPr);
            if (k > 0) sb.append("<w:br/>");
            if (!lines[k].isEmpty()) sb.append("<w:t xml:space=\"preserve\">").append(esc(lines[k])).append("</w:t>");
            sb.append("</w:r>");
        }
        return sb.toString();
    }

    /** XML text: markup characters escaped, characters XML 1.0 does not allow removed. */
    static String esc(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> {
                    if (Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                        sb.append(c).append(s.charAt(++i));
                    } else if (c == '\t' || c >= 0x20 && c != 0xFFFE && c != 0xFFFF && !Character.isSurrogate(c)) {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ package

    private byte[] zip(String title) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            put(z, "[Content_Types].xml", CONTENT_TYPES);
            put(z, "_rels/.rels", ROOT_RELS);
            put(z, "docProps/core.xml", core(title));
            put(z, "docProps/app.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                    + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\"><Application>PostFX</Application></Properties>");
            put(z, "word/_rels/document.xml.rels", documentRels());
            put(z, "word/document.xml", document());
            put(z, "word/styles.xml", STYLES);
            put(z, "word/settings.xml", SETTINGS);
            put(z, "word/footer1.xml", footer(title));
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream z, String name, String content) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(content.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }

    private String document() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:document xmlns:w=\"" + W + "\" xmlns:r=\"" + R + "\"><w:body>\n" + body
                + "<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rIdFooter\"/>"
                + "<w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"567\" w:footer=\"567\" w:gutter=\"0\"/>"
                + "</w:sectPr></w:body></w:document>";
    }

    private String documentRels() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rIdStyles\" Type=\"" + R + "/styles\" Target=\"styles.xml\"/>"
                + "<Relationship Id=\"rIdSettings\" Type=\"" + R + "/settings\" Target=\"settings.xml\"/>"
                + "<Relationship Id=\"rIdFooter\" Type=\"" + R + "/footer\" Target=\"footer1.xml\"/>");
        links.forEach((url, id) -> sb.append("<Relationship Id=\"").append(id).append("\" Type=\"").append(R)
                .append("/hyperlink\" Target=\"").append(esc(url)).append("\" TargetMode=\"External\"/>"));
        return sb.append("</Relationships>").toString();
    }

    private static String core(String title) {
        String now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" "
                + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" "
                + "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">"
                + "<dc:title>" + esc(title) + "</dc:title><dc:creator>PostFX</dc:creator>"
                + "<dcterms:created xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:created>"
                + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:modified></cp:coreProperties>";
    }

    private static String footer(String title) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:ftr xmlns:w=\"" + W + "\" xmlns:r=\"" + R + "\"><w:p><w:pPr><w:pStyle w:val=\"Footer\"/>"
                + "<w:tabs><w:tab w:val=\"right\" w:pos=\"" + TEXT_WIDTH + "\"/></w:tabs></w:pPr>"
                + "<w:r><w:t xml:space=\"preserve\">" + esc(title) + "</w:t></w:r><w:r><w:tab/></w:r>"
                + "<w:r><w:t xml:space=\"preserve\">Page </w:t></w:r><w:fldSimple w:instr=\" PAGE \"><w:r><w:t>1</w:t></w:r></w:fldSimple>"
                + "<w:r><w:t xml:space=\"preserve\"> of </w:t></w:r><w:fldSimple w:instr=\" NUMPAGES \"><w:r><w:t>1</w:t></w:r></w:fldSimple>"
                + "</w:p></w:ftr>";
    }

    private static final String CONTENT_TYPES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\
            <Default Extension="xml" ContentType="application/xml"/>\
            <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>\
            <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>\
            <Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>\
            <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>\
            <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>\
            <Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>\
            </Types>""";

    private static final String ROOT_RELS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>\
            <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>\
            <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/>\
            </Relationships>""";

    private static final String SETTINGS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">\
            <w:defaultTabStop w:val="360"/><w:characterSpacingControl w:val="doNotCompress"/>\
            <w:compat><w:compatSetting w:name="compatibilityMode" w:uri="http://schemas.microsoft.com/office/word" w:val="15"/></w:compat>\
            </w:settings>""";

    private static final String STYLES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">\
            <w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:eastAsia="Calibri" w:cs="Calibri"/>\
            <w:color w:val="1F2937"/><w:sz w:val="21"/><w:szCs w:val="21"/><w:lang w:val="en-US"/></w:rPr></w:rPrDefault>\
            <w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="264" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>\
            <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>\
            <w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>\
            <w:pPr><w:keepNext/><w:pBdr><w:bottom w:val="single" w:sz="12" w:space="6" w:color="F26B21"/></w:pBdr><w:spacing w:after="200"/><w:outlineLvl w:val="0"/></w:pPr>\
            <w:rPr><w:b/><w:sz w:val="40"/><w:szCs w:val="40"/><w:color w:val="111827"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>\
            <w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="360" w:after="120"/><w:outlineLvl w:val="0"/></w:pPr>\
            <w:rPr><w:b/><w:color w:val="C2410C"/><w:sz w:val="30"/><w:szCs w:val="30"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>\
            <w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="280" w:after="100"/><w:outlineLvl w:val="1"/></w:pPr>\
            <w:rPr><w:b/><w:color w:val="111827"/><w:sz w:val="26"/><w:szCs w:val="26"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>\
            <w:pPr><w:keepNext/><w:keepLines/><w:pBdr><w:left w:val="single" w:sz="24" w:space="6" w:color="F26B21"/></w:pBdr>\
            <w:shd w:val="clear" w:color="auto" w:fill="FFF1E8"/><w:spacing w:before="240" w:after="120"/><w:outlineLvl w:val="2"/></w:pPr>\
            <w:rPr><w:b/><w:color w:val="111827"/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Heading4"><w:name w:val="heading 4"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/>\
            <w:pPr><w:keepNext/><w:spacing w:before="200" w:after="80"/><w:outlineLvl w:val="3"/></w:pPr>\
            <w:rPr><w:b/><w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="TableText"><w:name w:val="Table Text"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:spacing w:before="20" w:after="20" w:line="240" w:lineRule="auto"/></w:pPr><w:rPr><w:sz w:val="19"/><w:szCs w:val="19"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="AfterTable"><w:name w:val="After Table"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:spacing w:after="60" w:line="120" w:lineRule="exact"/></w:pPr><w:rPr><w:sz w:val="8"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="CodeBlock"><w:name w:val="Code Block"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:pBdr><w:top w:val="single" w:sz="4" w:space="4" w:color="E1E4E8"/><w:left w:val="single" w:sz="4" w:space="4" w:color="E1E4E8"/>\
            <w:bottom w:val="single" w:sz="4" w:space="4" w:color="E1E4E8"/><w:right w:val="single" w:sz="4" w:space="4" w:color="E1E4E8"/></w:pBdr>\
            <w:shd w:val="clear" w:color="auto" w:fill="F6F8FA"/><w:spacing w:before="60" w:after="180" w:line="240" w:lineRule="auto"/><w:ind w:left="96" w:right="96"/></w:pPr>\
            <w:rPr><w:rFonts w:ascii="Consolas" w:hAnsi="Consolas" w:cs="Consolas"/><w:noProof/><w:sz w:val="17"/><w:szCs w:val="17"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="CodeCaption"><w:name w:val="Code Caption"/><w:basedOn w:val="Normal"/><w:next w:val="CodeBlock"/>\
            <w:pPr><w:keepNext/><w:spacing w:before="120" w:after="40"/></w:pPr><w:rPr><w:b/><w:color w:val="6B7280"/><w:sz w:val="18"/><w:szCs w:val="18"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="ListItem"><w:name w:val="List Item"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:spacing w:after="40"/><w:ind w:left="360" w:hanging="360"/></w:pPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Quote"><w:name w:val="Quote"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:pBdr><w:left w:val="single" w:sz="18" w:space="8" w:color="F59E0B"/></w:pBdr><w:ind w:left="200"/></w:pPr>\
            <w:rPr><w:color w:val="4B5563"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Rule"><w:name w:val="Rule"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="1" w:color="D0D5DD"/></w:pBdr><w:spacing w:after="240" w:line="120" w:lineRule="exact"/></w:pPr>\
            <w:rPr><w:sz w:val="8"/></w:rPr></w:style>\
            <w:style w:type="paragraph" w:styleId="Footer"><w:name w:val="footer"/><w:basedOn w:val="Normal"/>\
            <w:pPr><w:spacing w:after="0"/></w:pPr><w:rPr><w:color w:val="6B7280"/><w:sz w:val="16"/><w:szCs w:val="16"/></w:rPr></w:style>\
            <w:style w:type="character" w:default="1" w:styleId="DefaultParagraphFont"><w:name w:val="Default Paragraph Font"/><w:uiPriority w:val="1"/><w:semiHidden/></w:style>\
            <w:style w:type="character" w:styleId="InlineCode"><w:name w:val="Inline Code"/>\
            <w:rPr><w:rFonts w:ascii="Consolas" w:hAnsi="Consolas" w:cs="Consolas"/><w:noProof/><w:color w:val="9A3412"/><w:sz w:val="19"/><w:szCs w:val="19"/>\
            <w:shd w:val="clear" w:color="auto" w:fill="F3F4F6"/></w:rPr></w:style>\
            <w:style w:type="character" w:styleId="Hyperlink"><w:name w:val="Hyperlink"/><w:rPr><w:color w:val="0563C1"/><w:u w:val="single"/></w:rPr></w:style>\
            <w:style w:type="table" w:default="1" w:styleId="TableNormal"><w:name w:val="Normal Table"/><w:semiHidden/>\
            <w:tblPr><w:tblInd w:w="0" w:type="dxa"/><w:tblCellMar><w:top w:w="0" w:type="dxa"/><w:left w:w="108" w:type="dxa"/>\
            <w:bottom w:w="0" w:type="dxa"/><w:right w:w="108" w:type="dxa"/></w:tblCellMar></w:tblPr></w:style>\
            <w:style w:type="table" w:styleId="PostFxTable"><w:name w:val="PostFX Table"/><w:basedOn w:val="TableNormal"/>\
            <w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4" w:space="0" w:color="D0D5DD"/><w:left w:val="single" w:sz="4" w:space="0" w:color="D0D5DD"/>\
            <w:bottom w:val="single" w:sz="4" w:space="0" w:color="D0D5DD"/><w:right w:val="single" w:sz="4" w:space="0" w:color="D0D5DD"/>\
            <w:insideH w:val="single" w:sz="4" w:space="0" w:color="D0D5DD"/><w:insideV w:val="single" w:sz="4" w:space="0" w:color="D0D5DD"/></w:tblBorders>\
            <w:tblCellMar><w:top w:w="40" w:type="dxa"/><w:left w:w="80" w:type="dxa"/><w:bottom w:w="40" w:type="dxa"/><w:right w:w="80" w:type="dxa"/></w:tblCellMar></w:tblPr></w:style>\
            </w:styles>""";
}
