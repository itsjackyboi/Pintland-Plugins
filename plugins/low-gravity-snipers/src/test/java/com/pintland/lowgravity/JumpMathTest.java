package com.pintland.lowgravity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JumpMathTest {

    @Test
    void aNormalMinecraftJumpIsAboutOneAndAQuarterBlocks() {
        assertEquals(1.25, JumpMath.height(0.42, 0.08), 0.01);
    }

    @Test
    void theStrengthFoundReachesTheHeightAskedFor() {
        for (double gravity : new double[] {0.005, 0.02, 0.05, 0.08}) {
            for (double height : new double[] {1, 8, 40}) {
                assertEquals(height, JumpMath.height(JumpMath.strengthFor(height, gravity), gravity), 0.001);
            }
        }
    }
}
