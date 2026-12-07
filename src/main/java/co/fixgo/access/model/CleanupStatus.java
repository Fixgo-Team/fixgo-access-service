package co.fixgo.access.model;

/** State of a queued client profile cleanup. */
public enum CleanupStatus {
    /** Still to be deleted. */
    PENDING,
    /** Settled: the profile is gone, never existed, or its account turned out to be real. */
    DONE,
    /** Too many failed attempts: someone has to look at it. */
    NEEDS_REVIEW
}
