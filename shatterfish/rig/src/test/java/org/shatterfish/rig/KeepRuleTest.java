package org.shatterfish.rig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.api.RunLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ADR-0028, the keep rule for Brain changes: every figure the decision rests on is computed here from committed data
 * and compared with the page, so the arithmetic is a test and not prose (the E6 lesson).
 *
 * <p>Four measured changes are read, 480 pairs each (standard set, six classes, the first 40 of each, salt bases 1000
 * and 3000): stories 10.42 and 10.37 from the {@code runs.tsv} files their own pages commit, stories 10.54 and 10.55
 * from the two extracts in {@code docs/results/logs/2026-11-29-keep-rule/}, whose first lines say where they came from.
 *
 * <p><b>The model of "no effect".</b> A change with no true effect is one for which the two sides of every pair are
 * exchangeable: which of the two Runs is called the candidate is a fair coin, tossed for each pair on its own. The
 * pairs themselves (how often two Runs of one seed differ, and in what) are kept as measured, so the model needs no
 * assumed tie rate and no assumed spread. Under it the old rule's keep chance is computed exactly, by counting, and so
 * is the new rule's. A change that never fires is the limit of the same model: every pair is two equal Runs.
 *
 * <p><b>The control</b> (the E7 lesson) plants four candidates on the baseline Runs of the 10.54 measurement: one that
 * does nothing, one that moves Runs both ways in equal number, one that sends 20 Runs a floor deeper and 5 a floor
 * back, and its mirror. The old rule keeps all four. The new rule accepts only the third.
 *
 * <p>Nothing here plays a Run. Two of the tables use a pseudo-random generator; its seed is fixed, and
 * {@code java.util.Random} is specified to give the same numbers on every platform.
 */
class KeepRuleTest {

    static final Path ROOT = SeedSetsTest.ROOT;

    static final Path PAGE = ROOT.resolve("docs/adr/0028-keep-rule-for-brain-changes.md");

    static final Path LOGS = ROOT.resolve("docs/results/logs");

    static final List<String> CLASSES = List.of("WARRIOR", "MAGE", "ROGUE", "HUNTRESS", "DUELIST", "CLERIC");

    // ------------------------------------------------------------------------------------------------ the rule's numbers

    /** The one-sided level of the test on the progress pairs at each of its two looks: 0.05 over both, by the union bound. */
    static final double ALPHA = 0.025;

    /** The level at which pooled reach depth 5, and pooled Goo kills, count as worse. */
    static final double GUARD = 0.05;

    /** The level at which one class's progress pairs count as worse. */
    static final double CLASS_GUARD = 0.01;

    /** The old rule's class veto: a class this many or more worse of its 80 Runs, on either column. */
    static final int OLD_VETO = 8;

    /** Simulated measurements behind each simulated figure, and the seed of the generator that draws them. */
    static final int DRAWS = 20_000;

    static final long SEED = 28L;

    // ------------------------------------------------------------------------------------------------ the data

    /** One Run's end record. */
    record Side(String cause, boolean win, long score, int depth, long turns, int bosses) {

        /** Whether the game ended the Run (a death or a win), and not the Rig. */
        boolean ended() {
            return PairScore.ENDINGS.contains(cause);
        }

        RunLog.Outcome outcome() {
            return "NONE".equals(cause) ? null : new RunLog.Outcome(win, false, score, depth, turns, cause, bosses);
        }
    }

    /** One seed, class and salt played by the baseline and by the candidate. */
    record Pair(String slice, String heroClass, long salt, String seedCode, Side baseline, Side candidate) {
    }

    /** A measured change: its name on the page and its pairs. */
    record Change(String name, List<Pair> pairs) {
    }

    /** The {@code runs.tsv} files a results page commits, as {@link TuneConfirm#table} writes them, one per slice. */
    static List<Pair> committed(String folder, String... slices) throws IOException {
        List<Pair> out = new ArrayList<>();
        for (String slice : slices) {
            Map<String, Side> current = new LinkedHashMap<>();
            Map<String, Side> candidate = new LinkedHashMap<>();
            List<String> lines = Files.readAllLines(LOGS.resolve(folder).resolve(slice).resolve("runs.tsv"), StandardCharsets.UTF_8);
            for (String line : lines.subList(1, lines.size())) {
                if (line.isEmpty()) {
                    continue;
                }
                String[] p = line.split("\t", -1);
                Side side = new Side(p[4], p[5].equals("1"), Long.parseLong(p[6]), Integer.parseInt(p[7]), Long.parseLong(p[8]),
                        Integer.parseInt(p[9]));
                (p[0].equals("candidate") ? candidate : current).put(p[1] + "\t" + p[2] + "\t" + p[3], side);
            }
            assertEquals(current.keySet(), candidate.keySet(), "every Run of " + folder + "/" + slice + " has its pair");
            String label = slice.substring(slice.lastIndexOf('-') + 1);
            for (Map.Entry<String, Side> e : current.entrySet()) {
                String[] k = e.getKey().split("\t");
                out.add(new Pair(label, k[0], Long.parseLong(k[1]), k[2], e.getValue(), candidate.get(e.getKey())));
            }
        }
        return out;
    }

    static final Path EXTRACTS = LOGS.resolve("2026-11-29-keep-rule");

    /** The rows of an extract written by {@code extract-pairs.py}, without its comment lines and its header. */
    static List<String[]> extractRows(String name) throws IOException {
        List<String[]> rows = new ArrayList<>();
        boolean header = true;
        for (String line : Files.readAllLines(EXTRACTS.resolve(name), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (header) {
                assertEquals("slice\tclass\tsalt\tseedcode\tb_cause\tb_win\tb_score\tb_depth\tb_deepest\tb_turns\tb_bosses\tb_kills"
                        + "\tc_cause\tc_win\tc_score\tc_depth\tc_deepest\tc_turns\tc_bosses\tc_kills", line, name + " has the columns this test reads");
                header = false;
                continue;
            }
            rows.add(line.split("\t", -1));
        }
        return rows;
    }

    private static Side side(String[] p, int at) {
        return new Side(p[at], p[at + 1].equals("1"), Long.parseLong(p[at + 2]), Integer.parseInt(p[at + 3]), Long.parseLong(p[at + 5]),
                Integer.parseInt(p[at + 6]));
    }

    static List<Pair> extract(String name) throws IOException {
        List<Pair> out = new ArrayList<>();
        for (String[] p : extractRows(name)) {
            out.add(new Pair(p[0], p[1], Long.parseLong(p[2]), p[3], side(p, 4), side(p, 12)));
        }
        return out;
    }

    static final String S42 = "10.42, the deaths before Goo";

    static final String S37 = "10.37, the first tuning run";

    static final String S54 = "10.54, close with the DM-100";

    static final String S55 = "10.55, the armour levers, both on";

    private static List<Change> changes;

    static synchronized List<Change> changes() throws IOException {
        if (changes == null) {
            changes = List.of(
                    new Change(S42, committed("2026-11-08-10-42-deaths-before-goo", "fix-1000", "fix-3000")),
                    new Change(S37, committed("2026-11-07-10-37-first-tuning-run", "slice-1000", "slice-3000")),
                    new Change(S54, extract("pairs-10-54.tsv")),
                    new Change(S55, extract("pairs-10-55.tsv")));
        }
        return changes;
    }

    static List<Pair> pairs(String name) throws IOException {
        return changes().stream().filter(c -> c.name().equals(name)).findFirst().orElseThrow().pairs();
    }

    // ------------------------------------------------------------------------------------------------ what "better" means

    /**
     * The progress order of ADR-0028, from the candidate's side: a win beats no win, then more bosses killed, then a
     * deeper deepest floor; at equal progress a Run the game ended beats one the Rig had to stop. Turns and score do
     * not count. Positive when the candidate is better, negative when worse, zero when equal.
     */
    static int progress(Side candidate, Side baseline) {
        if (candidate.win() != baseline.win()) {
            return candidate.win() ? 1 : -1;
        }
        if (candidate.bosses() != baseline.bosses()) {
            return Integer.compare(candidate.bosses(), baseline.bosses());
        }
        if (candidate.depth() != baseline.depth()) {
            return Integer.compare(candidate.depth(), baseline.depth());
        }
        if (candidate.ended() != baseline.ended()) {
            return candidate.ended() ? 1 : -1;
        }
        return 0;
    }

    /** Better and worse pairs; the rest are equal. */
    record Tally(int better, int worse) {

        int discordant() {
            return better + worse;
        }

        int net() {
            return better - worse;
        }

        /** The chance of this many better pairs or more, were each discordant pair a fair coin. */
        double p() {
            return upper(better, discordant());
        }

        /** The chance of this few better pairs or fewer, were each discordant pair a fair coin. */
        double pWorse() {
            return lower(better, discordant());
        }
    }

    static Tally tally(List<Pair> pairs) {
        int better = 0;
        int worse = 0;
        for (Pair pair : pairs) {
            int order = progress(pair.candidate(), pair.baseline());
            better += order > 0 ? 1 : 0;
            worse += order < 0 ? 1 : 0;
        }
        return new Tally(better, worse);
    }

    /** ADR-0012's Composite, as {@link PairScore} scores it: worse, equal, better. */
    static int[] composite(List<Pair> pairs) {
        int[] counts = new int[3];
        for (Pair pair : pairs) {
            counts[PairScore.of(pair.candidate().outcome(), pair.baseline().outcome()).halves()]++;
        }
        return counts;
    }

    /** A column of the table as pairs: up when only the candidate's Run got there, down when only the baseline's did. */
    static Tally column(List<Pair> pairs, Predicate<Side> reached) {
        int up = 0;
        int down = 0;
        for (Pair pair : pairs) {
            boolean c = reached.test(pair.candidate());
            boolean b = reached.test(pair.baseline());
            up += c && !b ? 1 : 0;
            down += b && !c ? 1 : 0;
        }
        return new Tally(up, down);
    }

    /** An arrival: the Run's deepest floor is this depth or deeper. */
    static Predicate<Side> reach(int depth) {
        return side -> side.depth() >= depth;
    }

    /** A Goo kill: read as one boss or more, which the extracts' own lists of kills confirm. */
    static final Predicate<Side> GOO = side -> side.bosses() >= 1;

    static int count(List<Pair> pairs, Predicate<Side> reached, boolean candidate) {
        return (int) pairs.stream().filter(p -> reached.test(candidate ? p.candidate() : p.baseline())).count();
    }

    static List<Pair> ofClass(List<Pair> pairs, String hero) {
        return pairs.stream().filter(p -> p.heroClass().equals(hero)).toList();
    }

    // ------------------------------------------------------------------------------------------------ binomial arithmetic

    private static final double[] LOG_FACTORIAL = new double[4001];

    static {
        for (int i = 1; i < LOG_FACTORIAL.length; i++) {
            LOG_FACTORIAL[i] = LOG_FACTORIAL[i - 1] + Math.log(i);
        }
    }

    /** The chance of {@code k} better pairs of {@code n} discordant ones when each is better with chance {@code theta}. */
    static double pmf(int n, int k, double theta) {
        if (k < 0 || k > n) {
            return 0;
        }
        if (theta <= 0) {
            return k == 0 ? 1 : 0;
        }
        if (theta >= 1) {
            return k == n ? 1 : 0;
        }
        return Math.exp(LOG_FACTORIAL[n] - LOG_FACTORIAL[k] - LOG_FACTORIAL[n - k] + k * Math.log(theta) + (n - k) * Math.log1p(-theta));
    }

    static double upper(int b, int d) {
        double sum = 0;
        for (int k = Math.max(b, 0); k <= d; k++) {
            sum += pmf(d, k, 0.5);
        }
        return Math.min(1, sum);
    }

    static double lower(int b, int d) {
        double sum = 0;
        for (int k = 0; k <= Math.min(b, d); k++) {
            sum += pmf(d, k, 0.5);
        }
        return Math.min(1, sum);
    }

    private static final Map<Long, Integer> NEEDS = new LinkedHashMap<>();

    /** The least count of better pairs of {@code d} whose chance under a fair coin is {@code alpha} or less; d + 1 when none is. */
    static synchronized int need(int d, double alpha) {
        return NEEDS.computeIfAbsent(d * 1000L + Math.round(alpha * 1000), key -> {
            double tail = 0;
            int least = d + 1;
            for (int b = d; b >= 0; b--) {
                tail += pmf(d, b, 0.5);
                if (tail > alpha) {
                    break;
                }
                least = b;
            }
            return least;
        });
    }

    /** The chance that a one-look test at {@code alpha} accepts when each discordant pair is better with chance {@code theta}. */
    static double power(int d, double theta, double alpha) {
        double sum = 0;
        for (int b = need(d, alpha); b <= d; b++) {
            sum += pmf(d, b, theta);
        }
        return sum;
    }

    /** The true net (better minus worse, in expectation) at which a one-look test accepts with chance {@code want}. */
    static double netFor(int d, double alpha, double want) {
        double lo = 0.5;
        double hi = 1.0;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) / 2;
            if (power(d, mid, alpha) < want) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return d * (2 * hi - 1);
    }

    /** The chance of better for one discordant pair that gives a true net of {@code net} over {@code d} discordant pairs. */
    static double theta(int d, double net) {
        return 0.5 + net / (2.0 * d);
    }

    /** The count of discordant pairs from which a one-look test at {@code alpha} accepts with chance {@code want} or more, and stays there. */
    static int discordantFor(double theta, double alpha, double want) {
        int last = 0;
        for (int d = 1; d <= 3000; d++) {
            if (power(d, theta, alpha) < want) {
                last = d;
            }
        }
        assertTrue(last < 3000, "the search for a sample size ended inside its range");
        return last + 1;
    }

    // ------------------------------------------------------------------------------------------------ the new rule

    enum Verdict { ACCEPT, REJECT, UNDECIDED }

    /** Whether a column, or a class, is worse: its down pairs are too many for a fair coin at {@code level}. */
    static boolean worse(Tally t, double level) {
        return t.worse() >= need(t.discordant(), level);
    }

    /** The guards that fail on these pairs: pooled reach depth 5, pooled Goo kills, and each class's progress pairs. */
    static List<String> failedGuards(List<Pair> pairs) {
        List<String> failed = new ArrayList<>();
        if (worse(column(pairs, reach(5)), GUARD)) {
            failed.add("reach depth 5");
        }
        if (worse(column(pairs, GOO), GUARD)) {
            failed.add("Goo kills");
        }
        for (String hero : CLASSES) {
            if (worse(tally(ofClass(pairs, hero)), CLASS_GUARD)) {
                failed.add(hero);
            }
        }
        return failed;
    }

    /** The first look, on the 480 pairs of stage 1. */
    static Verdict stageOne(List<Pair> pairs) {
        Tally t = tally(pairs);
        if (t.net() <= 0 || !failedGuards(pairs).isEmpty()) {
            return Verdict.REJECT;
        }
        return t.better() >= need(t.discordant(), ALPHA) ? Verdict.ACCEPT : Verdict.UNDECIDED;
    }

    /** The second and last look, on the pairs of both stages together. */
    static Verdict stageTwo(List<Pair> all) {
        Tally t = tally(all);
        return failedGuards(all).isEmpty() && t.better() >= need(t.discordant(), ALPHA) ? Verdict.ACCEPT : Verdict.REJECT;
    }

    /** The pairs whose two end records are the same: for these the change did nothing that the ending shows. */
    static int identical(List<Pair> pairs) {
        return (int) pairs.stream().filter(p -> p.candidate().equals(p.baseline())).count();
    }

    /**
     * The two-stage test without its guards, exactly: {@code d1} discordant pairs at the first look and {@code d2} more
     * at the second, each better with chance {@code theta}. Returns the chance of accept, of accept at the first look,
     * of reject at the first look, and of undecided at the first look.
     */
    static double[] twoStage(int d1, int d2, double theta) {
        int first = need(d1, ALPHA);
        int second = need(d1 + d2, ALPHA);
        double acceptOne = 0;
        double rejectOne = 0;
        double undecided = 0;
        double acceptTwo = 0;
        for (int b1 = 0; b1 <= d1; b1++) {
            double q = pmf(d1, b1, theta);
            if (b1 >= first) {
                acceptOne += q;
            } else if (2 * b1 - d1 <= 0) {
                rejectOne += q;
            } else {
                undecided += q;
                double tail = 0;
                for (int b2 = Math.max(0, second - b1); b2 <= d2; b2++) {
                    tail += pmf(d2, b2, theta);
                }
                acceptTwo += q * tail;
            }
        }
        return new double[] {acceptOne + acceptTwo, acceptOne, rejectOne, undecided};
    }

    // ------------------------------------------------------------------------------------------------ the old rule

    /**
     * The rule in use, in the words of the 10.50 page: pooled reach depth 5 and Goo kills are not worse, and no class
     * is 8 or more worse of 80 on either.
     */
    static boolean oldRuleKeeps(List<Pair> pairs) {
        Tally five = column(pairs, reach(5));
        Tally goo = column(pairs, GOO);
        boolean veto = false;
        for (String hero : CLASSES) {
            List<Pair> own = ofClass(pairs, hero);
            veto |= column(own, reach(5)).net() <= -OLD_VETO || column(own, GOO).net() <= -OLD_VETO;
        }
        return five.net() >= 0 && goo.net() >= 0 && !veto;
    }

    /**
     * The old rule on a change with no effect, exactly: every pair's two sides are swapped with chance one half, each on
     * its own, and the chance that the rule keeps the outcome is summed over all the ways. Returns the chance that it
     * keeps, and the chance that no class vetoes.
     *
     * <p>Per class, the joint distribution of (change in reach depth 5, change in Goo kills) is built pair by pair,
     * the outcomes that veto are dropped, and the six classes are convolved.
     */
    static double[] oldRuleOnNoEffect(List<Pair> pairs) {
        double[][] total = {{1}};
        int totalFive = 0;
        int totalGoo = 0;
        for (String hero : CLASSES) {
            List<int[]> moves = new ArrayList<>();
            int nFive = 0;
            int nGoo = 0;
            for (Pair pair : ofClass(pairs, hero)) {
                int five = (reach(5).test(pair.candidate()) ? 1 : 0) - (reach(5).test(pair.baseline()) ? 1 : 0);
                int goo = (GOO.test(pair.candidate()) ? 1 : 0) - (GOO.test(pair.baseline()) ? 1 : 0);
                if (five != 0 || goo != 0) {
                    moves.add(new int[] {five, goo});
                    nFive += Math.abs(five);
                    nGoo += Math.abs(goo);
                }
            }
            double[][] own = new double[2 * nFive + 1][2 * nGoo + 1];
            own[nFive][nGoo] = 1;
            for (int[] move : moves) {
                double[][] next = new double[own.length][own[0].length];
                for (int i = 0; i < own.length; i++) {
                    for (int j = 0; j < own[0].length; j++) {
                        if (own[i][j] != 0) {
                            next[i + move[0]][j + move[1]] += own[i][j] / 2;
                            next[i - move[0]][j - move[1]] += own[i][j] / 2;
                        }
                    }
                }
                own = next;
            }
            double[][] joined = new double[total.length + 2 * nFive][total[0].length + 2 * nGoo];
            for (int i = 0; i < own.length; i++) {
                for (int j = 0; j < own[0].length; j++) {
                    boolean veto = i - nFive <= -OLD_VETO || j - nGoo <= -OLD_VETO;
                    if (veto || own[i][j] == 0) {
                        continue;
                    }
                    for (int a = 0; a < total.length; a++) {
                        for (int b = 0; b < total[0].length; b++) {
                            joined[a + i][b + j] += total[a][b] * own[i][j];
                        }
                    }
                }
            }
            total = joined;
            totalFive += nFive;
            totalGoo += nGoo;
        }
        double keep = 0;
        double noVeto = 0;
        for (int a = 0; a < total.length; a++) {
            for (int b = 0; b < total[0].length; b++) {
                noVeto += total[a][b];
                if (a - totalFive >= 0 && b - totalGoo >= 0) {
                    keep += total[a][b];
                }
            }
        }
        return new double[] {keep, noVeto};
    }

    // ------------------------------------------------------------------------------------------------ simulated measurements

    /**
     * The whole new rule, guards included, on simulated measurements built from measured pairs: each discordant pair
     * comes out better with chance {@code theta} (one half is a change with no effect), and its columns go with it.
     * A second stage, when the first is undecided, is a second draw of the same pairs. Returns the share accepted over
     * both stages, the share accepted at the first, and the share rejected at the first by a guard alone.
     */
    static double[] simulated(List<Pair> pairs, double theta, long seed) {
        int n = pairs.size();
        int[] order = new int[n];
        int[] five = new int[n];
        int[] goo = new int[n];
        int[] hero = new int[n];
        for (int i = 0; i < n; i++) {
            Pair p = pairs.get(i);
            order[i] = progress(p.candidate(), p.baseline());
            five[i] = order[i] * ((reach(5).test(p.candidate()) ? 1 : 0) - (reach(5).test(p.baseline()) ? 1 : 0));
            goo[i] = order[i] * ((GOO.test(p.candidate()) ? 1 : 0) - (GOO.test(p.baseline()) ? 1 : 0));
            hero[i] = CLASSES.indexOf(p.heroClass());
        }
        Random random = new Random(seed);
        int accepted = 0;
        int acceptedOne = 0;
        int guardOnly = 0;
        for (int draw = 0; draw < DRAWS; draw++) {
            int[] t = new int[18];
            draw(t, order, five, goo, hero, theta, random);
            boolean guard = guardFails(t);
            int net = t[0] - t[1];
            if (guard || net <= 0) {
                guardOnly += guard && net > 0 ? 1 : 0;
                continue;
            }
            if (t[0] >= need(t[0] + t[1], ALPHA)) {
                accepted++;
                acceptedOne++;
                continue;
            }
            draw(t, order, five, goo, hero, theta, random);
            if (!guardFails(t) && t[0] >= need(t[0] + t[1], ALPHA)) {
                accepted++;
            }
        }
        return new double[] {accepted / (double) DRAWS, acceptedOne / (double) DRAWS, guardOnly / (double) DRAWS};
    }

    /** Adds one simulated stage to the counts: better, worse, reach 5 up and down, Goo up and down, then per class better and worse. */
    private static void draw(int[] t, int[] order, int[] five, int[] goo, int[] hero, double theta, Random random) {
        for (int i = 0; i < order.length; i++) {
            if (order[i] == 0) {
                continue;
            }
            boolean better = random.nextDouble() < theta;
            t[better ? 0 : 1]++;
            t[6 + 2 * hero[i] + (better ? 0 : 1)]++;
            if (five[i] != 0) {
                t[better ? 2 : 3]++;
            }
            if (goo[i] != 0) {
                t[better ? 4 : 5]++;
            }
        }
    }

    private static boolean guardFails(int[] t) {
        if (t[3] >= need(t[2] + t[3], GUARD) || t[5] >= need(t[4] + t[5], GUARD)) {
            return true;
        }
        for (int c = 0; c < CLASSES.size(); c++) {
            if (t[7 + 2 * c] >= need(t[6 + 2 * c] + t[7 + 2 * c], CLASS_GUARD)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------ the control

    /**
     * A planted candidate on the baseline Runs of a measurement: every Run is the baseline's own, except that
     * {@code deeper} of the Runs that ended on depth 7 end on depth 8 and {@code back} of the Runs that ended on depth 8
     * end on depth 7. The Runs moved are spread evenly over the Runs of their kind, in the file's order, so that every
     * class and both slices have some.
     */
    static List<Pair> planted(List<Pair> measured, int deeper, int back) {
        long sevens = measured.stream().filter(p -> p.baseline().depth() == 7).count();
        long eights = measured.stream().filter(p -> p.baseline().depth() == 8).count();
        assertTrue(deeper <= sevens && back <= eights, "the plant has enough Runs on depths 7 and 8 to move");
        List<Pair> out = new ArrayList<>();
        long seven = 0;
        long eight = 0;
        for (Pair pair : measured) {
            Side base = pair.baseline();
            Side candidate = base;
            if (base.depth() == 7) {
                if ((seven + 1) * deeper / sevens > seven * deeper / sevens) {
                    candidate = new Side(base.cause(), base.win(), base.score(), 8, base.turns(), base.bosses());
                }
                seven++;
            } else if (base.depth() == 8) {
                if ((eight + 1) * back / eights > eight * back / eights) {
                    candidate = new Side(base.cause(), base.win(), base.score(), 7, base.turns(), base.bosses());
                }
                eight++;
            }
            out.add(new Pair(pair.slice(), pair.heroClass(), pair.salt(), pair.seedCode(), base, candidate));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------ the test in use

    private static List<TuneConfirm.Run> runs(List<Pair> pairs, boolean candidate) {
        List<TuneConfirm.Run> out = new ArrayList<>();
        for (Pair p : pairs) {
            Side s = candidate ? p.candidate() : p.baseline();
            out.add(new TuneConfirm.Run(p.heroClass(), p.salt(), p.seedCode(), s.win(), s.cause(), s.depth(), s.turns(), s.bosses(), 0, 0L,
                    s.outcome()));
        }
        return out;
    }

    /** {@code :rig:confirm}'s pooled verdict on these pairs, in the order it plays them. */
    static TuneConfirm.Verdict inUse(List<Pair> pairs) {
        return TuneConfirm.verdicts(runs(pairs, true), runs(pairs, false)).get(0);
    }

    static List<Pair> slice(List<Pair> pairs, String slice) {
        return pairs.stream().filter(p -> p.slice().equals(slice)).toList();
    }

    /** Scores for {@code n} pairs with the better and the worse ones spread evenly among the ties. */
    static List<PairScore> spread(int n, int better, int worse) {
        PairScore[] out = new PairScore[n];
        java.util.Arrays.fill(out, PairScore.EQUAL);
        int d = better + worse;
        java.util.Set<Integer> worseAt = new java.util.HashSet<>();
        for (int j = 0; j < worse; j++) {
            worseAt.add((int) ((j + 0.5) * d / worse));
        }
        for (int i = 0; i < d; i++) {
            out[(int) ((i + 0.5) * n / d)] = worseAt.contains(i) ? PairScore.WORSE : PairScore.BETTER;
        }
        return List.of(out);
    }

    /** The least net of better over worse pairs, among {@code d} discordant of {@code n} evenly spread, that the test in use accepts. */
    static int leastNetInUse(int n, int d) {
        for (int net = d % 2; net <= d; net += 2) {
            int better = (d + net) / 2;
            if (TuneConfirm.test(n).run(spread(n, better, d - better)).verdict() == Gsprt.Verdict.ACCEPT) {
                return net;
            }
        }
        return -1;
    }

    /**
     * The share of simulated measurements a betting e-process accepts, and the mean number of pairs it reads.
     * {@code ties} true is the test in use: {@code pairs} pairs, each discordant with chance d/480 and then better with
     * chance {@code theta}, a tie scored one half. {@code ties} false is the same machinery fed the discordant pairs
     * alone, {@code pairs} of them, against an H1 of 0.65.
     */
    static double[] betting(boolean ties, int pairs, int d, double theta, long seed) {
        SequentialTest test = ties ? TuneConfirm.test(pairs) : new EProcess(0.50, 0.65, 0.05, 0.05, pairs);
        Random random = new Random(seed);
        int accepted = 0;
        long read = 0;
        for (int draw = 0; draw < DRAWS; draw++) {
            List<PairScore> scores = new ArrayList<>(pairs);
            for (int i = 0; i < pairs; i++) {
                boolean discordant = !ties || random.nextDouble() < d / 480.0;
                scores.add(!discordant ? PairScore.EQUAL : random.nextDouble() < theta ? PairScore.BETTER : PairScore.WORSE);
            }
            Gsprt.Result result = test.run(scores);
            accepted += result.verdict() == Gsprt.Verdict.ACCEPT ? 1 : 0;
            read += result.pairs();
        }
        return new double[] {accepted / (double) DRAWS, read / (double) DRAWS};
    }

    /**
     * Wald's sequential test of one half against 0.65 at alpha = beta = 0.05, read after every discordant pair and
     * stopped at {@code cap} of them, exactly. Returns the chance of accept and the mean number of discordant pairs read.
     */
    static double[] wald(int cap, double theta) {
        double up = Math.log(0.65 / 0.5);
        double down = Math.log(0.35 / 0.5);
        double bound = Math.log(19);
        double[] alive = new double[cap + 1];
        alive[0] = 1;
        double accept = 0;
        double mean = 0;
        for (int n = 1; n <= cap; n++) {
            double[] next = new double[cap + 1];
            for (int b = 0; b < n; b++) {
                next[b + 1] += alive[b] * theta;
                next[b] += alive[b] * (1 - theta);
            }
            for (int b = 0; b <= n; b++) {
                double llr = b * up + (n - b) * down;
                if (llr >= bound) {
                    accept += next[b];
                }
                if (llr >= bound || llr <= -bound) {
                    mean += n * next[b];
                    next[b] = 0;
                }
            }
            alive = next;
        }
        for (double left : alive) {
            mean += cap * left;
        }
        return new double[] {accept, mean};
    }

    // ------------------------------------------------------------------------------------------------ the page's tables

    private static String f(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }

    private static String moved(List<Pair> pairs, Predicate<Side> reached) {
        Tally t = column(pairs, reached);
        return f("%d to %d (%d up, %d down)", count(pairs, reached, false), count(pairs, reached, true), t.better(), t.worse());
    }

    /** Each measured change as pairs: the Composite of ADR-0012 and the progress order of ADR-0028. */
    static List<String> pairsTable() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("| Change | Pairs | Composite: worse / equal / better | Progress: worse / equal / better | Same end record | Differ in turns or score only: worse / better |");
        out.add("|---|---|---|---|---|---|");
        for (Change change : changes()) {
            List<Pair> pairs = change.pairs();
            int[] c = composite(pairs);
            Tally t = tally(pairs);
            int turnsWorse = 0;
            int turnsBetter = 0;
            for (Pair p : pairs) {
                if (progress(p.candidate(), p.baseline()) == 0) {
                    int halves = PairScore.of(p.candidate().outcome(), p.baseline().outcome()).halves();
                    turnsWorse += halves == 0 ? 1 : 0;
                    turnsBetter += halves == 2 ? 1 : 0;
                }
            }
            out.add(f("| %s | %d | %d / %d / %d | %d / %d / %d | %d | %d / %d |", change.name(), pairs.size(), c[0], c[1], c[2], t.worse(),
                    pairs.size() - t.discordant(), t.better(), identical(pairs), turnsWorse, turnsBetter));
        }
        return out;
    }

    /** Each measured change column by column: baseline to candidate, and the pairs that moved. */
    static List<String> columnsTable() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("| Change | reach depth 5 | Goo kills | reach depth 6 | reach depth 8 | reach depth 10 |");
        out.add("|---|---|---|---|---|---|");
        for (Change change : changes()) {
            List<Pair> p = change.pairs();
            out.add(f("| %s | %s | %s | %s | %s | %s |", change.name(), moved(p, reach(5)), moved(p, GOO), moved(p, reach(6)), moved(p, reach(8)),
                    moved(p, reach(10))));
        }
        return out;
    }

    /** The old rule and the new one on a change with no effect, side by side. */
    static List<String> noEffectTable() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("| A change with no effect, built from | Old rule keeps it | No class vetoes | New rule accepts at stage 1 | New rule accepts over both stages |");
        out.add("|---|---|---|---|---|");
        out.add("| a change that never fires (every pair two equal Runs) | 1.0000 | 1.0000 | 0.0000 | 0.0000 |");
        for (Change change : changes()) {
            double[] old = oldRuleOnNoEffect(change.pairs());
            int d = tally(change.pairs()).discordant();
            out.add(f("| the pairs of %s | %.4f | %.4f | %.4f | %.4f |", change.name(), old[0], old[1], upper(need(d, ALPHA), d),
                    twoStage(d, d, 0.5)[0]));
        }
        return out;
    }

    private static String inUseVerdicts(List<Pair> pairs) {
        return inUse(slice(pairs, "1000")).verdict() + ", " + inUse(slice(pairs, "3000")).verdict();
    }

    /** What each rule says of each measured change. */
    static List<String> verdictsTable() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("| Change | Old rule | Test in use, slice 1000 and slice 3000 | Progress: better / worse | Chance under no effect | Accept from | Guards that fail | New rule, stage 1 |");
        out.add("|---|---|---|---|---|---|---|---|");
        for (Change change : changes()) {
            List<Pair> pairs = change.pairs();
            Tally t = tally(pairs);
            List<String> failed = failedGuards(pairs);
            out.add(f("| %s | %s | %s | %d / %d | %.4f | %d of %d | %s | %s |", change.name(), oldRuleKeeps(pairs) ? "keeps" : "does not keep",
                    inUseVerdicts(pairs), t.better(), t.worse(), t.p(), need(t.discordant(), ALPHA), t.discordant(),
                    failed.isEmpty() ? "none" : String.join(", ", failed), stageOne(pairs)));
        }
        return out;
    }

    /** The discordant counts the tables are computed at: the four measured ones and the two the audit's tie rates give. */
    static final int[] DISCORDANT = {29, 34, 58, 91, 120};

    /** One look at 480 pairs and one look at 960: what count accepts, and the true net it takes to get there. */
    static List<String> lookTable() {
        List<String> out = new ArrayList<>();
        out.add("| Discordant pairs | Accept from | Net at that count | Exact level | True net for a 50% chance | True net for an 80% chance |");
        out.add("|---|---|---|---|---|---|");
        for (int d : new int[] {6, 29, 34, 58, 68, 91, 120, 182, 240}) {
            int need = need(d, ALPHA);
            out.add(f("| %d | %d of %d | %+d | %.4f | %+.1f | %+.1f |", d, need, d, 2 * need - d, upper(need, d), netFor(d, ALPHA, 0.5),
                    netFor(d, ALPHA, 0.8)));
        }
        return out;
    }

    static final int[] NETS = {5, 8, 10, 12, 15, 18, 24};

    /** The two-stage test by discordant pairs per 480 and true net per 480: chance of accept over both stages (at stage 1). */
    static List<String> powerTable() {
        List<String> out = new ArrayList<>();
        StringBuilder head = new StringBuilder("| Discordant per 480 | No effect |");
        StringBuilder rule = new StringBuilder("|---|---|");
        for (int net : NETS) {
            head.append(f(" %+d |", net));
            rule.append("---|");
        }
        out.add(head.toString());
        out.add(rule.toString());
        for (int d : DISCORDANT) {
            double[] none = twoStage(d, d, 0.5);
            StringBuilder row = new StringBuilder(f("| %d | %.3f (%.3f) |", d, none[0], none[1]));
            for (int net : NETS) {
                double[] oc = twoStage(d, d, theta(d, net));
                row.append(f(" %.2f (%.2f) |", oc[0], oc[1]));
            }
            out.add(row.toString());
        }
        return out;
    }

    /** What the first look does to a change with no effect: stop with a reject, or go on. */
    static List<String> firstLookTable() {
        List<String> out = new ArrayList<>();
        out.add("| Discordant per 480 | Rejected at stage 1 | Undecided at stage 1 | Mean pairs played if every undecided story plays stage 2 |");
        out.add("|---|---|---|---|");
        for (int d : DISCORDANT) {
            double[] none = twoStage(d, d, 0.5);
            out.add(f("| %d | %.2f | %.2f | %.0f |", d, none[2], none[3], 480 * (1 + none[3])));
        }
        return out;
    }

    /** Several changes like 10.42 confirmed as one candidate: their discordant pairs add, and so do their nets. */
    static List<String> bundleTable() {
        List<String> out = new ArrayList<>();
        out.add("| Candidate | Discordant per 480 | True net per 480 | Accepted at stage 1 | Accepted over both stages |");
        out.add("|---|---|---|---|---|");
        for (int k = 1; k <= 4; k++) {
            double[] oc = twoStage(34 * k, 34 * k, theta(34 * k, 8 * k));
            out.add(f("| %d change%s like 10.42 | %d | %+d | %.2f | %.2f |", k, k == 1 ? "" : "s", 34 * k, 8 * k, oc[1], oc[0]));
        }
        return out;
    }

    /** Minutes this host takes to play 480 pairs, both sides (the 10.54 and 10.55 measurements). */
    static final int MINUTES_PER_480 = 95;

    /** How many pairs one look at level 0.05 needs to accept a true effect four times in five. */
    static List<String> sizeTable() {
        List<String> out = new ArrayList<>();
        out.add("| True effect per 480 pairs | Better among discordant | Discordant pairs needed | Pairs needed | Machine time |");
        out.add("|---|---|---|---|---|");
        for (int[] e : new int[][] {{29, 15}, {34, 8}, {91, 24}, {91, 15}, {91, 8}, {120, 15}}) {
            double theta = theta(e[0], e[1]);
            int d = discordantFor(theta, 0.05, 0.8);
            double pairs = d * 480.0 / e[0];
            out.add(f("| %d discordant, net %+d | %.3f | %d | %.0f | %.1f hours |", e[0], e[1], theta, d, pairs, pairs / 480 * MINUTES_PER_480 / 60));
        }
        return out;
    }

    private static String worseFrom(int d, double level) {
        return need(d, level) > d ? "cannot fail" : f("%d down of %d", need(d, level), d);
    }

    /** When a guard fails: how many of the pairs that moved must have moved down. */
    static List<String> guardTable() {
        List<String> out = new ArrayList<>();
        out.add("| Pairs that moved | Pooled reach depth 5 or Goo kills fails from (level 0.05) | One class fails from (level 0.01) |");
        out.add("|---|---|---|");
        for (int d : new int[] {4, 5, 7, 8, 10, 12, 16, 20, 29, 40}) {
            out.add(f("| %d | %s | %s |", d, worseFrom(d, GUARD), worseFrom(d, CLASS_GUARD)));
        }
        return out;
    }

    /** The effects the options are compared at: discordant pairs per 480, true net per 480, and what it stands for. */
    record Effect(String name, int d, int net) {
    }

    static final List<Effect> EFFECTS = List.of(
            new Effect("no effect, 34 discordant", 34, 0),
            new Effect("like 10.42: 34 discordant, net +8", 34, 8),
            new Effect("like 10.54: 29 discordant, net +15", 29, 15),
            new Effect("no effect, 91 discordant", 91, 0),
            new Effect("91 discordant, net +15", 91, 15),
            new Effect("91 discordant, net +24", 91, 24));

    /** The tests of the options list at the same effects: chance of accept, and for the sequential ones the mean pairs played. */
    static List<String> optionsTable() {
        List<String> out = new ArrayList<>();
        out.add("| True effect per 480 pairs | Test in use, 480 | Test in use, 960 | One look at 480, level 0.05 | One look at 960, level 0.05 | Wald on discordant pairs, to 960 | Betting on discordant pairs, to 960 | Two stages (the pick) |");
        out.add("|---|---|---|---|---|---|---|---|");
        long seed = SEED;
        for (Effect e : EFFECTS) {
            double theta = theta(e.d(), e.net());
            double[] wald = wald(2 * e.d(), theta);
            double[] bet = betting(false, 2 * e.d(), e.d(), theta, seed++);
            double[] two = twoStage(e.d(), e.d(), theta);
            out.add(f("| %s | %.3f | %.3f | %.2f | %.2f | %.2f, %.0f pairs | %.2f, %.0f pairs | %.2f, %.0f pairs |", e.name(),
                    betting(true, 480, e.d(), theta, seed++)[0], betting(true, 960, e.d(), theta, seed++)[0], power(e.d(), theta, 0.05),
                    power(2 * e.d(), theta, 0.05), wald[0], wald[1] * 480 / e.d(), bet[0], bet[1] * 480 / e.d(), two[0], 480 * (1 + two[3])));
        }
        return out;
    }

    /** The least net the test in use accepts over 480 pairs, by how many of them are ties. */
    static List<String> inUseTable() {
        List<String> out = new ArrayList<>();
        out.add("| Ties of 480 pairs | Discordant | Least net the test in use accepts |");
        out.add("|---|---|---|");
        for (int d : new int[] {29, 91, 120, 240, 480}) {
            out.add(f("| %d (%.0f%%) | %d | %+d |", 480 - d, 100.0 * (480 - d) / 480, d, leastNetInUse(480, d)));
        }
        return out;
    }

    /** The whole new rule with its guards on simulated measurements built from each measured change's pairs. */
    static List<String> simulatedTable() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("| Pairs of | No effect: accepted | No effect: accepted at stage 1 | Three better of four: accepted | Three better of four: stopped by a guard alone at stage 1 |");
        out.add("|---|---|---|---|---|");
        long seed = SEED + 100;
        for (Change change : changes()) {
            double[] none = simulated(change.pairs(), 0.5, seed++);
            double[] real = simulated(change.pairs(), 0.75, seed++);
            out.add(f("| %s | %.4f | %.4f | %.4f | %.4f |", change.name(), none[0], none[1], real[0], real[2]));
        }
        return out;
    }

    /** The four plants of the control. */
    record Plant(String name, int deeper, int back) {
    }

    static final List<Plant> PLANTS = List.of(
            new Plant("does nothing", 0, 0),
            new Plant("moves 12 Runs a floor deeper and 12 a floor back", 12, 12),
            new Plant("moves 20 Runs a floor deeper and 5 a floor back", 20, 5),
            new Plant("moves 5 Runs a floor deeper and 20 a floor back", 5, 20));

    static List<String> controlTable() throws IOException {
        List<String> out = new ArrayList<>();
        out.add("| Planted candidate | Pairs that differ | Progress: better / worse | Old rule | New rule, stage 1 |");
        out.add("|---|---|---|---|---|");
        for (Plant plant : PLANTS) {
            List<Pair> pairs = planted(pairs(S54), plant.deeper(), plant.back());
            Tally t = tally(pairs);
            out.add(f("| %s | %d | %d / %d | %s | %s |", plant.name(), pairs.size() - identical(pairs), t.better(), t.worse(),
                    oldRuleKeeps(pairs) ? "keeps" : "does not keep", stageOne(pairs)));
        }
        return out;
    }

    static Map<String, List<String>> tables() throws IOException {
        Map<String, List<String>> tables = new LinkedHashMap<>();
        tables.put("pairs", pairsTable());
        tables.put("columns", columnsTable());
        tables.put("verdicts", verdictsTable());
        tables.put("no effect", noEffectTable());
        tables.put("control", controlTable());
        tables.put("test in use", inUseTable());
        tables.put("one look", lookTable());
        tables.put("two stages", powerTable());
        tables.put("first look", firstLookTable());
        tables.put("bundle", bundleTable());
        tables.put("size", sizeTable());
        tables.put("guards", guardTable());
        tables.put("options", optionsTable());
        tables.put("simulated", simulatedTable());
        return tables;
    }

    /** Prints the tables as the page carries them. */
    public static void main(String[] args) throws IOException {
        for (Map.Entry<String, List<String>> table : tables().entrySet()) {
            System.out.println("== " + table.getKey());
            table.getValue().forEach(System.out::println);
            System.out.println();
        }
    }

    // ------------------------------------------------------------------------------------------------ the tests

    @Test
    @DisplayName("the two extracts are 480 pairs each and say what the ADR says of them")
    void the_extracts_are_what_the_page_says() throws IOException {
        for (String name : List.of("pairs-10-54.tsv", "pairs-10-55.tsv")) {
            List<String[]> rows = extractRows(name);
            assertEquals(480, rows.size(), name);
            for (String hero : CLASSES) {
                for (String slice : List.of("1000", "3000")) {
                    assertEquals(40, rows.stream().filter(r -> r[0].equals(slice) && r[1].equals(hero)).count(), name + " " + hero + " " + slice);
                }
            }
            for (String[] r : rows) {
                for (int at : new int[] {4, 12}) {
                    // The end record's depth is the deepest floor the Run arrived on, so "reach depth N" read from it is an arrival.
                    assertEquals(r[at + 3], r[at + 4], name + ": depth and deepest arrival agree, " + r[1] + " " + r[2]);
                    // A Goo kill is read as "one boss or more": true of every Run here.
                    assertEquals(Integer.parseInt(r[at + 6]) >= 1, List.of(r[at + 7].split(",")).contains("Goo"),
                            name + ": one boss or more is a Goo kill, " + r[1] + " " + r[2]);
                    assertEquals("0", r[at + 1], name + ": no Run here is a win");
                }
            }
        }
        List<Pair> dm = pairs(S54);
        // The baseline of this measurement is main at 5b2e41df4: its arrivals are the figures the ADR quotes.
        assertEquals(List.of(361, 304, 245, 97, 5, 0), List.of(5, 6, 7, 8, 9, 10).stream().map(d -> count(dm, reach(d), false)).toList());
        assertEquals(109, count(dm, reach(8), true));
        assertEquals(0, column(dm, reach(5)).discordant() + column(dm, GOO).discordant(), "10.54 moves neither column the old rule reads");
        List<Pair> armour = pairs(S55);
        assertEquals(List.of(315, 301, 272, 261), List.of(count(armour, reach(5), false), count(armour, reach(5), true),
                count(armour, GOO, false), count(armour, GOO, true)), "the 10.55 page's figures for both levers");
    }

    @Test
    @DisplayName("the progress order agrees with the Composite wherever it speaks, and is silent on turns and score")
    void the_progress_order_is_the_composite_without_turns_and_score() throws IOException {
        for (Change change : changes()) {
            for (Pair p : change.pairs()) {
                int order = progress(p.candidate(), p.baseline());
                int halves = PairScore.of(p.candidate().outcome(), p.baseline().outcome()).halves();
                if (order != 0 && p.candidate().ended() && p.baseline().ended()) {
                    assertEquals(order > 0 ? 2 : 0, halves, change.name() + " " + p.heroClass() + " " + p.salt());
                }
                // A pair that is better on a primary column is better on the progress order: the columns are its rungs.
                for (int depth : new int[] {5, 6, 8, 10}) {
                    if (reach(depth).test(p.candidate()) != reach(depth).test(p.baseline())) {
                        assertEquals(reach(depth).test(p.candidate()), order > 0, change.name() + " reach " + depth);
                    }
                }
            }
        }
        // A Run the Rig had to stop is scored on what it reached, and loses a tie: it is never a free draw.
        Side dead = new Side("DEATH", false, 0, 3, 1000, 0);
        Side stalled = new Side("STALLED", false, 0, 3, 1000, 0);
        Side stalledDeeper = new Side("STALLED", false, 0, 4, 1000, 0);
        assertEquals(-1, progress(stalled, dead));
        assertEquals(1, progress(stalledDeeper, dead));
        assertEquals(PairScore.EQUAL, PairScore.of(stalled.outcome(), dead.outcome()));
    }

    @Test
    @DisplayName("the old rule keeps a change with no effect between three times in ten and always")
    void the_old_rule_on_a_change_with_no_effect() throws IOException {
        Map<String, double[]> expected = new LinkedHashMap<>();
        expected.put(S42, new double[] {0.4921, 0.9932});
        expected.put(S37, new double[] {0.2961, 0.5015});
        expected.put(S54, new double[] {1.0000, 1.0000});
        expected.put(S55, new double[] {0.4078, 0.9922});
        for (Change change : changes()) {
            double[] got = oldRuleOnNoEffect(change.pairs());
            assertEquals(expected.get(change.name())[0], got[0], 0.00005, change.name() + ": the old rule's keep chance");
            assertEquals(expected.get(change.name())[1], got[1], 0.00005, change.name() + ": no class vetoes");
            // The band the ADR states: no measured change gives the audit's 43% as such, and none is under 29%.
            assertTrue(got[0] > 0.29 && got[0] <= 1.0, change.name());
        }
        // A change that never fires: every pair is two equal Runs, and the rule keeps it whatever the coin says.
        List<Pair> nothing = planted(pairs(S54), 0, 0);
        assertTrue(oldRuleKeeps(nothing));
        assertEquals(1.0, oldRuleOnNoEffect(nothing)[0], 1e-12);
    }

    @Test
    @DisplayName("the new rule accepts a change with no effect at most one time in twenty, whatever the tie rate")
    void the_new_rule_on_a_change_with_no_effect() throws IOException {
        for (int d = 0; d <= 480; d++) {
            double[] oc = twoStage(d, d, 0.5);
            assertTrue(oc[1] <= ALPHA + 1e-12, "stage 1 at " + d + " discordant pairs: " + oc[1]);
            assertTrue(oc[0] <= 2 * ALPHA + 1e-12, "both stages at " + d + " discordant pairs: " + oc[0]);
        }
        // Unequal stages too: the bound is the union bound and does not need the second stage to look like the first.
        for (int[] d : new int[][] {{29, 58}, {58, 29}, {6, 120}, {120, 6}, {0, 40}, {40, 0}}) {
            assertTrue(twoStage(d[0], d[1], 0.5)[0] <= 2 * ALPHA + 1e-12, d[0] + " then " + d[1]);
        }
        assertEquals(1, need(0, ALPHA), "no pair that differs, no accept");
        assertEquals(6, need(5, ALPHA), "five discordant pairs cannot accept, whatever they say");
        assertEquals(6, need(6, ALPHA), "six can, all six better");
        // With the guards, on simulated measurements: a guard only ever turns an accept into a reject.
        long seed = SEED + 100;
        for (Change change : changes()) {
            double[] none = simulated(change.pairs(), 0.5, seed);
            seed += 2;
            int d = tally(change.pairs()).discordant();
            double margin = 4 * Math.sqrt(0.05 * 0.95 / DRAWS);
            assertTrue(none[0] <= twoStage(d, d, 0.5)[0] + margin, change.name() + ": " + none[0]);
            assertTrue(none[1] <= upper(need(d, ALPHA), d) + margin, change.name() + ": " + none[1]);
        }
    }

    @Test
    @DisplayName("the new rule's verdicts on the four measured changes")
    void the_new_rule_on_the_measured_changes() throws IOException {
        assertEquals(new Tally(21, 13), tally(pairs(S42)));
        assertEquals(Verdict.UNDECIDED, stageOne(pairs(S42)));
        assertEquals(Verdict.REJECT, stageOne(pairs(S37)));
        assertEquals(new Tally(22, 7), tally(pairs(S54)));
        assertEquals(Verdict.ACCEPT, stageOne(pairs(S54)));
        assertEquals(Verdict.REJECT, stageOne(pairs(S55)));
        assertEquals(List.of("reach depth 5", "Goo kills"), failedGuards(pairs(S55)));
        for (String name : List.of(S42, S37, S54)) {
            assertEquals(List.of(), failedGuards(pairs(name)), name);
        }
        // The old rule on the same four: it keeps 10.42 and 10.54, and it would keep 10.54 whatever that change did
        // past Goo. 10.37 falls to a class veto although both pooled columns rose. 10.55 falls on the pooled columns.
        assertTrue(oldRuleKeeps(pairs(S42)));
        assertFalse(oldRuleKeeps(pairs(S37)));
        assertTrue(column(pairs(S37), reach(5)).net() > 0 && column(pairs(S37), GOO).net() > 0);
        assertTrue(oldRuleKeeps(pairs(S54)));
        assertFalse(oldRuleKeeps(pairs(S55)));
        // The guards of 10.55 as counts: 17 of 20 moved down on reach depth 5, 20 of 29 on Goo kills.
        assertEquals(new Tally(3, 17), column(pairs(S55), reach(5)));
        assertEquals(new Tally(9, 20), column(pairs(S55), GOO));
        assertEquals(15, need(20, GUARD));
        assertEquals(20, need(29, GUARD));
    }

    @Test
    @DisplayName("the control: the new rule accepts the planted improvement and nothing else; the old rule keeps all four plants")
    void the_control() throws IOException {
        List<Verdict> verdicts = new ArrayList<>();
        for (Plant plant : PLANTS) {
            List<Pair> pairs = planted(pairs(S54), plant.deeper(), plant.back());
            assertTrue(oldRuleKeeps(pairs), "the old rule keeps the candidate that " + plant.name());
            assertEquals(plant.deeper() + plant.back(), pairs.size() - identical(pairs));
            assertEquals(new Tally(plant.deeper(), plant.back()), tally(pairs));
            verdicts.add(stageOne(pairs));
        }
        assertEquals(List.of(Verdict.REJECT, Verdict.REJECT, Verdict.ACCEPT, Verdict.REJECT), verdicts);
        // The candidate that does nothing has no pair that differs: the count that says "this rule never fired".
        assertEquals(480, identical(planted(pairs(S54), 0, 0)));
    }

    @Test
    @DisplayName("the test in use rejects 10.42, cannot decide 10.54, and is aimed at a net no measured change has shown")
    void the_test_in_use_on_the_measured_changes() throws IOException {
        // Its H1, a mean score of 0.55 with a tie scored one half, is 48 more better pairs than worse in 480.
        assertEquals(48, Math.round((TuneConfirm.P1 - TuneConfirm.P0) * 2 * 480));
        // The committed confirm.txt of story 10.42 says the same: REJECT on both slices, and the change was kept.
        assertEquals("REJECT, REJECT", inUseVerdicts(pairs(S42)));
        assertEquals(194, inUse(slice(pairs(S42), "1000")).consumed());
        assertEquals("UNDECIDED, UNDECIDED", inUseVerdicts(pairs(S54)));
        assertEquals(Gsprt.Verdict.UNDECIDED, inUse(pairs(S54)).verdict());
        // Its counts are the Composite's, as this test pairs them.
        for (Change change : changes()) {
            int[] c = composite(change.pairs());
            TuneConfirm.Verdict v = inUse(change.pairs());
            assertEquals(List.of(c[0], c[1], c[2]), List.of(v.worse(), v.equal(), v.better()), change.name());
        }
        assertEquals(List.of(39, 389, 52), List.of(composite(pairs(S42))[0], composite(pairs(S42))[1], composite(pairs(S42))[2]));
        assertEquals(362, composite(pairs(S54))[1]);
        // At the real Brain's tie rates the least net it accepts is above every net a measured change has shown.
        int best = 0;
        for (Change change : changes()) {
            int[] c = composite(change.pairs());
            best = Math.max(best, c[2] - c[0]);
        }
        assertEquals(22, best, "the largest Composite net of the four changes (10.54)");
        assertTrue(leastNetInUse(480, 91) > best && leastNetInUse(480, 120) > best);
    }

    @Test
    @DisplayName("what the two-stage test detects: a change like 10.42 one time in two, a change like 10.54 almost always")
    void what_the_new_rule_detects() {
        double[] like42 = twoStage(34, 34, theta(34, 8));
        double[] like54 = twoStage(29, 29, theta(29, 15));
        assertEquals(0.47, like42[0], 0.005);
        assertEquals(0.19, like42[1], 0.005);
        assertEquals(0.99, like54[0], 0.005);
        assertEquals(0.75, like54[1], 0.005);
        // More power than one look at 480 pairs at the whole 0.05, less than one look at 960, and it can stop at 480.
        for (Effect e : EFFECTS) {
            if (e.net() > 0) {
                double two = twoStage(e.d(), e.d(), theta(e.d(), e.net()))[0];
                assertTrue(two > power(e.d(), theta(e.d(), e.net()), 0.05), e.name());
                assertTrue(two <= power(2 * e.d(), theta(e.d(), e.net()), 0.05) + 1e-9, e.name());
            }
        }
    }

    @Test
    @DisplayName("every table of ADR-0028 is the one computed here")
    void the_page_carries_the_computed_tables() throws IOException {
        String page = Files.readString(PAGE, StandardCharsets.UTF_8).replace("\r\n", "\n");
        for (Map.Entry<String, List<String>> table : tables().entrySet()) {
            String block = String.join("\n", table.getValue());
            assertTrue(page.contains(block), "the page's table of " + table.getKey() + " is not the computed one:\n" + block);
        }
    }
}
