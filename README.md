# fixgo-access-service
Microservicio de Control de Accesos de FixGo: usuarios, roles y autenticación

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
