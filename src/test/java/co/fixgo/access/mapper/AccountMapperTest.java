package co.fixgo.access.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import co.fixgo.access.dto.AccountResponse;
import co.fixgo.access.dto.AccountSummaryResponse;
import co.fixgo.access.model.Account;
import co.fixgo.access.model.AccountStatus;
import co.fixgo.access.model.DocumentType;
import co.fixgo.access.model.Role;
import java.lang.reflect.Field;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AccountMapperTest {

    private final AccountMapper mapper = new AccountMapper();

    private static Role roleNamed(String name) throws Exception {
        var ctor = Role.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        Role role = ctor.newInstance();
        Field f = Role.class.getDeclaredField("name");
        f.setAccessible(true);
        f.set(role, name);
        return role;
    }

    private Account account() throws Exception {
        return Account.builder()
            .firebaseUid("secret-uid").email("a@x.co").username("anap")
            .documentType(DocumentType.CC).documentNumber("123")
            .birthDate(LocalDate.of(1990, 1, 1)).role(roleNamed("CLIENT"))
            .dataConsentAt(Instant.now()).dataPolicyVersion("1.0").build();
    }

    @Test
    void mapsAccountToResponse() throws Exception {
        AccountResponse r = mapper.toResponse(account());
        assertThat(r.email()).isEqualTo("a@x.co");
        assertThat(r.username()).isEqualTo("anap");
        assertThat(r.documentType()).isEqualTo(DocumentType.CC);
        assertThat(r.role()).isEqualTo("CLIENT");
        assertThat(r.status()).isEqualTo(AccountStatus.PENDING_VERIFICATION);
        assertThat(r.toString()).doesNotContain("secret-uid");
    }

    @Test
    void mapsAccountToSummary() throws Exception {
        AccountSummaryResponse s = mapper.toSummary(account());
        assertThat(s.username()).isEqualTo("anap");
        assertThat(s.role()).isEqualTo("CLIENT");
        assertThat(s.status()).isEqualTo(AccountStatus.PENDING_VERIFICATION);
    }
}
