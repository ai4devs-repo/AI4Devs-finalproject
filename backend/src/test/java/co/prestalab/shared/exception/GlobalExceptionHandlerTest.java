package co.prestalab.shared.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    private static final String REQUEST_ID = "req-12345678";
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        MDC.put(ProblemDetailFactory.MDC_REQUEST_ID, REQUEST_ID);
        Clock clock = Clock.fixed(Instant.parse("2026-11-03T19:22:05Z"), ZoneId.of("America/Bogota"));
        ObjectMapper mapper = Jackson2ObjectMapperBuilder.json()
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new StubController())
                .setControllerAdvice(new GlobalExceptionHandler(new ProblemDetailFactory(clock, mapper)))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .setValidator(validator)
                .build();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void conflictCarriesCodeDetailAndExtensions() throws Exception {
        mvc.perform(get("/stub/conflict"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.type").value("https://prestalab/errors/insufficient-units"))
                .andExpect(jsonPath("$.title").value("Unidades insuficientes"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Unidades insuficientes"))
                .andExpect(jsonPath("$.instance").value("/stub/conflict"))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_UNITS"))
                .andExpect(jsonPath("$.requestId").value(REQUEST_ID))
                .andExpect(jsonPath("$.timestamp").value("2026-11-03T14:22:05-05:00"))
                .andExpect(jsonPath("$.items[0].available").value(1));
    }

    @Test
    void notFoundUnauthorizedAndForbiddenMapToTheirStatus() throws Exception {
        mvc.perform(get("/stub/not-found")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Préstamo no encontrado"));
        mvc.perform(get("/stub/unauthorized")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        mvc.perform(get("/stub/forbidden")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get("/stub/bad-request")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RETURN_QUANTITIES_MISMATCH"));
    }

    @Test
    void tooManyRequestsSetsRetryAfterHeader() throws Exception {
        mvc.perform(get("/stub/too-many"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    }

    @Test
    void concurrentModificationIsConflict() throws Exception {
        mvc.perform(get("/stub/concurrent")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        mvc.perform(get("/stub/optimistic")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        mvc.perform(get("/stub/pessimistic")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void dataIntegrityViolationNeverLeaksDatabaseText() throws Exception {
        mvc.perform(get("/stub/integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"))
                .andExpect(jsonPath("$.detail").value("No se pudo guardar por un conflicto de datos"))
                .andExpect(jsonPath("$.detail").value(not(containsString("uk_users_email"))));
    }

    @Test
    void mysqlCheckConstraintViolationIsAConflictNotAServerError() throws Exception {
        mvc.perform(get("/stub/check-violation"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"))
                .andExpect(jsonPath("$.detail").value("No se pudo guardar por un conflicto de datos"))
                .andExpect(jsonPath("$.detail").value(not(containsString("chk_refresh_tokens"))));
    }

    @Test
    void otherUncategorizedSqlErrorsStayInternalErrors() throws Exception {
        mvc.perform(get("/stub/other-sql-error"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void methodSecurityDenialIsForbidden() throws Exception {
        mvc.perform(get("/stub/denied")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Acceso denegado"));
    }

    @Test
    void beanValidationListsFieldErrorsWithoutValues() throws Exception {
        mvc.perform(post("/stub/validate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("La solicitud tiene datos inválidos"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("quantity")))
                .andExpect(jsonPath("$.errors[*].message", hasItem("La cantidad debe ser al menos 1")));
    }

    @Test
    void aValueThatCannotBeConvertedNeverExposesFrameworkText() throws Exception {
        mvc.perform(get("/stub/filter").param("kind", "NOPE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("kind"))
                .andExpect(jsonPath("$.errors[0].message").value("El valor no es válido"))
                .andExpect(content().string(not(containsString("Failed to convert"))));
    }

    @Test
    void parameterConstraintsReportTheParameterName() throws Exception {
        mvc.perform(get("/stub/param").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    void unreadableBodyIsMalformedWithoutJacksonDetail() throws Exception {
        mvc.perform(post("/stub/validate").contentType(MediaType.APPLICATION_JSON).content("{no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("La solicitud no tiene un formato válido"))
                .andExpect(jsonPath("$.requestId").value(REQUEST_ID));
    }

    @Test
    void missingParameterAndWrongTypeAreMalformed() throws Exception {
        mvc.perform(get("/stub/param")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mvc.perform(get("/stub/param").param("size", "abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void wrongMethodIs405() throws Exception {
        mvc.perform(post("/stub/conflict")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unexpectedErrorIsGenericWithReferenceCodeOnly() throws Exception {
        mvc.perform(get("/stub/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Ocurrió un error inesperado. Código de referencia: " + REQUEST_ID))
                .andExpect(jsonPath("$.detail").value(not(containsString("secreto-interno"))))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @RestController
    @RequestMapping("/stub")
    static class StubController {

        record Body(@NotBlank String name, @Min(value = 1, message = "La cantidad debe ser al menos 1") int quantity) {}

        @GetMapping("/conflict")
        void conflict() {
            throw new ConflictException(ErrorCode.INSUFFICIENT_UNITS).with("items",
                    List.of(java.util.Map.of("equipmentId", 12, "name", "Trípode", "requested", 2, "available", 1)));
        }

        @GetMapping("/not-found")
        void notFound() {
            throw new ResourceNotFoundException(ErrorCode.LOAN_NOT_FOUND);
        }

        @GetMapping("/unauthorized")
        void unauthorized() {
            throw new UnauthorizedException(ErrorCode.SESSION_EXPIRED);
        }

        @GetMapping("/forbidden")
        void forbidden() {
            throw new ForbiddenOperationException(ErrorCode.ACCESS_DENIED);
        }

        @GetMapping("/bad-request")
        void badRequest() {
            throw new BadRequestException(ErrorCode.RETURN_QUANTITIES_MISMATCH);
        }

        @GetMapping("/too-many")
        void tooMany() {
            throw new TooManyRequestsException(900);
        }

        @GetMapping("/concurrent")
        void concurrent() {
            throw new ConcurrentModificationException();
        }

        @GetMapping("/optimistic")
        void optimistic() {
            throw new OptimisticLockingFailureException("version");
        }

        @GetMapping("/pessimistic")
        void pessimistic() {
            throw new PessimisticLockingFailureException("lock timeout");
        }

        @GetMapping("/integrity")
        void integrity() {
            throw new DataIntegrityViolationException("Duplicate entry 'a@b.c' for key 'uk_users_email'");
        }

        @GetMapping("/check-violation")
        void checkViolation() {
            throw new org.springframework.jdbc.UncategorizedSQLException("insert", "INSERT ...",
                    new java.sql.SQLException("Check constraint 'chk_refresh_tokens_expiry' is violated.", "HY000", 3819));
        }

        @GetMapping("/other-sql-error")
        void otherSqlError() {
            throw new org.springframework.jdbc.UncategorizedSQLException("insert", "INSERT ...",
                    new java.sql.SQLException("boom", "HY000", 1105));
        }

        @GetMapping("/denied")
        void denied() {
            throw new AccessDeniedException("hasRole");
        }

        @PostMapping("/validate")
        void validate(@Valid @RequestBody Body body) {
            // no-op
        }

        enum Kind { A, B }

        record Filter(Kind kind) {}

        @GetMapping("/filter")
        void filter(@Valid Filter filter) {
            // no-op
        }

        @GetMapping("/param")
        void param(@RequestParam @Min(1) int size) {
            // no-op
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("secreto-interno");
        }
    }
}
