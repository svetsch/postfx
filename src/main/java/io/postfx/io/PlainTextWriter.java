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
import io.postfx.io.MarkdownBlocks.Table;

import java.util.ArrayList;
import java.util.List;

/** Writes a test document as plain text: underlined headings, wrapped paragraphs, tables drawn with +-| and indented code. */
public final class PlainTextWriter {
    /** Width of paragraphs and lists. */
    static final int WIDTH = 100;
    /** Widest table before columns are wrapped. */
    static final int TABLE_WIDTH = 120;

    private PlainTextWriter() {}

    public static String fromMarkdown(String markdown) {
        StringBuilder out = new StringBuilder();
        for (Block b : MarkdownBlocks.parse(markdown)) {
            switch (b) {
                case Heading h -> heading(out, h);
                case Paragraph p -> {
                    for (String line : MarkdownBlocks.plain(p.text()).split("\n")) wrap(out, line, "", "", WIDTH);
                }
                case Table t -> table(out, t);
                case Code c -> {
                    for (String line : c.text().replace("\t", "    ").split("\n", -1)) out.append("    ").append(line).append('\n');
                }
                case ListBlock l -> {
                    for (ListItem item : l.items()) {
                        String marker = item.marker() + " ";
                        wrap(out, MarkdownBlocks.plain(item.text()).replace('\n', ' '), marker, " ".repeat(marker.length()), WIDTH);
                    }
                }
                case Quote q -> {
                    for (String line : MarkdownBlocks.plain(q.text()).split("\n")) wrap(out, line, "> ", "> ", WIDTH);
                }
                case Rule r -> out.append("-".repeat(WIDTH)).append('\n');
                case Caption c -> out.append(MarkdownBlocks.plain(c.text())).append(":\n");
            }
            // a caption introduces the code below it
            if (!(b instanceof Caption)) out.append('\n');
        }
        return out.toString().stripTrailing() + "\n";
    }

    private static void heading(StringBuilder out, Heading h) {
        String text = MarkdownBlocks.plain(h.text());
        out.append(text).append('\n');
        char under = switch (h.level()) {
            case 1 -> '=';
            case 2 -> '-';
            case 3 -> '~';
            default -> '.';
        };
        out.append(String.valueOf(under).repeat(Math.max(3, text.codePointCount(0, text.length())))).append('\n');
    }

    /** Appends {@code text} wrapped at {@code width}, the first line after {@code first}, the others after {@code next}. */
    static void wrap(StringBuilder out, String text, String first, String next, int width) {
        StringBuilder line = new StringBuilder(first);
        boolean empty = true;
        for (String word : text.strip().split(" +")) {
            if (!empty && length(line) + 1 + length(word) > width) {
                out.append(line).append('\n');
                line = new StringBuilder(next);
                empty = true;
            }
            if (!empty) line.append(' ');
            line.append(word);
            empty = false;
        }
        out.append(line.toString().stripTrailing()).append('\n');
    }

    // ------------------------------------------------------------------ tables

    private static void table(StringBuilder out, Table t) {
        int n = t.columns();
        List<List<String>> rows = new ArrayList<>();
        if (t.hasHeader()) rows.add(plainRow(t.header(), n));
        for (List<String> r : t.rows()) rows.add(plainRow(r, n));
        int[] widths = new int[n];
        for (List<String> r : rows) for (int c = 0; c < n; c++) widths[c] = Math.max(widths[c], Math.max(1, length(r.get(c))));
        fit(widths, TABLE_WIDTH - (3 * n + 1));

        String border = border(widths, '-');
        out.append(border);
        for (int k = 0; k < rows.size(); k++) {
            row(out, rows.get(k), widths, t.align());
            out.append(k == 0 && t.hasHeader() ? border(widths, '=') : border);
        }
    }

    private static List<String> plainRow(List<String> cells, int n) {
        List<String> out = new ArrayList<>();
        for (int c = 0; c < n; c++) out.add(c < cells.size() ? MarkdownBlocks.plain(cells.get(c)).replace('\n', ' ') : "");
        return out;
    }

    /** Narrows the widest columns until the table fits (no column below 8 characters). */
    static void fit(int[] widths, int available) {
        while (true) {
            int total = 0, widest = 0;
            for (int k = 0; k < widths.length; k++) {
                total += widths[k];
                if (widths[k] > widths[widest]) widest = k;
            }
            if (total <= available || widths[widest] <= 8) return;
            widths[widest]--;
        }
    }

    private static String border(int[] widths, char c) {
        StringBuilder sb = new StringBuilder("+");
        for (int w : widths) sb.append(String.valueOf(c).repeat(w + 2)).append('+');
        return sb.append('\n').toString();
    }

    private static void row(StringBuilder out, List<String> cells, int[] widths, List<Character> align) {
        List<List<String>> wrapped = new ArrayList<>();
        int height = 1;
        for (int c = 0; c < widths.length; c++) {
            List<String> lines = cellLines(cells.get(c), widths[c]);
            wrapped.add(lines);
            height = Math.max(height, lines.size());
        }
        for (int line = 0; line < height; line++) {
            StringBuilder sb = new StringBuilder("|");
            for (int c = 0; c < widths.length; c++) {
                String text = line < wrapped.get(c).size() ? wrapped.get(c).get(line) : "";
                int pad = widths[c] - length(text);
                char a = c < align.size() ? align.get(c) : 'L';
                String cell = a == 'R' ? " ".repeat(pad) + text : a == 'C' ? " ".repeat(pad / 2) + text + " ".repeat(pad - pad / 2) : text + " ".repeat(pad);
                sb.append(' ').append(cell).append(" |");
            }
            out.append(sb).append('\n');
        }
    }

    /** The lines of a cell wrapped at {@code width}; words longer than the column are cut. */
    static List<String> cellLines(String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.strip().split(" +")) {
            while (length(word) > width) {
                if (!line.isEmpty()) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                int cut = word.offsetByCodePoints(0, width);
                lines.add(word.substring(0, cut));
                word = word.substring(cut);
            }
            if (!line.isEmpty() && length(line) + 1 + length(word) > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) line.append(' ');
            line.append(word);
        }
        if (!line.isEmpty() || lines.isEmpty()) lines.add(line.toString());
        return lines;
    }

    /** Characters as shown: code points, not UTF-16 units. */
    private static int length(CharSequence s) {
        return Character.codePointCount(s, 0, s.length());
    }
}
