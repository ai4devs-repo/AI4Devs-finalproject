package co.prestalab.shared.mapper;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Conversiones de tiempo para MapStruct: instantes locales de la BD a {@code OffsetDateTime} de la institucion. */
@Component
@RequiredArgsConstructor
public class TimeMapper {

    private final ZoneId institutionZone;

    public OffsetDateTime toOffsetDateTime(LocalDateTime local) {
        return local == null ? null : local.atZone(institutionZone).toOffsetDateTime();
    }
}
