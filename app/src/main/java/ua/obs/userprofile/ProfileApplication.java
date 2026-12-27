package ua.obs.userprofile;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import ua.obs.userprofile.interfaces.grpc.WorkloadAccessProperties;
import ua.obs.tls.HybridTls;

/**
 * Layers: {@code domain} (plain Java model and repository ports), {@code application} (use cases and ports for other
 * services), {@code infrastructure} (PostgreSQL, Auth and anti-fraud clients) and {@code interfaces} (gRPC, HTTP, Kafka).
 */
@SpringBootApplication
@EnableConfigurationProperties(WorkloadAccessProperties.class)
public class ProfileApplication {
    public static void main(String[] args) {
        HybridTls.require();
        SpringApplication.run(ProfileApplication.class, args);
    }

    @Bean Clock clock() {
        return Clock.systemUTC();
    }
}
