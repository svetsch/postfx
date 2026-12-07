package io.postfx.io;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Markdown of the test documents (headings, paragraphs, tables, fenced code, lists, quotes, rules and
 * {@code <details>} captions, with bold, italic, code and link spans) so that it can be written in other formats.
 * Descriptions written by users may hold other Markdown: what is not understood is kept as text.
 */
public final class MarkdownBlocks {
    private MarkdownBlocks() {}

    public sealed interface Block permits Heading, Paragraph, Table, Code, ListBlock, Quote, Rule, Caption {}

    /** A heading; {@code anchor} is the GitHub style id that links such as {@code [TC-01](#tc-01--log-in)} point to. */
    public record Heading(int level, String text, String anchor) implements Block {}

    /** Inline Markdown; a "\n" is a line break. */
    public record Paragraph(String text) implements Block {}

    /** Cells hold inline Markdown; {@code align} has 'L', 'R' or 'C' per column. */
    public record Table(List<String> header, List<Character> align, List<List<String>> rows) implements Block {
        public int columns() {
            int n = header.size();
            for (List<String> r : rows) n = Math.max(n, r.size());
            return n;
        }

        public boolean hasHeader() {
            return header.stream().anyMatch(h -> !h.isBlank());
        }
    }

    public record Code(String language, String text) implements Block {}

    /** {@code marker} is "-" for a bullet, "[ ]" or "[x]" for a check box, or the number of an ordered item ("1."). */
    public record ListItem(String marker, String text) {}

    public record ListBlock(List<ListItem> items) implements Block {}

    public record Quote(String text) implements Block {}

    public record Rule() implements Block {}

    /** The summary of a {@code <details>} block: the title of the code block that follows. */
    public record Caption(String text) implements Block {}

    /** A piece of text with one style. {@code link} is the target of a link ("#anchor" or a URL), else null. */
    public record Run(String text, boolean bold, boolean italic, boolean code, String link) {}

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})\\s*([\\w+#.-]*).*$");
    private static final Pattern LIST = Pattern.compile("^\\s{0,3}(?:[-*+]|(\\d{1,3}[.)]))\\s+(.*)$");
    private static final Pattern CHECKBOX = Pattern.compile("^\\[([ xX])]\\s+(.*)$");
    private static final Pattern RULE = Pattern.compile("^\\s{0,3}(?:-{3,}|\\*{3,}|_{3,})\\s*$");
    private static final Pattern SUMMARY = Pattern.compile("^\\s*<details>\\s*<summary>(.*?)</summary>.*$");
    private static final Pattern ALIGN_CELL = Pattern.compile("^\\s*:?-{1,}:?\\s*$");
    private static final Pattern LINK = Pattern.compile("^\\[([^\\]]*)]\\(([^)\\s]+)\\)");

    // ------------------------------------------------------------------ blocks

    public static List<Block> parse(String markdown) {
        List<Block> out = new ArrayList<>();
        String[] lines = (markdown == null ? "" : markdown).replace("\r", "").split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            if (line.isBlank() || line.strip().equals("</details>")) {
                i++;
                continue;
            }
            Matcher m;
            if ((m = FENCE.matcher(line)).matches()) {
                String fence = m.group(1);
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !isClosingFence(lines[i], fence)) {
                    if (!code.isEmpty()) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                i++; // the closing fence
                out.add(new Code(m.group(2), code.toString()));
                continue;
            }
            if ((m = HEADING.matcher(line)).matches()) {
                String text = m.group(2);
                out.add(new Heading(m.group(1).length(), text, anchor(plain(text))));
                i++;
                continue;
            }
            if ((m = SUMMARY.matcher(line)).matches()) {
                out.add(new Caption(m.group(1)));
                i++;
                continue;
            }
            if (RULE.matcher(line).matches()) {
                out.add(new Rule());
                i++;
                continue;
            }
            if (line.stripLeading().startsWith("|")) {
                List<String> rows = new ArrayList<>();
                while (i < lines.length && lines[i].stripLeading().startsWith("|")) rows.add(lines[i++]);
                out.add(table(rows));
                continue;
            }
            if (LIST.matcher(line).matches()) {
                List<ListItem> items = new ArrayList<>();
                while (i < lines.length && (m = LIST.matcher(lines[i])).matches()) {
                    String marker = m.group(1) != null ? m.group(1) : "-";
                    String text = m.group(2);
                    Matcher cb = CHECKBOX.matcher(text);
                    if (m.group(1) == null && cb.matches()) {
                        marker = cb.group(1).isBlank() ? "[ ]" : "[x]";
                        text = cb.group(2);
                    }
                    items.add(new ListItem(marker, joinLines(List.of(text))));
                    i++;
                }
                out.add(new ListBlock(items));
                continue;
            }
            if (line.stripLeading().startsWith(">")) {
                List<String> quote = new ArrayList<>();
                while (i < lines.length && lines[i].stripLeading().startsWith(">")) {
                    quote.add(lines[i].stripLeading().substring(1).replaceFirst("^ ", ""));
                    i++;
                }
                out.add(new Quote(joinLines(quote)));
                continue;
            }
            List<String> para = new ArrayList<>();
            while (i < lines.length && !lines[i].isBlank() && (para.isEmpty() || !startsBlock(lines[i]))) para.add(lines[i++]);
            out.add(new Paragraph(joinLines(para)));
        }
        return out;
    }

    private static boolean isClosingFence(String line, String fence) {
        String s = line.strip();
        return s.length() >= fence.length() && s.chars().allMatch(c -> c == fence.charAt(0));
    }

    private static boolean startsBlock(String line) {
        return FENCE.matcher(line).matches() || HEADING.matcher(line).matches() || SUMMARY.matcher(line).matches()
                || RULE.matcher(line).matches() || line.stripLeading().startsWith("|") || LIST.matcher(line).matches()
                || line.stripLeading().startsWith(">");
    }

    /** Joins source lines: a line ending with two spaces (or a backslash) is a line break, others flow together. */
    private static String joinLines(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < lines.size(); k++) {
            String l = lines.get(k);
            boolean hardBreak = l.endsWith("  ") || l.endsWith("\\") && !l.endsWith("\\\\");
            String content = l.endsWith("\\") && hardBreak ? l.substring(0, l.length() - 1) : l;
            sb.append(content.strip());
            if (k < lines.size() - 1) sb.append(hardBreak ? "\n" : " ");
        }
        return sb.toString();
    }

    private static Table table(List<String> lines) {
        List<List<String>> rows = new ArrayList<>();
        for (String l : lines) rows.add(cells(l));
        List<String> header = List.of();
        List<Character> align = new ArrayList<>();
        if (rows.size() >= 2 && rows.get(1).stream().allMatch(c -> ALIGN_CELL.matcher(c).matches())) {
            header = rows.get(0);
            for (String c : rows.get(1)) {
                String s = c.strip();
                align.add(s.startsWith(":") && s.endsWith(":") ? 'C' : s.endsWith(":") ? 'R' : 'L');
            }
            rows = new ArrayList<>(rows.subList(2, rows.size()));
        }
        Table t = new Table(header, align, rows);
        while (align.size() < t.columns()) align.add('L');
        return t;
    }

    /** Cells of a table row: "\|" is a pipe inside a cell and "\\" a backslash. */
    public static List<String> cells(String line) {
        String s = line.strip();
        if (s.startsWith("|")) s = s.substring(1);
        List<String> out = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean closed = false;
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            closed = false;
            if (c == '\\' && k + 1 < s.length() && (s.charAt(k + 1) == '|' || s.charAt(k + 1) == '\\')) {
                cell.append(s.charAt(++k));
            } else if (c == '|') {
                out.add(cell.toString().strip());
                cell.setLength(0);
                closed = true;
            } else {
                cell.append(c);
            }
        }
        if (!closed || !cell.toString().isBlank()) out.add(cell.toString().strip());
        return out;
    }

    // ------------------------------------------------------------------ inline

    /** The styled pieces of inline Markdown. */
    public static List<Run> inline(String text) {
        List<Run> out = new ArrayList<>();
        inline(text == null ? "" : text, false, false, null, out);
        return merge(out);
    }

    /** The text of inline Markdown without its markup. */
    public static String plain(String text) {
        StringBuilder sb = new StringBuilder();
        for (Run r : inline(text)) sb.append(r.text());
        return sb.toString();
    }

    /** GitHub style anchor of a heading text: lower case, punctuation removed, spaces to dashes. */
    public static String anchor(String headingText) {
        return headingText.toLowerCase().replaceAll("[^\\p{L}\\p{N} _-]", "").trim().replace(' ', '-');
    }

    private static void inline(String s, boolean bold, boolean italic, String link, List<Run> out) {
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            // backslash escapes of punctuation
            if (c == '\\' && i + 1 < s.length() && isPunct(s.charAt(i + 1))) {
                buf.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            // entities written by the exporter
            if (c == '&') {
                String ent = s.startsWith("&lt;", i) ? "<" : s.startsWith("&gt;", i) ? ">" : s.startsWith("&amp;", i) ? "&"
                        : s.startsWith("&quot;", i) ? "\"" : null;
                if (ent != null) {
                    buf.append(ent);
                    i = s.indexOf(';', i) + 1;
                    continue;
                }
            }
            if (c == '`') {
                int ticks = 0;
                while (i + ticks < s.length() && s.charAt(i + ticks) == '`') ticks++;
                String fence = "`".repeat(ticks);
                int end = s.indexOf(fence, i + ticks);
                if (end > 0) {
                    flush(buf, bold, italic, false, link, out);
                    String code = s.substring(i + ticks, end);
                    if (code.length() > 1 && code.startsWith(" ") && code.endsWith(" ")) code = code.substring(1, code.length() - 1);
                    out.add(new Run(code, bold, italic, true, link));
                    i = end + ticks;
                    continue;
                }
            }
            if (c == '[' && link == null) {
                Matcher m = LINK.matcher(s.substring(i));
                if (m.find()) {
                    flush(buf, bold, italic, false, link, out);
                    inline(m.group(1), bold, italic, m.group(2), out);
                    i += m.end();
                    continue;
                }
            }
            if ((c == '*' || c == '_') && s.startsWith(String.valueOf(c).repeat(2), i)) {
                String marker = String.valueOf(c).repeat(2);
                int end = s.indexOf(marker, i + 2);
                if (end > i + 2 && opens(s, i, 2) && !Character.isWhitespace(s.charAt(end - 1))) {
                    flush(buf, bold, italic, false, link, out);
                    inline(s.substring(i + 2, end), true, italic, link, out);
                    i = end + 2;
                    continue;
                }
            }
            if ((c == '*' || c == '_') && opens(s, i, 1)) {
                int end = closing(s, i + 1, c);
                if (end > 0) {
                    flush(buf, bold, italic, false, link, out);
                    inline(s.substring(i + 1, end), bold, true, link, out);
                    i = end + 1;
                    continue;
                }
            }
            buf.append(c);
            i++;
        }
        flush(buf, bold, italic, false, link, out);
    }

    /** A marker opens emphasis at the start, after a space or an opening bracket, and before a non-space. */
    private static boolean opens(String s, int i, int len) {
        if (i + len >= s.length() || Character.isWhitespace(s.charAt(i + len))) return false;
        return i == 0 || Character.isWhitespace(s.charAt(i - 1)) || "(\"'".indexOf(s.charAt(i - 1)) >= 0;
    }

    /** The closing single marker: after a non-space, before the end, a space or punctuation. */
    private static int closing(String s, int from, char marker) {
        for (int k = from + 1; k < s.length(); k++) {
            if (s.charAt(k) != marker) continue;
            if (k + 1 < s.length() && s.charAt(k + 1) == marker) {
                k++;
                continue;
            }
            boolean before = !Character.isWhitespace(s.charAt(k - 1));
            boolean after = k + 1 == s.length() || Character.isWhitespace(s.charAt(k + 1)) || ".,;:!?)\"'".indexOf(s.charAt(k + 1)) >= 0;
            if (before && after) return k;
        }
        return -1;
    }

    private static boolean isPunct(char c) {
        return c < 128 && "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~".indexOf(c) >= 0;
    }

    private static void flush(StringBuilder buf, boolean bold, boolean italic, boolean code, String link, List<Run> out) {
        if (buf.isEmpty()) return;
        out.add(new Run(buf.toString(), bold, italic, code, link));
        buf.setLength(0);
    }

    private static List<Run> merge(List<Run> runs) {
        List<Run> out = new ArrayList<>();
        for (Run r : runs) {
            if (!out.isEmpty()) {
                Run last = out.get(out.size() - 1);
                if (last.bold() == r.bold() && last.italic() == r.italic() && last.code() == r.code() && java.util.Objects.equals(last.link(), r.link())) {
                    out.set(out.size() - 1, new Run(last.text() + r.text(), r.bold(), r.italic(), r.code(), r.link()));
                    continue;
                }
            }
            out.add(r);
        }
        return out;
    }
}
