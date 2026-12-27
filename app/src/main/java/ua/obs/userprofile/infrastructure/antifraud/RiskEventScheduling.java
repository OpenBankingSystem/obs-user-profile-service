package ua.obs.userprofile.infrastructure.antifraud;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Periodic outbox delivery; disable with {@code profile.risk-events.dispatch-enabled=false} to dispatch manually. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "profile.risk-events.dispatch-enabled", havingValue = "true", matchIfMissing = true)
class RiskEventScheduling {
    private final RiskEventDispatcher dispatcher;

    RiskEventScheduling(RiskEventDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(fixedDelayString = "${profile.risk-events.dispatch-interval:2s}")
    void dispatch() {
        dispatcher.dispatchDue();
    }
}
