package io.postfx;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The version of the build and the release tags must agree, or the About box shows two different versions. */
class BuildInfoTest {

    @Test
    void releaseTagMatchesTheProjectVersion() {
        for (String tag : BuildInfo.tagsAtCommit()) {
            if (tag.matches("v\\d+(\\.\\d+)*.*")) {
                assertEquals("v" + BuildInfo.version(), tag,
                        "the commit is tagged " + tag + " but pom.xml says " + BuildInfo.version() + ": set <version> to the tag (without the v)");
            }
        }
    }

    @Test
    void projectVersionIsNotOlderThanTheLastRelease() {
        String released = BuildInfo.tagVersion();
        if (!released.matches("\\d+(\\.\\d+)*")) return; // no release tag in the history of this build
        assertTrue(BuildInfo.compareVersions(BuildInfo.version(), released) >= 0,
                "pom.xml says " + BuildInfo.version() + " but " + BuildInfo.tag() + " is already released");
    }

    @Test
    void developmentBuildsAreMarked() {
        String shown = BuildInfo.shortVersion();
        if (BuildInfo.commit().equals("unknown")) {
            assertEquals(BuildInfo.version(), shown);
        } else if (BuildInfo.isRelease()) {
            assertEquals(BuildInfo.version(), shown, "a release shows exactly its version");
            assertTrue(BuildInfo.releaseStatus().contains("tag v" + BuildInfo.version()));
            assertEquals(BuildInfo.Kind.RELEASE, BuildInfo.kind());
        } else {
            assertNotEquals(BuildInfo.version(), shown, "a development build is never shown as the bare version");
            assertTrue(shown.startsWith(BuildInfo.version() + " "), shown);
            assertTrue(shown.matches(".* \\+ \\d+ commits?( \\(modified\\))?|.*\\((modified|development build|in development.*)\\)"), shown);
            String status = BuildInfo.releaseStatus();
            assertTrue(status.startsWith("Development build") || status.startsWith("Built from tag") || status.startsWith("⚠"), status);
            assertEquals(BuildInfo.Kind.DEVELOPMENT, BuildInfo.kind());
        }
    }

    @Test
    void datesAreShownInLocalTime() {
        String shown = BuildInfo.localTime("2026-12-07 10:38:52 UTC");
        assertTrue(shown.matches("\\d{1,2} Dec 2026, \\d{2}:\\d{2}"), shown);
        assertEquals(shown, BuildInfo.localTime("2026-12-07 11:38:52 +0100"));
        assertEquals("unknown", BuildInfo.localTime("unknown"));
        assertEquals("not a date", BuildInfo.localTime("not a date"));
    }

    @Test
    void versionsCompareNumerically() {
        assertTrue(BuildInfo.compareVersions("0.10.0", "0.9.1") > 0);
        assertEquals(0, BuildInfo.compareVersions("0.8.1", "0.8.1"));
        assertEquals(0, BuildInfo.compareVersions("0.9.0-SNAPSHOT", "0.9.0"));
        assertTrue(BuildInfo.compareVersions("0.8", "0.8.1") < 0);
    }
}
