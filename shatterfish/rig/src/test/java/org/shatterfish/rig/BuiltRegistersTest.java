package org.shatterfish.rig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The registers that only repeat what the code or a folder says are built when the site is built, and no
 * committed copy of them exists (issue #489). A copy that two stories each edit merges cleanly in git and then
 * fails CI, because "125 to 126" on both branches is right for neither. This holds the wiring: the placeholders are
 * on the pages, the hook that fills them is registered, and the typed forms have not come back.
 */
class BuiltRegistersTest {

    private static final Path DOCS = SeedSetsTest.ROOT.resolve("docs");

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("the hook is registered, and the heuristics page carries the marker and no typed counts line")
    void heuristics_counts_are_built() throws IOException {
        String mkdocs = read(SeedSetsTest.ROOT.resolve("mkdocs.yml"));
        assertTrue(mkdocs.contains("docs/hooks/built_registers.py"), "mkdocs.yml registers the hook");
        assertTrue(Files.isRegularFile(SeedSetsTest.ROOT.resolve("docs/hooks/built_registers.py")));
        String page = read(DOCS.resolve("brain-rules.md"));
        assertEquals(1, page.split(Pattern.quote(HeuristicIndex.SUMMARY_MARKER), -1).length - 1,
                "docs/brain-rules.md holds the counts marker once");
        assertFalse(Pattern.compile("(?m)^Heuristics found: [0-9]+").matcher(page).find(),
                "the counts line is built from the rows, never typed");
    }

    @Test
    @DisplayName("the win-rate page keeps the link count of its own date, with no markers for a test to rewrite")
    void win_rate_page_holds_history_only() throws IOException {
        String page = read(DOCS.resolve("results/2026-10-27-7-10-the-measured-win-rate.md"));
        assertFalse(page.contains("<!-- links:begin -->"), "the live link count is not written into a dated page");
        Matcher closed = Pattern.compile("\\| heuristics found \\| 71 \\| 80 \\|").matcher(page);
        assertTrue(closed.find(), "the figures of 2026-10-27 stay as history");
    }

    @Test
    @DisplayName("dated results pages are built into the index and left out of the nav, and every one of them can be listed")
    void results_are_built_not_written() throws IOException {
        String index = read(DOCS.resolve("results/index.md"));
        assertTrue(index.contains("<!-- results-list -->"), "docs/results/index.md holds the marker the site build fills");
        String mkdocs = read(SeedSetsTest.ROOT.resolve("mkdocs.yml"));
        assertTrue(mkdocs.contains("/results/2*.md"), "mkdocs.yml leaves dated results pages out of the nav");
        assertFalse(Pattern.compile("(?m)^\\s+- .*results/2\\d{3}-").matcher(mkdocs).find(),
                "a dated results page is not added to the nav by hand: the hook lists it");
        Pattern name = Pattern.compile("\\d{4}-\\d{2}-\\d{2}-[A-Za-z0-9]+([-.][A-Za-z0-9]+)*\\.md");
        List<String> problems = new ArrayList<>();
        try (Stream<Path> files = Files.list(DOCS.resolve("results"))) {
            for (Path file : files.filter(f -> f.getFileName().toString().startsWith("2")).sorted().toList()) {
                String fileName = file.getFileName().toString();
                if (!name.matcher(fileName).matches()) {
                    problems.add(fileName + ": a dated results page is <yyyy-mm-dd>-<slug>.md, or the hook cannot list it");
                }
                boolean titled = Files.readAllLines(file, StandardCharsets.UTF_8).stream().anyMatch(line -> line.startsWith("# "));
                if (!titled) {
                    problems.add(fileName + ": no '# Title' line for the list to show");
                }
            }
        }
        assertEquals(List.of(), problems);
    }
}
