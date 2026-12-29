package co.prestalab.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.prestalab.support.AbstractMySqlIT;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contrato: el OpenAPI que genera springdoc en ejecucion coincide con docs/api/openapi.yaml versionado.
 * Para regenerar el archivo tras cambiar el contrato: ./mvnw verify -Pintegration -Dopenapi.update=true
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "it-support"})
class OpenApiContractIT extends AbstractMySqlIT {

    private static final Path VERSIONED = Path.of("..", "docs", "api", "openapi.yaml");
    private static final ObjectMapper YAML = new YAMLMapper();

    @Autowired
    private MockMvc mvc;

    @Test
    void generatedContractMatchesTheVersionedOpenApiFile() throws Exception {
        String generated = mvc.perform(get("/api/docs/v3/api-docs.yaml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(VERSIONED, generated, StandardCharsets.UTF_8);
        }

        assertThat(VERSIONED).as("contrato versionado docs/api/openapi.yaml").exists();
        JsonNode expected = YAML.readTree(Files.readString(VERSIONED, StandardCharsets.UTF_8));
        JsonNode actual = YAML.readTree(generated);

        assertThat(actual)
                .as("El contrato generado difiere de docs/api/openapi.yaml; regenerar con "
                        + "./mvnw verify -Pintegration -Dopenapi.update=true y revisar el diff")
                .isEqualTo(expected);
    }

    @Test
    void generatedContractDoesNotExposeTestOnlyEndpoints() throws Exception {
        String generated = mvc.perform(get("/api/docs/v3/api-docs.yaml")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(generated).doesNotContain("it-support");
    }
}
