# fixgo-access-service
Microservicio de Control de Accesos de FixGo: usuarios, roles y autenticación

## Login lock

After 5 consecutive failed logins the account is locked for 15 minutes (RF1.2) and its user is disabled in the
identity provider (RNF-18). A scheduled job, run by one instance at a time (ShedLock), enables it again once the
lock is over and retries the calls that failed; the state is in `accounts`, so it survives a restart. The job runs
every `ACCOUNT_LOCK_SYNC_INTERVAL` (30s by default), so a lock can last that much longer than 15 minutes. Turning
it off with `ACCOUNT_LOCK_SYNC_ENABLED=false` on every instance leaves locked users disabled. The real Firebase
adapter does not exist yet: only the fake enforces the disable.

## Integration test with Docker Compose

`RegistrationComposeIT` runs auth-service and client-service for real, each with its own MySQL, with Firebase
and notification-service in fake mode (`docker-compose.integration.yml`). It needs Docker, builds both images
(client-service from the sibling folder `../../fixgo-client-service/fixgo-client-service`, or set
`CLIENT_SERVICE_CONTEXT`) and generates every secret at run time.

```
./mvnw verify -Pintegration
```

Logs of both services are saved in `target/integration-*.log`; add `-Dfixgo.it.keep=true` to leave the stack up.
It is not part of the default build.
