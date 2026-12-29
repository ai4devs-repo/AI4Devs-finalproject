package co.prestalab.support;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints solo de prueba (perfil it-support, ocultos en OpenAPI) para ejercitar la capa web real. */
@Hidden
@Profile("it-support")
@RestController
@RequestMapping("/api/it-support")
public class ItSupportController {

    private final JdbcTemplate jdbc;

    public ItSupportController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Body(@NotBlank(message = "Obligatorio") String name,
            @Min(value = 1, message = "La cantidad debe ser al menos 1") int quantity) {}

    @GetMapping("/manager")
    @PreAuthorize("hasRole('ENCARGADO')")
    public String manager() {
        return "ok";
    }

    @GetMapping("/any")
    public String any() {
        return "ok";
    }

    @PostMapping("/validate")
    public String validate(@Valid @RequestBody Body body) {
        return "ok";
    }

    /** Viola chk_refresh_tokens_expiry en MySQL real (error 3819) para probar su traduccion a 409. */
    @GetMapping("/check-violation/{sessionId}")
    public String checkViolation(@PathVariable long sessionId) {
        jdbc.update("UPDATE refresh_tokens SET expires_at = DATE_ADD(session_expires_at, INTERVAL 1 HOUR) WHERE id = ?",
                sessionId);
        return "no deberia llegar aqui";
    }

    @GetMapping("/boom")
    public String boom() {
        throw new IllegalStateException("detalle-interno-secreto");
    }
}
