package co.fixgo.access.client.fake;

import java.util.concurrent.atomic.AtomicReference;

/** Lets a fake fail its next call, so failure paths (and compensation) can be exercised. */
final class FailureInjection {

    private final AtomicReference<RuntimeException> next = new AtomicReference<>();

    void failNextCallWith(RuntimeException failure) {
        next.set(failure);
    }

    /** Throws the pending failure, once. */
    void throwIfArmed() {
        RuntimeException failure = next.getAndSet(null);
        if (failure != null) {
            throw failure;
        }
    }
}
