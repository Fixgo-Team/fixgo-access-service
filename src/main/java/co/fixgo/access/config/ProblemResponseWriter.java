package co.fixgo.access.config;

import co.fixgo.access.exception.ErrorCode;
import co.fixgo.access.exception.ProblemDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/** Writes the standard error body from the security filters, which run before Spring MVC's exception handler. */
final class ProblemResponseWriter {

    private ProblemResponseWriter() {
    }

    static void write(JsonMapper mapper, HttpServletRequest req, HttpServletResponse res, ErrorCode code,
                      String detail) throws IOException {
        ProblemDetail pd = ProblemDetails.of(code, detail, req.getRequestURI());
        // Same fields as the MVC handler's body, written without Spring's ProblemDetail mixin.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", pd.getTitle());
        body.put("status", pd.getStatus());
        body.put("detail", pd.getDetail());
        body.put("instance", req.getRequestURI());
        body.putAll(pd.getProperties());
        res.setStatus(code.status().value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write(mapper.writeValueAsString(body));
    }
}
