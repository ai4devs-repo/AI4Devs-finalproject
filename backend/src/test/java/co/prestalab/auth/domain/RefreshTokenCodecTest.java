package co.prestalab.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class RefreshTokenCodecTest {

    @Test
    void generatesUrlSafeTokensOf32RandomBytesThatDiffer() {
        String first = RefreshTokenCodec.generate();
        String second = RefreshTokenCodec.generate();

        assertThat(first).isNotEqualTo(second).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(Base64.getUrlDecoder().decode(first)).hasSize(32);
    }

    @Test
    void hashIsAnSha256OfThirtyTwoBytesAndIsDeterministic() {
        String token = RefreshTokenCodec.generate();

        assertThat(RefreshTokenCodec.hash(token)).hasSize(32).isEqualTo(RefreshTokenCodec.hash(token));
        assertThat(RefreshTokenCodec.hash(token)).isNotEqualTo(RefreshTokenCodec.hash(RefreshTokenCodec.generate()));
    }

    @Test
    void hashOfAbsentBlankOrOversizedValuesIsNull() {
        assertThat(RefreshTokenCodec.hash(null)).isNull();
        assertThat(RefreshTokenCodec.hash("  ")).isNull();
        assertThat(RefreshTokenCodec.hash("a".repeat(129))).isNull();
    }

    @Test
    void fingerprintIsShortStableAndDoesNotContainTheValue() {
        String fingerprint = RefreshTokenCodec.fingerprint("ana@institucion.edu");

        assertThat(fingerprint).hasSize(12).isEqualTo(RefreshTokenCodec.fingerprint("ana@institucion.edu"))
                .doesNotContain("ana");
        assertThat(RefreshTokenCodec.fingerprint(null)).hasSize(12);
    }
}
