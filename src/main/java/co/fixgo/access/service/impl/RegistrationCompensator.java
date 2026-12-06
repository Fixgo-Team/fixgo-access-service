package co.fixgo.access.service.impl;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Undo stack of one registration (RF1.1: if a step fails, everything is undone). Each step that may have
 * had an effect registers how to undo it; {@link #undoAll()} runs them newest first. A failing undo never
 * stops the others and never hides the original error: the names of the steps that could not be undone are
 * returned so the caller can audit them. Log messages carry only step names and exception types.
 */
final class RegistrationCompensator {

    private static final Logger log = LoggerFactory.getLogger(RegistrationCompensator.class);

    private record Step(String name, Runnable undo) {
    }

    private final Deque<Step> steps = new ArrayDeque<>();

    /** Register an undo <em>before</em> the call it reverts when that call may succeed on the other side and still fail here (timeouts). */
    void register(String name, Runnable undo) {
        steps.push(new Step(name, undo));
    }

    /** Runs every undo once, newest first, and empties the stack. Returns the names that failed, in run order. */
    List<String> undoAll() {
        List<String> failed = new ArrayList<>();
        while (!steps.isEmpty()) {
            Step step = steps.pop();
            try {
                step.undo().run();
            } catch (RuntimeException e) {
                log.error("Could not undo registration step '{}': {}", step.name(), e.getClass().getSimpleName());
                failed.add(step.name());
            }
        }
        return failed;
    }
}
