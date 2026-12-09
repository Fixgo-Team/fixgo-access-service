package co.fixgo.access.service;

import java.time.Duration;

/** Pause between retries; a port so tests do not wait. */
public interface Sleeper {

    /** @throws InterruptedException if the thread is interrupted while waiting */
    void sleep(Duration duration) throws InterruptedException;
}
