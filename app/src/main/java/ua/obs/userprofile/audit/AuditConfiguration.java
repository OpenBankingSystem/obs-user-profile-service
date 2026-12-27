package ua.obs.userprofile.audit;

import javax.sql.DataSource;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import ua.obs.messaging.AuditOutboxRelay;
import ua.obs.messaging.AuditOutboxStore;

@Configuration(proxyBeanMethods=false)
@EnableScheduling
@EnableConfigurationProperties(KafkaProperties.class)
public class AuditConfiguration {
    @Bean
    AuditOutboxStore auditOutboxStore(DataSource dataSource, PlatformTransactionManager manager,
            @Value("${obs.audit.schema:user_profile}") String schema) {
        return new AuditOutboxStore(dataSource, manager, schema);
    }
    @Bean("auditKafkaProducerFactory")
    @ConditionalOnProperty(prefix="obs.audit", name="relay-enabled", havingValue="true", matchIfMissing=true)
    DefaultKafkaProducerFactory<String, String> auditKafkaProducerFactory(KafkaProperties properties,
            @Value("${obs.audit.publish-timeout-ms:10000}") long timeoutMillis) {
        var config = properties.buildProducerProperties();
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 1);
        config.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, timeoutMillis);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, Math.toIntExact(timeoutMillis));
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, Math.toIntExact(Math.min(5000, timeoutMillis - 100)));
        config.put(ProducerConfig.LINGER_MS_CONFIG, 5);
        config.put(ProducerConfig.BATCH_SIZE_CONFIG, 65536);
        config.put(ProducerConfig.MAX_REQUEST_SIZE_CONFIG, 131072);
        return new DefaultKafkaProducerFactory<>(config);
    }
    @Bean("auditKafkaTemplate")
    @ConditionalOnProperty(prefix="obs.audit", name="relay-enabled", havingValue="true", matchIfMissing=true)
    KafkaTemplate<String, String> auditKafkaTemplate(@Qualifier("auditKafkaProducerFactory") DefaultKafkaProducerFactory<String, String> factory) {
        return new KafkaTemplate<>(factory);
    }
    @Bean
    @ConditionalOnProperty(prefix="obs.audit", name="relay-enabled", havingValue="true", matchIfMissing=true)
    AuditOutboxRelay auditOutboxRelay(AuditOutboxStore store, @Qualifier("auditKafkaTemplate") KafkaTemplate<String, String> kafka,
            @Value("${obs.audit.batch-size:100}") int batchSize, @Value("${obs.audit.publish-timeout-ms:10000}") long timeoutMillis) {
        return new AuditOutboxRelay(store, kafka, batchSize, timeoutMillis);
    }
}
