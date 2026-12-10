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

`FirebaseEmulatorIT` runs the real Firebase adapters against the Firebase Authentication emulator (own image in
`docker/firebase-emulator`, `firebase-tools` pinned in its `Dockerfile`; only the emulator starts, on port 19099 or
`IT_FIREBASE_EMULATOR_PORT`). It needs no Firebase account or credentials. The emulator does not reproduce OAuth,
quotas or rate limiting, so those are only checked against a real project.

## Initial administrator

There is no public registration of administrators (RF1.3). The first one is created at startup from the
`ADMIN_SEED_*` variables in `.env` (see `.env.example`): the user in Firebase with the email already verified and the
`ADMIN` role in the token, and an `ACTIVE` account with an `ADMIN_SEEDED` audit record. All blank means nothing is
seeded; a half configured or invalid value stops the startup; if the account already exists nothing happens, so the
variables can stay or go. The password is a credential: it only lives in `.env`. Change it after the first login (a
password change does not exist yet, RF1.8) and remove the variable. Consent to the data policy is dated at the seeding.

`LoginComposeIT` runs the login end to end: auth-service and client-service for real, with the real Firebase adapters
against the emulator (only notification-service is a fake). It covers the unverified email (403), activation and the
`role` claim, the lock after 5 failures (also refused by Firebase when called directly), the lock surviving a restart,
the end of the lock, the per-IP limit (429) and Firebase being down (503). The lock end is simulated by moving
`locked_until` in the database; `docker compose` starts the emulator only when it is named (profile `firebase`).

Logs of the services are saved in `target/integration-*.log`; add `-Dfixgo.it.keep=true` to leave the stack up.
It is not part of the default build.
