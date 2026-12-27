package ua.obs.userprofile.infrastructure.antifraud;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;
import ua.obs.antifraud.api.v1.SecurityEventServiceGrpc;

/** mTLS channel to anti-fraud; this workload must be listed in FRAUD_EVENT_SOURCES. */
@Configuration(proxyBeanMethods = false)
class AntiFraudClientConfiguration {
    @Bean SecurityEventServiceGrpc.SecurityEventServiceBlockingStub securityEvents(GrpcChannelFactory channels) {
        return SecurityEventServiceGrpc.newBlockingStub(channels.createChannel("anti-fraud"));
    }
}
