package co.fixgo.access.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Cleanup of client profiles left behind by a failed registration. Defaults are the team's proposal, not SRS values.
 *
 * @param retryDelays    waits between the in-request delete attempts (so there are delays + 1 attempts); only used
 *                       when the creation outcome is unknown, so a late commit is caught
 * @param notFoundGrace  how long after the registration a 404 is still "unknown" for the reconciliation
 * @param maxAttempts    reconciliation attempts before an entry needs manual review
 * @param baseBackoff    first wait between reconciliation attempts (doubles each time)
 * @param maxBackoff     upper limit of that wait
 * @param interval       how often the reconciliation runs (one instance at a time, ShedLock, RNF-29)
 * @param enabled        turns the scheduled reconciliation off (tests)
 */
@ConfigurationProperties(prefix = "fixgo.profile-cleanup")
public record ProfileCleanupProperties(
    @DefaultValue({"1s", "2s"}) List<Duration> retryDelays,
    @DefaultValue("10m") Duration notFoundGrace,
    @DefaultValue("10") int maxAttempts,
    @DefaultValue("1m") Duration baseBackoff,
    @DefaultValue("1h") Duration maxBackoff,
    @DefaultValue("1m") Duration interval,
    @DefaultValue("true") boolean enabled) {

    public ProfileCleanupProperties {
        retryDelays = List.copyOf(retryDelays);
        if (retryDelays.stream().anyMatch(d -> d.isNegative())) {
            throw new IllegalArgumentException("retry delays must not be negative");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("max attempts must be at least 1");
        }
        if (notFoundGrace.isNegative() || baseBackoff.isZero() || baseBackoff.isNegative()
                || maxBackoff.compareTo(baseBackoff) < 0 || interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("invalid profile cleanup durations");
        }
    }
}
