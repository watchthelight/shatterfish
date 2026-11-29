package org.shatterfish.rig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.shatterfish.api.HeroClass;
import org.shatterfish.api.SeedSet;
import org.shatterfish.harness.practice.KitProfiles;
import org.shatterfish.harness.practice.Practice;
import org.shatterfish.harness.practice.PracticeBoss;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JVM flags a child that plays a Run is started with must not change the Run (docs/tooling.md,
 * "Run JVM flags").
 *
 * <p>Two things are held. The commands the direction check and the practice runner build carry the
 * flags, before the main class where a JVM reads them. And one short Run, played through the same
 * child entry point once without the flags and once with them, ends on the same chain: a chain
 * covers every record of a Run but the clock and the machine, so equal chains are the normalised
 * logs equal.
 */
class RunJvmFlagsTest {

    private static final String COMMIT = "0".repeat(40);

    /** A tuple of the smoke set, the one RunnerIsolationTest plays. */
    private static final long SEED = 3343871708117L;

    private static final long SALT = 0x5A17_5A17L;

    private static final String CAP = "80";

    private static final List<String> FLAGS = List.of("-XX:+UseSerialGC", "-Xms32m", "-XX:TieredStopAtLevel=1");

    private static void carriesTheFlags(List<String> command, String main) {
        int cp = command.indexOf("-cp");
        assertTrue(cp > 0, "a classpath: " + command);
        assertEquals(Runner.javaExecutable().toString(), command.get(0));
        assertEquals(FLAGS, command.subList(1, cp), "the Run flags sit between the executable and -cp");
        assertEquals(main, command.get(cp + 2), "the main class follows the classpath");
        assertFalse(command.stream().anyMatch(a -> a.startsWith("-Xmx")), "no heap cap");
    }

    @Test
    @DisplayName("the Run flags are the three named, with no heap cap")
    void the_flags() {
        assertEquals(FLAGS, Runner.runJvmFlags());
        List<String> head = Runner.playJvm("cp", "Main");
        assertEquals(List.of("-cp", "cp", "Main"), head.subList(head.size() - 3, head.size()));
    }

    @Test
    @DisplayName("the direction check and the practice runner start their children with the Run flags")
    void direction_and_practice_commands_carry_them() {
        var pick = new DirectionSelect.Pick(new SeedSet.Entry(SEED, HeroClass.WARRIOR, 0, SeedSet.code(SEED)), SALT);
        Path folder = Path.of("out");
        Path file = Path.of("file");
        carriesTheFlags(Direction.command(pick, folder, "cp", file, file, null, COMMIT, Brains.RANDOM, "", ""),
                DirectionPlay.class.getName());
        carriesTheFlags(PracticeRuns.command(pick, folder, "cp", file, file, null, COMMIT, Brains.RANDOM,
                new Practice(PracticeBoss.TENGU, KitProfiles.STANDARD), 80), RunOne.class.getName());
    }

    @Test
    @DisplayName("a Run played with the Run flags ends on the chain it ends on without them")
    @Timeout(value = 10, unit = TimeUnit.MINUTES)
    void flags_do_not_change_a_run(@TempDir Path plain, @TempDir Path flagged) throws Exception {
        assertEquals(0, child(plain, false).waitFor(), "the Run without the flags failed");
        assertEquals(0, child(flagged, true).waitFor(), "the Run with the flags failed");
        String without = chainOf(plain);
        assertTrue(without.matches("[0-9a-f]{64}"), "the Run without the flags ended: " + without);
        assertEquals(without, chainOf(flagged), "the Run flags changed the Run");
    }

    private static Process child(Path out, boolean flags) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Runner.javaExecutable().toString());
        if (flags) {
            command.addAll(Runner.runJvmFlags());
        }
        command.addAll(List.of("-cp", Runner.classpath(), RunOne.class.getName(),
                RunOne.SEED, Long.toString(SEED),
                RunOne.CLASS, "WARRIOR",
                RunOne.CHALLENGES, "0",
                RunOne.SALT, Long.toString(SALT),
                RunOne.OUT, out.toAbsolutePath().toString(),
                RunOne.COMMIT, COMMIT,
                RunOne.BRAIN, Brains.RANDOM,
                RunOne.BRAIN_COMMIT, COMMIT,
                RunOne.MACHINE, "test",
                RunOne.CAP, CAP));
        return new ProcessBuilder(command).directory(out.toFile()).redirectErrorStream(true).start();
    }

    private static String chainOf(Path folder) throws IOException {
        try (Stream<Path> held = Files.list(folder)) {
            List<Path> logs = held.filter(p -> p.getFileName().toString().endsWith(".jsonl")).toList();
            assertEquals(1, logs.size(), "one Run, one log, in " + folder);
            LogHeader.Read read = LogHeader.of(logs.get(0));
            assertTrue(read.complete(), "the Run ended: " + logs.get(0));
            return read.chain();
        }
    }
}
