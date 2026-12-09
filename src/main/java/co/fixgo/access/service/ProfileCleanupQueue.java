package co.fixgo.access.service;

/** Durable list of client profiles that still have to be deleted (the reconciliation works from it). */
public interface ProfileCleanupQueue {

    /** Idempotent: an account id already queued is left as it is. */
    void enqueue(long accountId);
}
