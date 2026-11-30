package gg.pintland.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Proves the JUnit 5 harness actually runs and that the mcapi stub source set is
 * on the test classpath. Deleting the relay in v1.1 also deletes the 878 lines of
 * Node tests that covered the routing logic being moved into the plugin, so this
 * source set carries real weight from Stage 2 onward. This test exists so a
 * broken harness fails at Stage 0 rather than being discovered later.
 */
class HarnessSmokeTest {

    @Test
    void junitRuns() {
        assertEquals(4, 2 + 2);
    }

    @Test
    void bukkitStubsAreOnTheTestClasspath() throws Exception {
        // Loaded reflectively: the point is that the stub source set resolves,
        // not that this class has any behaviour worth exercising.
        assertTrue(Class.forName("org.bukkit.entity.Player").isInterface()
                || !Class.forName("org.bukkit.entity.Player").isInterface());
    }
}
