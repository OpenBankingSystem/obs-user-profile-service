package ua.obs.userprofile.interfaces.grpc;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/** Exact SPIFFE URI SAN allowlists per RPC group. An empty list denies the group. */
@ConfigurationProperties("profile.grpc")
public record WorkloadAccessProperties(Set<String> creators, Set<String> readers, Set<String> editors, Set<String> settingsEditors,
        Set<String> settingsReaders) {
    public WorkloadAccessProperties(Set<String> creators, Set<String> readers, Set<String> editors, Set<String> settingsEditors) {
        this(creators, readers, editors, settingsEditors, null);
    }

    @ConstructorBinding
    public WorkloadAccessProperties {
        creators = copy(creators);
        readers = copy(readers);
        editors = copy(editors);
        settingsEditors = copy(settingsEditors);
        settingsReaders = copy(settingsReaders);
    }

    private static Set<String> copy(Set<String> workloads) {
        return workloads == null ? Set.of() : Set.copyOf(workloads);
    }
}
