package co.prestalab.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.support.AbstractMySqlIT;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Capa web real de shared: filtros, seguridad, advice y OpenAPI sobre el contexto completo con MySQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
class SharedWebLayerIT extends AbstractMySqlIT {

    @Autowired
    private MockMvc mvc;

    @Test
    void healthIsPublic() throws Exception {
        mvc.perform(get("/api/actuator/health")).andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"));
    }

    @Test
    void docsAreOpenAndServeTheGeneratedContract() throws Exception {
        // /api/docs redirige hasta la UI y todo el recorrido (y sus recursos) queda bajo /api/docs.
        String next = "/api/docs";
        MvcResult ui = mvc.perform(get(next)).andReturn();
        for (int hops = 0; ui.getResponse().getRedirectedUrl() != null && hops < 5; hops++) {
            next = ui.getResponse().getRedirectedUrl();
            assertThat(next).startsWith("/api/docs");
            ui = mvc.perform(get(next)).andReturn();
        }
        assertThat(ui.getResponse().getStatus()).isEqualTo(200);
        assertThat(next).endsWith("index.html").contains("/api/docs/");
        assertThat(ui.getResponse().getContentAsString()).containsIgnoringCase("swagger");

        MvcResult json = mvc.perform(get("/api/docs/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("PrestaLab API"))
                .andExpect(jsonPath("$.info.version").value("0.3.0"))
                .andExpect(jsonPath("$.servers[0].url").value("/"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.code").exists())
                .andReturn();
        assertThat(json.getResponse().getContentAsString()).doesNotContain("it-support");

        // Salida para docs/api/openapi.yaml (la comparacion automatica es de OpenApiContractIT, PLAB-43).
        String yaml = mvc.perform(get("/api/docs/v3/api-docs.yaml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Path out = Path.of("target", "openapi", "openapi.generated.yaml");
        Files.createDirectories(out.getParent());
        Files.writeString(out, yaml, StandardCharsets.UTF_8);
    }

    @Test
    void anonymousRequestGets401ProblemDetailWithTheSameRequestIdAsTheHeader() throws Exception {
        MvcResult result = mvc.perform(get("/api/it-support/any").header("X-Request-Id", "trace-12345678"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(header().string("X-Request-Id", "trace-12345678"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.detail").value("Debes iniciar sesión"))
                .andExpect(jsonPath("$.instance").value("/api/it-support/any"))
                .andExpect(jsonPath("$.requestId").value("trace-12345678"))
                .andExpect(jsonPath("$.timestamp").value(containsString("-05:00")))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("WWW-Authenticate");
        assertThat(result.getResponse().getHeader("WWW-Authenticate")).isNull();
    }

    @Test
    void authenticatedRequestReachesTheController() throws Exception {
        mvc.perform(get("/api/it-support/any").with(user("1").roles("ESTUDIANTE")))
                .andExpect(status().isOk());
    }

    @Test
    void wrongRoleOnPreAuthorizeGets403AccessDenied() throws Exception {
        mvc.perform(get("/api/it-support/manager").with(user("1").roles("ESTUDIANTE")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Acceso denegado"))
                .andExpect(jsonPath("$.requestId").exists());
        mvc.perform(get("/api/it-support/manager").with(user("2").roles("ENCARGADO")))
                .andExpect(status().isOk());
    }

    @Test
    void bodyValidationReturns400WithFieldErrors() throws Exception {
        mvc.perform(post("/api/it-support/validate").with(user("1").roles("ESTUDIANTE"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[*].message", hasItem("La cantidad debe ser al menos 1")));
    }

    @Test
    void malformedJsonReturns400WithoutFrameworkText() throws Exception {
        mvc.perform(post("/api/it-support/validate").with(user("1").roles("ESTUDIANTE"))
                        .contentType(MediaType.APPLICATION_JSON).content("{rota"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("La solicitud no tiene un formato válido"));
    }

    @Test
    void unknownRouteReturns404ProblemDetail() throws Exception {
        mvc.perform(get("/api/no-existe").with(user("1").roles("ESTUDIANTE")))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void unexpectedErrorReturns500WithReferenceCodeAndNoInternals() throws Exception {
        MvcResult result = mvc.perform(get("/api/it-support/boom").with(user("1").roles("ESTUDIANTE"))
                        .header("X-Request-Id", "boom-12345678"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Ocurrió un error inesperado. Código de referencia: boom-12345678"))
                .andExpect(jsonPath("$.detail").value(not(containsString("secreto"))))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("detalle-interno-secreto");
    }

    @Test
    void dtoDatesSerializeWithTheInstitutionOffset() throws Exception {
        // Un 401 lleva timestamp del Clock con el desplazamiento de America/Bogota.
        mvc.perform(get("/api/it-support/any")).andExpect(jsonPath("$.timestamp")
                .value(org.hamcrest.Matchers.matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?-05:00")));
    }
}
