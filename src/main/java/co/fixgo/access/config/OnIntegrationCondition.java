package co.fixgo.access.config;

import java.util.Map;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Evaluates {@link ConditionalOnIntegration}. */
class OnIntegrationCondition implements Condition {

    static final String PREFIX = "fixgo.integrations.";
    static final String DEFAULT_MODE = "real";

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Map<String, Object> attrs = metadata.getAnnotationAttributes(ConditionalOnIntegration.class.getName());
        String port = (String) attrs.get("port");
        String expected = (String) attrs.get("mode");
        return expected.equalsIgnoreCase(effectiveMode(context, port));
    }

    private static String effectiveMode(ConditionContext context, String port) {
        String specific = context.getEnvironment().getProperty(PREFIX + port);
        if (specific != null && !specific.isBlank()) {
            return specific.strip();
        }
        String global = context.getEnvironment().getProperty(PREFIX + "mode");
        return global != null && !global.isBlank() ? global.strip() : DEFAULT_MODE;
    }
}
