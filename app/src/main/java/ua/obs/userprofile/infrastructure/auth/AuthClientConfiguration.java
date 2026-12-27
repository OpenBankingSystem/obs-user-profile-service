package ua.obs.userprofile.infrastructure.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;
import ua.obs.auth.api.v1.AccessContextServiceGrpc;
import ua.obs.auth.api.v1.CustomerIdentityServiceGrpc;

/** mTLS channel to Auth; this workload must be listed in AUTH_IDENTITY_READERS and AUTH_SESSION_READERS. */
@Configuration(proxyBeanMethods = false)
class AuthClientConfiguration {
    @Bean AccessContextServiceGrpc.AccessContextServiceBlockingStub accessContext(GrpcChannelFactory channels) {
        return AccessContextServiceGrpc.newBlockingStub(channels.createChannel("auth"));
    }

    @Bean CustomerIdentityServiceGrpc.CustomerIdentityServiceBlockingStub customerIdentities(GrpcChannelFactory channels) {
        return CustomerIdentityServiceGrpc.newBlockingStub(channels.createChannel("auth"));
    }
}
