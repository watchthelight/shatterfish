package org.shatterfish.harness.hooks;

import com.shatteredpixel.shatteredpixeldungeon.effects.Lightning;
import com.watabou.noosa.Camera;
import com.watabou.noosa.Game;
import com.watabou.utils.PointF;
import com.watabou.utils.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.shatterfish.harness.boot.HeadlessBoot;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Hook row 8, the lightning arc's site (issue #498): an arc jitters its two segments on every frame it is
 * updated, and its constructor updates it once. How many frames are drawn between two waits is the wall clock's,
 * so an arc that draws from the Run's stream moves every roll after it, and a recorded Run and its replay part at
 * the next fight. The jitter is for the eye and takes nothing from the stack. The same holds for the camera's
 * shake, which draws two floats on every frame while it runs.
 */
class LightningArcStreamTest {

    private static final long SEED = 0x498L;

    @BeforeEach
    void ownAStack() {
        // Textures and a camera, as every image needs.
        HeadlessBoot.ensure();
        Random.pushGenerator(SEED);
    }

    @AfterEach
    void releaseIt() {
        Random.popGenerator();
    }

    private static float[] firstDraws(int n) {
        Random.pushGenerator(SEED);
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            out[i] = Random.Float();
        }
        Random.popGenerator();
        return out;
    }

    @Test
    @DisplayName("a lightning arc, built and updated for many frames, leaves the Run's stream where it was")
    void the_arc_takes_nothing_from_the_stack() {
        float[] expected = firstDraws(2);

        Lightning.Arc arc = new Lightning.Arc(new PointF(0, 0), new PointF(40, 24));
        for (int frame = 0; frame < 50; frame++) {
            arc.update();
        }

        assertEquals(expected[0], Random.Float(), "the first roll after the arc is the stream's first");
        assertEquals(expected[1], Random.Float(), "and the second its second");
    }

    @Test
    @DisplayName("the camera's shake, updated for many frames, leaves the Run's stream where it was")
    void the_shake_takes_nothing_from_the_stack() {
        float[] expected = firstDraws(2);

        Camera camera = Camera.main;
        float elapsed = Game.elapsed;
        Game.elapsed = 0.016f;
        try {
            camera.shake(1, 5f);
            for (int frame = 0; frame < 50; frame++) {
                camera.update();
            }
        } finally {
            Game.elapsed = elapsed;
        }

        assertEquals(expected[0], Random.Float(), "the first roll after the shake is the stream's first");
        assertEquals(expected[1], Random.Float(), "and the second its second");
    }
}
