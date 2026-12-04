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
        } else {
            assertTrue(shown.startsWith(BuildInfo.version() + "-dev ("), shown);
            assertTrue(BuildInfo.releaseStatus().startsWith("development build") || BuildInfo.releaseStatus().startsWith("release "),
                    BuildInfo.releaseStatus());
        }
    }

    @Test
    void versionsCompareNumerically() {
        assertTrue(BuildInfo.compareVersions("0.10.0", "0.9.1") > 0);
        assertEquals(0, BuildInfo.compareVersions("0.8.1", "0.8.1"));
        assertEquals(0, BuildInfo.compareVersions("0.9.0-SNAPSHOT", "0.9.0"));
        assertTrue(BuildInfo.compareVersions("0.8", "0.8.1") < 0);
    }
}
