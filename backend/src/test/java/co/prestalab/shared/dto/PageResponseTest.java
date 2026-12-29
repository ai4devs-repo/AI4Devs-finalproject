package co.prestalab.shared.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.prestalab.shared.exception.ErrorCode;
import co.prestalab.shared.exception.ValidationException;
import co.prestalab.shared.web.SortWhitelist;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class PageResponseTest {

    @Test
    void copiesPageMetadata() {
        var page = new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 5);

        PageResponse<String> response = PageResponse.from(page);

        assertThat(response.content()).containsExactly("a", "b");
        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.totalElements()).isEqualTo(5);
        assertThat(response.totalPages()).isEqualTo(3);
    }

    @Test
    void mapsContent() {
        var page = new PageImpl<>(List.of(1, 2), PageRequest.of(0, 20), 2);

        assertThat(PageResponse.from(page, n -> "n" + n).content()).containsExactly("n1", "n2");
    }

    @Test
    void sortWhitelistAcceptsAllowedProperties() {
        var pageable = PageRequest.of(0, 20, Sort.by("name"));

        assertThat(SortWhitelist.require(pageable, Set.of("name", "inventoryCode"))).isSameAs(pageable);
        assertThat(SortWhitelist.require(PageRequest.of(0, 20), Set.of("name"))).isNotNull();
    }

    @Test
    void sortWhitelistRejectsOtherPropertiesWithValidationError() {
        var pageable = PageRequest.of(0, 20, Sort.by("passwordHash"));

        assertThatThrownBy(() -> SortWhitelist.require(pageable, Set.of("name")))
                .isInstanceOfSatisfying(ValidationException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(ex.getProperties().get("errors").toString()).contains("sort");
                });
    }
}
