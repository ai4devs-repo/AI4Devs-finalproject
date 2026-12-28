package co.prestalab.shared.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class TimeMapperTest {

    private final TimeMapper mapper = new TimeMapper(ZoneId.of("America/Bogota"));

    @Test
    void convertsLocalTimeToOffsetOfTheInstitution() {
        var result = mapper.toOffsetDateTime(LocalDateTime.of(2026, 11, 10, 9, 5));

        assertThat(result).hasToString("2026-11-10T09:05-05:00");
    }

    @Test
    void nullStaysNull() {
        assertThat(mapper.toOffsetDateTime(null)).isNull();
    }
}
