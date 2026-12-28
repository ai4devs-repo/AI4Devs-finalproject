package co.prestalab.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.benmanes.caffeine.cache.Cache;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.caffeine.CaffeineCacheManager;

class CacheConfigTest {

    private final CaffeineCacheManager manager = new CaffeineCacheManager();

    CacheConfigTest() {
        new CacheConfig().caffeineCachesCustomizer().customize(manager);
    }

    @Test
    void registersOnlyThePresentationCaches() {
        assertThat(manager.getCacheNames()).containsExactlyInAnyOrder("categories", "equipmentSummaries");
        assertThat(CacheNames.CATEGORIES).isEqualTo("categories");
        assertThat(CacheNames.EQUIPMENT_SUMMARIES).isEqualTo("equipmentSummaries");
    }

    @Test
    void categoriesExpireAfterSixtyMinutes() {
        Cache<Object, Object> cache = ((CaffeineCache) manager.getCache("categories")).getNativeCache();

        assertThat(cache.policy().expireAfterWrite().orElseThrow().getExpiresAfter(TimeUnit.MINUTES)).isEqualTo(60);
    }

    @Test
    void equipmentSummariesExpireAfterTenMinutesAndAreBounded() {
        Cache<Object, Object> cache = ((CaffeineCache) manager.getCache("equipmentSummaries")).getNativeCache();

        assertThat(cache.policy().expireAfterWrite().orElseThrow().getExpiresAfter(TimeUnit.MINUTES)).isEqualTo(10);
        assertThat(cache.policy().eviction().orElseThrow().getMaximum()).isEqualTo(2_000);
        assertThat(CacheConfig.EQUIPMENT_SUMMARIES_TTL).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void valuesAreStoredAndRetrieved() {
        var cache = manager.getCache("categories");
        cache.put("all", "x");

        assertThat(cache.get("all", String.class)).isEqualTo("x");
    }
}
