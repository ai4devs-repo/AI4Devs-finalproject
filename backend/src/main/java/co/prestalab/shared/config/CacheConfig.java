package co.prestalab.shared.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.boot.autoconfigure.cache.CacheManagerCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Caffeine local (ADR 0001, 4.1): {@code categories} 60 min y {@code equipmentSummaries} 10 min con maximo
 * 2000 entradas. Se registran como personalizador para que {@code spring.cache.type=none} siga desactivandolas
 * en las pruebas de integracion.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    static final Duration CATEGORIES_TTL = Duration.ofMinutes(60);
    static final Duration EQUIPMENT_SUMMARIES_TTL = Duration.ofMinutes(10);
    static final long EQUIPMENT_SUMMARIES_MAX_SIZE = 2_000;

    @Bean
    public CacheManagerCustomizer<CaffeineCacheManager> caffeineCachesCustomizer() {
        return manager -> {
            manager.registerCustomCache(CacheNames.CATEGORIES,
                    Caffeine.newBuilder().expireAfterWrite(CATEGORIES_TTL).build());
            manager.registerCustomCache(CacheNames.EQUIPMENT_SUMMARIES, Caffeine.newBuilder()
                    .expireAfterWrite(EQUIPMENT_SUMMARIES_TTL).maximumSize(EQUIPMENT_SUMMARIES_MAX_SIZE).build());
        };
    }
}
