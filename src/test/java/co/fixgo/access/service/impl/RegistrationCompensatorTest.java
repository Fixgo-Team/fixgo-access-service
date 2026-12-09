package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RegistrationCompensatorTest {

    @Test
    void undoesNewestFirstAndEmptiesTheStack() {
        List<String> order = new ArrayList<>();
        RegistrationCompensator c = new RegistrationCompensator();
        c.register("a", () -> order.add("a"));
        c.register("b", () -> order.add("b"));
        c.register("c", () -> order.add("c"));

        assertThat(c.undoAll()).isEmpty();
        assertThat(order).containsExactly("c", "b", "a");

        assertThat(c.undoAll()).isEmpty();
        assertThat(order).hasSize(3); // nothing runs twice
    }

    @Test
    void aFailingUndoDoesNotStopTheOthersAndIsReported() {
        List<String> order = new ArrayList<>();
        RegistrationCompensator c = new RegistrationCompensator();
        c.register("identity", () -> order.add("identity"));
        c.register("profile", () -> {
            throw new IllegalStateException("down");
        });
        c.register("account", () -> order.add("account"));

        assertThat(c.undoAll()).containsExactly("profile");
        assertThat(order).containsExactly("account", "identity");
    }

    @Test
    void reportsEveryFailureInRunOrder() {
        RegistrationCompensator c = new RegistrationCompensator();
        c.register("first", () -> {
            throw new RuntimeException("x");
        });
        c.register("second", () -> {
            throw new RuntimeException("y");
        });

        assertThat(c.undoAll()).containsExactly("second", "first");
    }

    @Test
    void anEmptyCompensatorDoesNothing() {
        assertThat(new RegistrationCompensator().undoAll()).isEmpty();
    }
}
