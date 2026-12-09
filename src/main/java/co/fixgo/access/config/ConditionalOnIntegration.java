package co.fixgo.access.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Conditional;

/**
 * Activates a bean only when an integration is in the given mode ({@code fake} or {@code real}).
 * Each integration has its own setting, {@code fixgo.integrations.<port>} (identity, client-service,
 * notification); when it is blank or missing, the global {@code fixgo.integrations.mode} applies, and when
 * that is missing too the mode is {@code real}. This lets one service mix real and fake neighbours.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@Conditional(OnIntegrationCondition.class)
public @interface ConditionalOnIntegration {

    /** identity, client-service or notification. */
    String port();

    /** fake or real. */
    String mode();
}
