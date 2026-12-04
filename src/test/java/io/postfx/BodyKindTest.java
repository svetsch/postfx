package io.postfx;

import io.postfx.engine.BodyKind;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BodyKindTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};
    private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 0x10};
    private static final byte[] PDF = "%PDF-1.7\n%âãÏÓ".getBytes(StandardCharsets.ISO_8859_1);

    @Test
    void contentTypeDecides() {
        assertEquals(BodyKind.IMAGE, BodyKind.of("image/png", PNG));
        assertEquals(BodyKind.IMAGE, BodyKind.of("Image/JPEG; q=1", JPEG));
        assertEquals(BodyKind.PDF, BodyKind.of("application/pdf", PDF));
        assertEquals(BodyKind.TEXT, BodyKind.of("image/svg+xml", "<svg/>".getBytes(StandardCharsets.UTF_8)), "SVG stays text");
        assertEquals(BodyKind.TEXT, BodyKind.of("application/json", PDF), "a declared text type is not sniffed");
    }

    @Test
    void genericTypesAreSniffed() {
        assertEquals(BodyKind.PDF, BodyKind.of("application/octet-stream", PDF));
        assertEquals(BodyKind.PDF, BodyKind.of(null, PDF));
        assertEquals(BodyKind.IMAGE, BodyKind.of("", PNG));
        assertEquals(BodyKind.IMAGE, BodyKind.of("binary/octet-stream", JPEG));
        assertEquals(BodyKind.TEXT, BodyKind.of("application/octet-stream", "hello".getBytes(StandardCharsets.UTF_8)));
        assertEquals(BodyKind.TEXT, BodyKind.of(null, new byte[0]));
    }

    @Test
    void extensions() {
        assertEquals("png", BodyKind.extension("application/octet-stream", PNG));
        assertEquals("jpg", BodyKind.extension("image/jpeg", new byte[0]));
        assertEquals("pdf", BodyKind.extension("application/pdf", PDF));
        assertEquals("svg", BodyKind.extension("image/svg+xml", new byte[0]));
        assertEquals("json", BodyKind.extension("application/problem+json", new byte[0]));
        assertEquals("xml", BodyKind.extension("text/xml; charset=utf-8", new byte[0]));
        assertEquals("txt", BodyKind.extension(null, new byte[0]));
        assertEquals("bin", BodyKind.extension("application/zip", new byte[]{'P', 'K', 3, 4}));
    }
}
