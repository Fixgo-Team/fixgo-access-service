package co.fixgo.access.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.dto.RegisterRequest;
import co.fixgo.access.dto.RegisterResponse;
import co.fixgo.access.exception.ConflictException;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.repository.AccountRepository;
import co.fixgo.access.service.RegistrationService;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registration against the real MySQL (development database; docker compose up -d mysql). Uses unique
 * fictitious data and rolls back. The failure audit records are committed on purpose (audit_log is insert-only).
 */
@SpringBootTest
@Transactional
class RegistrationIntegrationTest {

    @Autowired RegistrationService service;
    @Autowired AccountRepository accounts;

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static RegisterRequest request(String email, String username, String document) {
        return new RegisterRequest("Persona Ficticia", "3000000000", email, username, "claveSegura1",
            DocumentType.CC, document, LocalDate.of(1990, 5, 20), true, "1.0");
    }

    @Test
    void registersAndRejectsEachKindOfDuplicate() {
        String id = unique();
        String email = "t" + id + "@example.com";
        String username = "u" + id;
        String document = id;

        RegisterResponse created = service.register(request(" " + email.toUpperCase() + " ", username, document), "127.0.0.1");
        assertThat(created.id()).isNotNull();
        assertThat(accounts.findByEmail(email)).isPresent();

        assertThatThrownBy(() -> service.register(request(email, "x" + id, "9" + id), null))
            .isInstanceOf(ConflictException.class).hasMessage("Email already registered");
        assertThatThrownBy(() -> service.register(request("o" + email, username, "9" + id), null))
            .isInstanceOf(ConflictException.class).hasMessage("Username already taken");
        assertThatThrownBy(() -> service.register(request("p" + email, "y" + id, document), null))
            .isInstanceOf(ConflictException.class).hasMessage("Document already registered");
    }
}
