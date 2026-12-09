package co.fixgo.access.service;

/** Per-IP limit of the login (RNF-18), shared by all instances. */
public interface LoginRateLimiter {

    /**
     * Counts one attempt from the IP. Call it before anything else in the login, outside any transaction.
     *
     * @throws co.fixgo.access.exception.TooManyAttemptsException if the IP is over its limit
     */
    void acquire(String ip);
}
