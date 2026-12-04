package io.postfx.engine;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * What a response body is, to pick its default viewer: text (Pretty / Raw / Tree), an image or a PDF document.
 * The Content-Type decides; for a missing or generic one ({@code application/octet-stream}...) the first bytes do.
 */
public enum BodyKind {
    TEXT, IMAGE, PDF;

    public boolean isBinary() {
        return this != TEXT;
    }

    public static BodyKind of(HttpResult res) {
        return res == null ? TEXT : of(res.contentType(), res.bodyBytes);
    }

    public static BodyKind of(String contentType, byte[] bytes) {
        String ct = mime(contentType);
        if (ct.equals("application/pdf") || ct.equals("application/x-pdf")) return PDF;
        // SVG is XML text: it stays in the Pretty view
        if (ct.startsWith("image/") && !ct.contains("svg")) return IMAGE;
        if (ct.isEmpty() || ct.equals("application/octet-stream") || ct.equals("binary/octet-stream")
                || ct.equals("application/download") || ct.equals("application/force-download") || ct.equals("application/x-download")) {
            String sniffed = sniff(bytes);
            if (sniffed.equals("pdf")) return PDF;
            if (!sniffed.isEmpty()) return IMAGE;
        }
        return TEXT;
    }

    /** File extension for "Save…" and "Open externally": from the Content-Type, else from the first bytes. */
    public static String extension(String contentType, byte[] bytes) {
        String ct = mime(contentType);
        String sniffed = sniff(bytes);
        if (!sniffed.isEmpty()) return sniffed;
        if (ct.equals("application/pdf")) return "pdf";
        if (ct.startsWith("image/")) {
            String sub = ct.substring(6);
            return switch (sub) {
                case "jpeg", "pjpeg" -> "jpg";
                case "svg+xml" -> "svg";
                case "x-icon", "vnd.microsoft.icon" -> "ico";
                default -> sub.replaceAll("[^a-z0-9]", "");
            };
        }
        if (ct.contains("json")) return "json";
        if (ct.contains("html")) return "html";
        if (ct.contains("xml")) return "xml";
        if (ct.contains("csv")) return "csv";
        if (ct.startsWith("text/") || ct.isEmpty()) return "txt";
        return "bin";
    }

    /** Media type without parameters, lower case ("Image/PNG; q=1" → "image/png"). */
    static String mime(String contentType) {
        if (contentType == null) return "";
        int semi = contentType.indexOf(';');
        return (semi < 0 ? contentType : contentType.substring(0, semi)).strip().toLowerCase(Locale.ROOT);
    }

    /** Recognises PDF and common image formats by their signature; "" when unknown. */
    static String sniff(byte[] b) {
        if (b == null || b.length < 4) return "";
        if (starts(b, "%PDF-")) return "pdf";
        if ((b[0] & 0xff) == 0x89 && starts(b, 1, "PNG")) return "png";
        if ((b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) return "jpg";
        if (starts(b, "GIF87a") || starts(b, "GIF89a")) return "gif";
        if (starts(b, "RIFF") && b.length >= 12 && starts(b, 8, "WEBP")) return "webp";
        if (starts(b, "II*\0") || starts(b, "MM\0*")) return "tiff";
        if (starts(b, "BM") && b.length >= 26) return "bmp";
        if (b[0] == 0 && b[1] == 0 && b[2] == 1 && b[3] == 0) return "ico";
        return "";
    }

    private static boolean starts(byte[] b, String sig) {
        return starts(b, 0, sig);
    }

    private static boolean starts(byte[] b, int offset, String sig) {
        byte[] s = sig.getBytes(StandardCharsets.ISO_8859_1);
        if (b.length < offset + s.length) return false;
        for (int i = 0; i < s.length; i++) if (b[offset + i] != s[i]) return false;
        return true;
    }
}
