package io.postfx.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** File formats of the test documents and reports: all are written from the same Markdown. */
public enum DocumentFormat {
    MARKDOWN("Markdown", "md"),
    WORD("Word", "docx"),
    TEXT("Plain text", "txt");

    public final String label;
    public final String extension;

    DocumentFormat(String label, String extension) {
        this.label = label;
        this.extension = extension;
    }

    /** The document in this format; {@code title} names Word documents (properties and footer). */
    public byte[] render(String markdown, String title) throws IOException {
        return switch (this) {
            case MARKDOWN -> markdown.getBytes(StandardCharsets.UTF_8);
            case WORD -> DocxWriter.fromMarkdown(markdown, title);
            case TEXT -> PlainTextWriter.fromMarkdown(markdown).getBytes(StandardCharsets.UTF_8);
        };
    }

    /** "md", "markdown", "docx", "word", "txt" or "text"; null when unknown. */
    public static DocumentFormat of(String id) {
        if (id == null) return null;
        return switch (id.strip().toLowerCase(Locale.ROOT)) {
            case "md", "markdown" -> MARKDOWN;
            case "docx", "word" -> WORD;
            case "txt", "text" -> TEXT;
            default -> null;
        };
    }

    /** The format of a file name by its extension, Markdown when it has none of ours. */
    public static DocumentFormat ofFileName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".docx")) return WORD;
        if (n.endsWith(".txt")) return TEXT;
        return MARKDOWN;
    }

    @Override
    public String toString() {
        return label + " (." + extension + ")";
    }
}
