package ua.obs.userprofile;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.google.protobuf.FieldMask;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.NettyChannelBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.server.lifecycle.GrpcServerLifecycle;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import ua.obs.userprofile.api.v1.*;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.application.IdempotencyKey;
import ua.obs.userprofile.application.IdentityDirectory;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.application.ProfileQueries;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.infrastructure.antifraud.RiskEventDispatcher;
import ua.obs.userprofile.interfaces.grpc.GrpcErrors;
import ua.obs.userprofile.interfaces.grpc.ProfileMessages;
import ua.obs.userprofile.interfaces.grpc.WorkloadAccessProperties;
import ua.obs.userprofile.interfaces.grpc.WorkloadAuthorizationInterceptor;
import ua.obs.userprofile.interfaces.messaging.OnboardingCommandHandler;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ProfileIntegrationTest {
    private static final String ID = "01900000-0000-7000-8000-000000000001";
    private static final String CALLER = "spiffe://obs.test/customer-provisioning";
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
    static final TlsTestMaterial tls;
    static {
        try { tls = new TlsTestMaterial(); postgres.start(); }
        catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", postgres::getJdbcUrl);
        p.add("spring.datasource.username", postgres::getUsername);
        p.add("spring.datasource.password", postgres::getPassword);
        p.add("profile.risk-events.dispatch-enabled", () -> false);
        p.add("spring.grpc.server.port", () -> 0);
        for (String bundle : List.of("grpc-server", "grpc-client")) {
            p.add("spring.ssl.bundle.pem." + bundle + ".keystore.certificate", () -> tls.authorized.certificate().toString());
            p.add("spring.ssl.bundle.pem." + bundle + ".keystore.private-key", () -> tls.authorized.key().toString());
            p.add("spring.ssl.bundle.pem." + bundle + ".truststore.certificate", () -> tls.caCertificate.toString());
        }
        for (String method : List.of("creators", "readers", "editors", "settings-editors"))
            p.add("profile.grpc." + method, () -> CALLER);
    }
    @Autowired GrpcServerLifecycle server;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManageProfiles profiles;
    @Autowired ProfileQueries queries;
    @Autowired ua.obs.userprofile.audit.AuditTrail auditTrail;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @MockitoBean IdentityDirectory identities;
    @MockitoBean ua.obs.antifraud.api.v1.SecurityEventServiceGrpc.SecurityEventServiceBlockingStub securityEvents;
    @Autowired RiskEventDispatcher riskEventDispatcher;
    @BeforeEach void reset() {
        jdbc.execute("TRUNCATE user_profile.users, user_profile.user_settings, "
                + "user_profile.mutation_requests, user_profile.audit_records, user_profile.risk_event_outbox, user_profile.audit_outbox");
        when(securityEvents.withDeadlineAfter(anyLong(), any())).thenReturn(securityEvents);
        org.mockito.Mockito.reset(identities);
    }
    @AfterAll static void cleanup() throws Exception {
        postgres.stop();
        try (var files = java.nio.file.Files.walk(tls.directory)) {
            for (var path : files.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.deleteIfExists(path);
        }
    }
    @Test void rolledBackAuditDoesNotSuppressFallbackButCommittedFactDoes() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
        var transaction = new org.springframework.transaction.support.TransactionTemplate(transactions);
        var context = ua.obs.userprofile.audit.AuditContext.workload(CALLER);
        try {
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                auditTrail.success(context, "USER_PROFILE_CREATED", "CREATE", null, null, null);
                throw new IllegalStateException("fixture rollback after audit insert");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_outbox", Integer.class)).isZero();
            assertThat(request.getAttribute("obs.audit.rejection-recorded")).isNull();
            transaction.executeWithoutResult(status -> auditTrail.success(context, "USER_PROFILE_CREATED", "CREATE", null, null, null));
            assertThat(request.getAttribute("obs.audit.rejection-recorded")).isEqualTo(Boolean.TRUE);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_outbox", Integer.class)).isEqualTo(1);
        } finally { org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes(); }
    }

    @Test void auditCommitsWithProfileAndIdempotentReplayDoesNotDuplicateIt() {
        var request = create("audit-create");
        var created = create(request);
        assertThat(create(request)).isEqualTo(created);
        String payload = jdbc.queryForObject("SELECT payload FROM user_profile.audit_outbox", String.class);
        assertThat(payload).contains("USER_PROFILE_CREATED", CALLER, created.id().toString())
                .doesNotContain(created.personal().firstName(), "personal", "phoneNum");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_outbox", Integer.class)).isEqualTo(1);
    }

    @Test void rejectedOutboxInsertRollsBackProfileAndRecordsFailureAfterRollback() {
        jdbc.execute("ALTER TABLE user_profile.audit_outbox ADD CONSTRAINT fixture_profile_audit CHECK (payload::jsonb->>'outcome'<>'AUDIT_OUTCOME_SUCCESS')");
        try {
            assertThatThrownBy(() -> create(create("audit-rollback"))).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.users", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.mutation_requests", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT payload::jsonb->>'outcome' FROM user_profile.audit_outbox", String.class)).isEqualTo("AUDIT_OUTCOME_FAILED");
        } finally { jdbc.execute("ALTER TABLE user_profile.audit_outbox DROP CONSTRAINT fixture_profile_audit"); }
    }

    @Test void kafkaRetryAfterBusinessCommitRecoversOriginalProfileReceipt() throws Exception {
        var id = ua.obs.messaging.ReliableMessages.newId().toString();
        var request = create(id);
        var committed = create(request);
        var permissions = new WorkloadAccessProperties(java.util.Set.of(CALLER), java.util.Set.of(), java.util.Set.of(), java.util.Set.of());
        var adapter = new OnboardingCommandHandler(profiles, permissions, CALLER);
        var command = new ua.obs.messaging.ReliableMessage(id, ua.obs.messaging.ReliableMessages.newId().toString(), id, "onboarding",
                "profile", "PROFILE_CREATE", "COMMAND", "");
        var recovered = adapter.handle(command, request.toByteArray());
        assertThat(recovered.outcome()).isEqualTo("SUCCESS");
        assertThat(ua.obs.userprofile.api.v1.UserProfile.parseFrom(recovered.body())).isEqualTo(ProfileMessages.toMessage(committed));
        assertThat(adapter.handle(command, request.toByteArray()).body()).isEqualTo(recovered.body());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.users", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.mutation_requests", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_records", Long.class)).isEqualTo(1);
    }
    @Test void administrativeReaderListsBoundedSummariesAndSearchesLiteralSubstrings() throws Exception {
        create(create("first"));
        create(create("second").toBuilder().setUserId("01900000-0000-7000-8000-000000000002")
                .setPersonal(PersonalData.newBuilder().setFirstName("Іван").setLastName("Петренко").setEmail("admin_test@example.test")).build());
        var channel = channel(tls.authorized);
        try {
            var client = client(channel);
            var request = ListUsersRequest.newBuilder().setPageSize(1).build();
            var first = client.listUsers(request);
            assertThat(first.getUsersCount()).isEqualTo(1);
            assertThat(first.getNextPageToken()).isNotBlank();
            var next = client.listUsers(request.toBuilder().setPageToken(first.getNextPageToken()).build());
            assertThat(next.getUsersCount()).isEqualTo(1);
            assertThat(next.getNextPageToken()).isEmpty();
            assertThat(next.getUsers(0).getUserId()).isNotEqualTo(first.getUsers(0).getUserId());
            assertThat(client.listUsers(ListUsersRequest.newBuilder().setSearch("admin_test").build()).getUsersCount()).isEqualTo(1);
            assertThat(client.listUsers(ListUsersRequest.newBuilder().setSearch("%_").build()).getUsersCount()).isZero();
            failure(() -> client.listUsers(request.toBuilder().setSearch("other").setPageToken(first.getNextPageToken()).build()), Status.Code.INVALID_ARGUMENT);
            failure(() -> client.listUsers(request.toBuilder().setPageSize(101).build()), Status.Code.INVALID_ARGUMENT);
            failure(() -> client.listUsers(request.toBuilder().setPageToken("forged").build()), Status.Code.INVALID_ARGUMENT);
            assertThat(UserSummary.getDescriptor().findFieldByName("tin")).isNull();
            assertThat(UserSummary.getDescriptor().findFieldByName("passport_num")).isNull();
        } finally { close(channel); }
        var denied = channel(tls.denied);
        try { failure(() -> client(denied).listUsers(ListUsersRequest.getDefaultInstance()), Status.Code.PERMISSION_DENIED); }
        finally { close(denied); }
    }
    @Test void contactChangesReachAntiFraudWithTheNewPhoneAndOtherEditsDoNot() throws Exception {
        var channel = channel(tls.authorized);
        try {
            var client = client(channel);
            client.createUser(create("create-1"));
            client.updateUser(UpdateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey("name").setExpectedVersion(1)
                    .setPersonal(PersonalData.newBuilder().setFirstName("Євгенія")).setUpdateMask(FieldMask.newBuilder().addPaths("first_name")).build());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.risk_event_outbox", Integer.class)).isZero();
            var phone = UpdateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey("phone").setExpectedVersion(2)
                    .setPersonal(PersonalData.newBuilder().setPhoneNum("+380671234567")).setUpdateMask(FieldMask.newBuilder().addPaths("phone_num")).build();
            client.updateUser(phone);
            client.updateUser(phone);
            client.updateUser(UpdateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey("email").setExpectedVersion(3)
                    .setPersonal(PersonalData.newBuilder().setEmail("new@example.com")).setUpdateMask(FieldMask.newBuilder().addPaths("email")).build());

            var sent = org.mockito.ArgumentCaptor.forClass(ua.obs.antifraud.api.v1.RecordSecurityEventRequest.class);
            when(securityEvents.recordSecurityEvent(sent.capture())).thenReturn(ua.obs.antifraud.api.v1.RecordSecurityEventResponse.getDefaultInstance());
            assertThat(riskEventDispatcher.dispatchDue()).isEqualTo(2);
            assertThat(sent.getAllValues()).extracting(request -> request.getType()).containsOnly(
                    ua.obs.antifraud.api.v1.SecurityEventType.SECURITY_EVENT_TYPE_CONTACT_CHANGED);
            assertThat(sent.getAllValues()).extracting(request -> request.getNewPhone()).containsExactlyInAnyOrder("+380671234567", "");
            assertThat(sent.getAllValues()).allSatisfy(request -> {
                assertThat(request.getUserId()).isEqualTo(ID);
                assertThat(java.util.UUID.fromString(request.getEventId()).version()).isEqualTo(7);
            });
            assertThat(riskEventDispatcher.dispatchDue()).isZero();
        } finally { close(channel); }
    }

    @Test void createsReadsAndEditsProfileWithSettingsAndTransliteration() throws Exception {
        var channel = channel(tls.authorized);
        try {
            var client = client(channel);
            var request = create("create-1");
            var first = client.createUser(request);
            assertThat(first.getFirstNameLatin()).isEqualTo("Yuliia");
            assertThat(first.getLastNameLatin()).isEqualTo("Zghoranska-Yizhakevych");
            assertThat(first.getSettings().getLanguage()).isEqualTo("uk");
            assertThat(first.getSettings().getTheme()).isEqualTo("SYSTEM");
            assertThat(client.createUser(request)).isEqualTo(first);
            assertThat(client.getUser(GetUserRequest.newBuilder().setUserId(ID).build())).isEqualTo(first);
            var edit = UpdateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey("edit-1").setExpectedVersion(1)
                    .setPersonal(PersonalData.newBuilder().setFirstName("Євгенія"))
                    .setUpdateMask(FieldMask.newBuilder().addPaths("first_name")).build();
            var updated = client.updateUser(edit);
            assertThat(updated.getVersion()).isEqualTo(2);
            assertThat(updated.getFirstNameLatin()).isEqualTo("Yevheniia");
            assertThat(updated.getPersonal().getLastName()).isEqualTo(first.getPersonal().getLastName());
            assertThat(client.updateUser(edit)).isEqualTo(updated);
            var settings = client.updateSettings(UpdateSettingsRequest.newBuilder().setUserId(ID)
                    .setIdempotencyKey("settings-1").setExpectedVersion(2)
                    .setSettings(UserSettings.newBuilder().setLanguage("en").setTheme("DARK"))
                    .setUpdateMask(FieldMask.newBuilder().addPaths("language").addPaths("theme")).build());
            assertThat(settings.getSettings().getLanguage()).isEqualTo("en");
            assertThat(settings.getSettings().getTheme()).isEqualTo("DARK");
            assertThat(settings.getSettings().getTimeZone()).isEqualTo("Europe/Kyiv");
            assertThat(settings.getFirstNameLatin()).isEqualTo("Yevheniia");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_records", Long.class)).isEqualTo(3);
            verify(identities, atLeastOnce()).requireProvisionable(UserId.parse(ID));
        } finally { close(channel); }
    }
    @Test void rejectsConflictsAndInvalidPatchesWithoutMutation() throws Exception {
        var channel = channel(tls.authorized);
        try {
            var client = client(channel);
            client.createUser(create("one"));
            failure(() -> client.createUser(create("one").toBuilder().setPersonal(PersonalData.newBuilder()
                    .setFirstName("Іван").setLastName("Іванов")).build()), Status.Code.FAILED_PRECONDITION);
            failure(() -> client.createUser(create("two")), Status.Code.ALREADY_EXISTS);
            var update = UpdateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey("bad")
                    .setExpectedVersion(1).setPersonal(PersonalData.newBuilder().setFirstName("Іван"));
            failure(() -> client.updateUser(update.build()), Status.Code.INVALID_ARGUMENT);
            failure(() -> client.updateUser(update.setUpdateMask(FieldMask.newBuilder().addPaths("first_name_latin")).build()), Status.Code.INVALID_ARGUMENT);
            failure(() -> client.updateUser(update.setUpdateMask(FieldMask.newBuilder().addPaths("first_name"))
                    .setExpectedVersion(2).build()), Status.Code.ABORTED);
            failure(() -> client.updateSettings(UpdateSettingsRequest.newBuilder().setUserId(ID).setIdempotencyKey("settings")
                    .setExpectedVersion(1).setSettings(UserSettings.newBuilder().setTableSettingsJson("[]"))
                    .setUpdateMask(FieldMask.newBuilder().addPaths("table_settings_json")).build()), Status.Code.INVALID_ARGUMENT);
            assertThat(profile(ID).version()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_records", Long.class)).isEqualTo(1);
        } finally { close(channel); }
    }
    @Test void deniesUnlistedAndMissingWorkloads() throws Exception {
        var denied = channel(tls.denied);
        var plaintext = NettyChannelBuilder.forAddress("localhost", server.getPort()).usePlaintext().build();
        try {
            failure(() -> client(denied).getUser(GetUserRequest.newBuilder().setUserId(ID).build()), Status.Code.PERMISSION_DENIED);
            assertThatThrownBy(() -> client(plaintext).getUser(GetUserRequest.newBuilder().setUserId(ID).build()))
                    .isInstanceOf(StatusRuntimeException.class);
        } finally { close(denied); close(plaintext); }
        var guard = new WorkloadAuthorizationInterceptor(new WorkloadAccessProperties(null, null, null, null));
        assertThat(guard.isAllowed(CALLER, UserProfileServiceGrpc.SERVICE_NAME + "/CreateUser")).isFalse();
    }
    @Test void authFailurePreventsProfileCreation() throws Exception {
        doThrow(new DependencyUnavailable("AUTH_UNAVAILABLE")).when(identities).requireProvisionable(UserId.parse(ID));
        var channel = channel(tls.authorized);
        try {
            failure(() -> client(channel).createUser(create("one")), Status.Code.UNAVAILABLE);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.users", Long.class)).isZero();
        } finally { close(channel); }
    }
    @Test void concurrentCreateAndEditAreSerialized() throws Exception {
        try (var executor = Executors.newFixedThreadPool(4)) {
            var creates = new ArrayList<Callable<UserProfile>>();
            for (int i = 0; i < 4; i++) creates.add(() -> create(create("same")));
            var results = executor.invokeAll(creates);
            for (var result : results) assertThat(result.get()).isEqualTo(results.getFirst().get());
            var edits = new ArrayList<Callable<Status.Code>>();
            for (int i = 0; i < 4; i++) {
                final String key = "edit-" + i;
                edits.add(() -> {
                    try {
                        profiles.changePersonalData(Caller.workload(CALLER), new IdempotencyKey(key), ProfileMessages.toChange(
                                UpdateUserRequest.newBuilder().setUserId(ID).setExpectedVersion(1)
                                        .setPersonal(PersonalData.newBuilder().setFirstName("Іван"))
                                        .setUpdateMask(FieldMask.newBuilder().addPaths("first_name")).build()));
                        return Status.Code.OK;
                    } catch (RuntimeException e) { return GrpcErrors.translate(e).getStatus().getCode(); }
                });
            }
            var codes = new ArrayList<Status.Code>();
            for (var result : executor.invokeAll(edits)) codes.add(result.get());
            assertThat(codes).containsExactlyInAnyOrder(Status.Code.OK, Status.Code.ABORTED, Status.Code.ABORTED, Status.Code.ABORTED);
            assertThat(profile(ID).version()).isEqualTo(2);
        }
    }
    @Test void waitingSettingsPatchReadsCommittedSettingsAfterAcquiringUserLock() throws Exception {
        create(create("create-before-lock"));
        try (var writer = jdbc.getDataSource().getConnection(); var executor = Executors.newSingleThreadExecutor()) {
            writer.setAutoCommit(false);
            try (var statement = writer.createStatement()) {
                statement.executeUpdate("UPDATE user_profile.users SET version = 2 WHERE user_id = '" + ID + "'");
                statement.executeUpdate("UPDATE user_profile.user_settings SET settings = jsonb_set(settings, '{theme}', '\"DARK\"') WHERE user_id = '" + ID + "'");
            }
            var pending = executor.submit(() -> profiles.changeSettings(Caller.workload(CALLER), new IdempotencyKey("waiting-language-change"),
                    ProfileMessages.toSettingsChange(UpdateSettingsRequest.newBuilder().setUserId(ID).setExpectedVersion(2)
                            .setSettings(UserSettings.newBuilder().setLanguage("en"))
                            .setUpdateMask(FieldMask.newBuilder().addPaths("language")).build())));
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                boolean waiting = false;
                while (System.nanoTime() < deadline) {
                    waiting = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query LIKE '%user_profile.users%'", Long.class) > 0;
                    if (waiting) break;
                    Thread.sleep(20);
                }
                assertThat(waiting).as("second writer reached the row lock before the first committed").isTrue();
                writer.commit();
                var updated = pending.get(5, TimeUnit.SECONDS);
                assertThat(updated.settings().language()).isEqualTo("en");
                assertThat(updated.settings().theme()).isEqualTo("DARK");
                assertThat(updated.version()).isEqualTo(3);
                assertThat(profile(ID).settings().theme()).isEqualTo("DARK");
            } finally { writer.rollback(); }
        }
    }
    static CreateUserRequest create(String key) {
        return CreateUserRequest.newBuilder().setUserId(ID).setIdempotencyKey(key)
                .setPersonal(PersonalData.newBuilder().setFirstName("Юлія").setLastName("Згоранська-Їжакевич")).build();
    }
    UserProfile create(CreateUserRequest request) {
        return profiles.create(Caller.workload(CALLER), ProfileMessages.key(request.getIdempotencyKey()), ProfileMessages.toCreate(request));
    }
    UserProfile profile(String id) {
        return queries.get(UserId.parse(id));
    }
    ManagedChannel channel(TlsTestMaterial.Leaf leaf) throws Exception {
        return NettyChannelBuilder.forAddress("localhost", server.getPort()).sslContext(GrpcSslContexts.forClient()
                .trustManager(tls.caCertificate.toFile()).keyManager(leaf.certificate().toFile(), leaf.key().toFile()).build()).build();
    }
    static UserProfileServiceGrpc.UserProfileServiceBlockingStub client(ManagedChannel channel) {
        return UserProfileServiceGrpc.newBlockingStub(channel).withDeadlineAfter(5, TimeUnit.SECONDS);
    }
    static void close(ManagedChannel channel) throws Exception { channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS); }
    static void failure(Runnable action, Status.Code code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(StatusRuntimeException.class,
                ex -> assertThat(ex.getStatus().getCode()).isEqualTo(code));
    }
}
