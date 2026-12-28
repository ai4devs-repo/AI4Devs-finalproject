package co.prestalab.catalog.dto;

import static org.assertj.core.api.Assertions.assertThat;

import co.prestalab.catalog.domain.EquipmentStatus;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Reglas RN-02a.1 y RN-02a.3 con los mensajes exactos de HU-02a: nada invalido llega a la entidad. */
class EquipmentRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void init() {
        Locale.setDefault(Locale.forLanguageTag("es-CO"));
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    private static EquipmentRequest valid() {
        return new EquipmentRequest("LAB-001", "Portátil Lenovo", "Con cargador", 2L, 5, EquipmentStatus.DISPONIBLE,
                null);
    }

    private static List<String> messages(EquipmentRequest request) {
        return validator.validate(request).stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage()).sorted().toList();
    }

    @Test
    void aCompleteRequestIsValid() {
        assertThat(messages(valid())).isEmpty();
    }

    @Test
    void zeroUnitsAreRejectedWithTheMessageOfTheStory() {
        EquipmentRequest request = new EquipmentRequest("LAB-001", "Portátil", null, 2L, 0,
                EquipmentStatus.DISPONIBLE, null);

        assertThat(messages(request)).containsExactly("totalUnits: Las unidades deben ser al menos 1");
    }

    @Test
    void negativeUnitsUseTheSameMessage() {
        EquipmentRequest request = new EquipmentRequest("LAB-001", "Portátil", null, 2L, -3,
                EquipmentStatus.MANTENIMIENTO, null);

        assertThat(messages(request)).containsExactly("totalUnits: Las unidades deben ser al menos 1");
    }

    @Test
    void missingFieldsAreReportedAsRequired() {
        EquipmentRequest request = new EquipmentRequest(null, "  ", null, null, null, null, null);

        assertThat(messages(request)).containsExactly(
                "categoryId: Este campo es obligatorio",
                "inventoryCode: Este campo es obligatorio",
                "name: Este campo es obligatorio",
                "status: Este campo es obligatorio",
                "totalUnits: Este campo es obligatorio");
    }

    @Test
    void textsLongerThanTheColumnsAreRejected() {
        EquipmentRequest request = new EquipmentRequest("X".repeat(31), "N".repeat(121), "D".repeat(501), 2L, 1,
                EquipmentStatus.DISPONIBLE, null);

        assertThat(messages(request)).containsExactly(
                "description: No puede superar 500 caracteres",
                "inventoryCode: No puede superar 30 caracteres",
                "name: No puede superar 120 caracteres");
    }

    @Test
    void aNegativeVersionIsRejected() {
        EquipmentRequest request = new EquipmentRequest("LAB-001", "Portátil", null, 2L, 1,
                EquipmentStatus.DISPONIBLE, -1L);

        assertThat(messages(request)).containsExactly("version: La versión no es válida");
    }
}
