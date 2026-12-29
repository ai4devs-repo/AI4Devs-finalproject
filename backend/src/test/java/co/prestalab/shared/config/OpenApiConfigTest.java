package co.prestalab.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.List;
import org.junit.jupiter.api.Test;

class OpenApiConfigTest {

    private final OpenApiConfig config = new OpenApiConfig();

    @Test
    void baseDocumentDeclaresVersionServerAndSecuritySchemes() {
        OpenAPI api = config.prestaLabOpenApi();

        assertThat(api.getInfo().getVersion()).isEqualTo("0.9.0");
        assertThat(api.getServers()).singleElement().satisfies(s -> assertThat(s.getUrl()).isEqualTo("/"));
        assertThat(api.getComponents().getSecuritySchemes()).containsKeys("bearerAuth", "refreshCookie", "cronSecret");
        assertThat(api.getSecurity()).hasSize(1);
    }

    @Test
    void protectedOperationsGetCommonErrorResponses() {
        OpenAPI api = config.prestaLabOpenApi();
        Operation protectedOp = new Operation().responses(new ApiResponses().addApiResponse("200", new ApiResponse()));
        api.setPaths(new Paths().addPathItem("/api/x", new PathItem().get(protectedOp)));

        config.commonErrorsCustomizer().customise(api);

        assertThat(protectedOp.getResponses()).containsKeys("200", "401", "403", "500");
        assertThat(protectedOp.getResponses().get("401").getContent()).containsKey("application/problem+json");
        assertThat(api.getComponents().getSchemas()).containsKey("ProblemDetail");
        assertThat(api.getComponents().getSchemas().get("ProblemDetail").getRequired())
                .contains("code", "requestId", "timestamp");
    }

    @Test
    void publicOperationsOnlyGet500AndDocumentedResponsesAreKept() {
        OpenAPI api = config.prestaLabOpenApi();
        ApiResponse custom = new ApiResponse().description("propia");
        Operation publicOp = new Operation().security(List.of())
                .responses(new ApiResponses().addApiResponse("401", custom));
        api.setPaths(new Paths().addPathItem("/api/auth/login", new PathItem().post(publicOp)));

        config.commonErrorsCustomizer().customise(api);

        assertThat(publicOp.getResponses()).containsKeys("401", "500").doesNotContainKey("403");
        assertThat(publicOp.getResponses().get("401")).isSameAs(custom);
    }

    @Test
    void documentWithoutPathsStillGetsTheProblemSchema() {
        OpenAPI api = new OpenAPI();

        config.commonErrorsCustomizer().customise(api);

        assertThat(api.getComponents().getSchemas()).containsKey("ProblemDetail");
    }
}
