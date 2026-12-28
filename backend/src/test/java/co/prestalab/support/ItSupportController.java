package co.prestalab.support;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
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

    @GetMapping("/boom")
    public String boom() {
        throw new IllegalStateException("detalle-interno-secreto");
    }
}
