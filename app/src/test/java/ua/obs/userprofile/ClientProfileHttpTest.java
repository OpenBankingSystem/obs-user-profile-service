package ua.obs.userprofile;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import com.google.protobuf.util.JsonFormat;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;
import io.netty.handler.ssl.ClientAuth;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import ua.obs.auth.api.v1.AccessContextServiceGrpc;
import ua.obs.auth.api.v1.ResolveAccessContextRequest;
import ua.obs.auth.api.v1.ResolveAccessContextResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ua.obs.userprofile.api.v1.CreateUserRequest;
import ua.obs.userprofile.api.v1.PersonalData;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.IdentityDirectory;
import ua.obs.userprofile.application.ManageProfiles;
import ua.obs.userprofile.application.ProfileQueries;
import ua.obs.userprofile.domain.UserId;
import ua.obs.userprofile.domain.profile.PersonalField;
import ua.obs.userprofile.domain.profile.UserProfile;
import ua.obs.userprofile.domain.profile.UserSettings;
import ua.obs.userprofile.interfaces.grpc.ProfileMessages;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "profile.http.enabled=true")
class ClientProfileHttpTest {
    private static final String ALICE = "01900000-0000-7000-8000-000000000001";
    private static final String BOB = "01900000-0000-7000-8000-000000000002";
    private static final String SESSION = "01900000-0000-7000-8000-000000000011";
    private static final String COMPANY = "01900000-0000-7000-8000-000000000020";
    private static final String PHOTO = "01900000-0000-7000-8000-000000000030";
    private static final String ALICE_TOKEN = "fixture-alice-token";
    private static final String BOB_TOKEN = "fixture-bob-token";
    private static final String WEB = "/api/web/v1/users/me";
    private static final String MOBILE = "/api/mobile/v1/users/me";
    private static final Set<String> PROFILE_FIELDS = Set.of("firstName", "lastName", "middleName",
            "firstNameLatin", "lastNameLatin", "middleNameLatin", "email", "phoneNum", "photoAvailable", "version");
    private static final Set<String> SETTINGS_FIELDS = Set.of("language", "theme", "timeZone", "tableSettings",
            "preferredCurrency", "hasLastCompany", "version");
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
    private static final AuthFixture auth = new AuthFixture();
    private static final TlsTestMaterial tls;
    private static final Server authServer;
    static {
        try {
            tls = new TlsTestMaterial();
            authServer = NettyServerBuilder.forPort(0).sslContext(GrpcSslContexts
                    .forServer(tls.authorized.certificate().toFile(), tls.authorized.key().toFile())
                    .trustManager(tls.caCertificate.toFile()).clientAuth(ClientAuth.REQUIRE).build())
                    .addService(ServerInterceptors.intercept(auth, new PeerCertificateRecorder()))
                    .build().start();
            postgres.start();
        } catch (Exception ex) { throw new ExceptionInInitializerError(ex); }
    }

    @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url", postgres::getJdbcUrl);
        p.add("spring.datasource.username", postgres::getUsername);
        p.add("spring.datasource.password", postgres::getPassword);
        p.add("spring.grpc.server.port", () -> 0);
        p.add("spring.grpc.client.channels.auth.address", () -> "localhost:" + authServer.getPort());
        for (String bundle : List.of("grpc-server", "grpc-client")) {
            p.add("spring.ssl.bundle.pem." + bundle + ".keystore.certificate", () -> tls.authorized.certificate().toString());
            p.add("spring.ssl.bundle.pem." + bundle + ".keystore.private-key", () -> tls.authorized.key().toString());
            p.add("spring.ssl.bundle.pem." + bundle + ".truststore.certificate", () -> tls.caCertificate.toString());
        }
    }

    @LocalServerPort int port;
    @Autowired ManageProfiles profiles;
    @Autowired ProfileQueries queries;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean IdentityDirectory identities;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach void reset() {
        jdbc.execute("TRUNCATE user_profile.users, user_profile.user_settings, user_profile.mutation_requests, "
                + "user_profile.audit_records, user_profile.audit_outbox");
        auth.calls.clear();
        auth.peers.clear();
        auth.failure.set(null);
        auth.responseOverride.set(null);
        provision(CreateUserRequest.newBuilder().setUserId(ALICE).setIdempotencyKey("alice")
                .setPersonal(PersonalData.newBuilder().setFirstName("Юлія").setLastName("Згоранська-Їжакевич")
                        .setMiddleName("Євгенівна").setEmail("alice@example.com").setPhoneNum("+380671234567")
                        .setTin("1234567890").setPassportNum("123456789").setBirthDate("1990-01-01")
                        .setProfilePhotoFileId(PHOTO))
                .setSettings(ProfileMessages.toMessage(UserSettings.DEFAULTS).toBuilder().setLastCompanyId(COMPANY))
                .build());
        provision(CreateUserRequest.newBuilder().setUserId(BOB).setIdempotencyKey("bob")
                .setPersonal(PersonalData.newBuilder().setFirstName("Іван").setLastName("Коваль")
                        .setEmail("bob@example.com").setPhoneNum("+380681234567")).build());
    }

    @AfterAll static void cleanup() throws Exception {
        authServer.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        postgres.stop();
        try (var files = Files.walk(tls.directory)) {
            for (var path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    @Test void healthProbesArePublicAndDoNotResolveUserIdentity() throws Exception {
        for (String probe : List.of("/actuator/health/liveness", "/actuator/health/readiness")) {
            var result = request("GET", probe, null, null, null);
            assertThat(result.statusCode()).isEqualTo(200);
            assertThat(result.body()).isEqualTo("{\"status\":\"UP\"}");
        }
        assertThat(request("GET", "/actuator/env", null, null, null).statusCode()).isEqualTo(401);
        assertThat(auth.calls).isEmpty();
    }

    @Test void readsOnlyTokenOwnersSafeProfileAndSettingsOverMutualTls() throws Exception {
        var aliceResponse = request("GET", WEB, ALICE_TOKEN, null, null);
        assertThat(aliceResponse.statusCode()).isEqualTo(200);
        assertThat(aliceResponse.headers().firstValue("Cache-Control")).contains("no-store");
        var alice = json(aliceResponse);
        assertThat(alice.keySet()).containsExactlyInAnyOrderElementsOf(PROFILE_FIELDS);
        assertThat(alice.get("firstName").getStringValue()).isEqualTo("Юлія");
        assertThat(alice.get("firstNameLatin").getStringValue()).isEqualTo("Yuliia");
        assertThat(alice.get("lastNameLatin").getStringValue()).isEqualTo("Zghoranska-Yizhakevych");
        assertThat(alice.get("photoAvailable").getBoolValue()).isTrue();
        assertThat(aliceResponse.body()).doesNotContain(ALICE, BOB, COMPANY, PHOTO, "1234567890", "123456789", "1990-01-01");

        var bobResponse = request("GET", MOBILE, BOB_TOKEN, null, null);
        assertThat(bobResponse.statusCode()).isEqualTo(200);
        var bob = json(bobResponse);
        assertThat(bob.keySet()).containsExactlyInAnyOrderElementsOf(PROFILE_FIELDS);
        assertThat(bob.get("email").getStringValue()).isEqualTo("bob@example.com");
        assertThat(bob.get("photoAvailable").getBoolValue()).isFalse();

        var settingsResponse = request("GET", WEB + "/settings", ALICE_TOKEN, null, null);
        assertThat(settingsResponse.statusCode()).isEqualTo(200);
        var settings = json(settingsResponse);
        assertThat(settings.keySet()).containsExactlyInAnyOrderElementsOf(SETTINGS_FIELDS);
        assertThat(settings.get("language").getStringValue()).isEqualTo("uk");
        assertThat(settings.get("theme").getStringValue()).isEqualTo("SYSTEM");
        assertThat(settings.get("tableSettings").getKindCase()).isEqualTo(Value.KindCase.STRUCT_VALUE);
        assertThat(settings.get("hasLastCompany").getBoolValue()).isTrue();
        assertThat(settingsResponse.body()).doesNotContain(ALICE, COMPANY, "alice@example.com", "\"tin\"", "\"passport\"");

        assertThat(auth.calls).extracting(ResolveAccessContextRequest::getAccessToken)
                .containsExactly(ALICE_TOKEN, BOB_TOKEN, ALICE_TOKEN);
        assertThat(auth.calls).allSatisfy(call -> assertThat(call.getExpectedAudience()).isEqualTo("obs-client-profiles"));
        assertThat(auth.peers).hasSize(3).containsOnly("CN=authorized");
        assertUnchanged();
    }

    @Test void patchesOwnContactsAndSettingsWithIdempotencyAndVerifiedAuditCaller() throws Exception {
        String contacts = """
                {"expectedVersion":1,"changes":{"email":"alice.updated@example.com","phoneNum":"+380991234567"}}
                """;
        var updated = request("PATCH", WEB + "/contacts", ALICE_TOKEN, "contacts-one", contacts);
        assertThat(updated.statusCode()).isEqualTo(200);
        assertThat(json(updated).keySet()).containsExactlyInAnyOrderElementsOf(PROFILE_FIELDS);
        assertThat(json(updated).get("version").getNumberValue()).isEqualTo(2);
        assertThat(json(updated).get("email").getStringValue()).isEqualTo("alice.updated@example.com");
        String reorderedContacts = """
                {"changes":{"phoneNum":"+380991234567","email":"alice.updated@example.com"},"expectedVersion":1}
                """;
        var replay = request("PATCH", WEB + "/contacts", ALICE_TOKEN, "contacts-one", reorderedContacts);
        assertThat(replay.statusCode()).isEqualTo(200);
        assertThat(replay.body()).isEqualTo(updated.body());

        String preferences = """
                {"expectedVersion":2,"changes":{"language":"en","theme":"DARK","timeZone":"Europe/Kyiv",
                  "tableSettings":{"payments":{"columns":["amount","date"],"pageSize":25,"compact":true,"filter":null}},
                  "preferredCurrency":"UAH"}}
                """;
        var settings = request("PATCH", MOBILE + "/settings", ALICE_TOKEN, "settings-one", preferences);
        assertThat(settings.statusCode()).isEqualTo(200);
        var settingsJson = json(settings);
        assertThat(settingsJson.keySet()).containsExactlyInAnyOrderElementsOf(SETTINGS_FIELDS);
        assertThat(settingsJson.get("version").getNumberValue()).isEqualTo(3);
        assertThat(settingsJson.get("language").getStringValue()).isEqualTo("en");
        assertThat(settingsJson.get("theme").getStringValue()).isEqualTo("DARK");
        assertThat(settingsJson.get("preferredCurrency").getStringValue()).isEqualTo("UAH");
        var table = settingsJson.get("tableSettings").getStructValue().getFieldsOrThrow("payments").getStructValue();
        assertThat(table.getFieldsOrThrow("columns").getListValue().getValuesList()).extracting(Value::getStringValue)
                .containsExactly("amount", "date");
        assertThat(table.getFieldsOrThrow("pageSize").getNumberValue()).isEqualTo(25);
        assertThat(table.getFieldsOrThrow("compact").getBoolValue()).isTrue();
        assertThat(table.getFieldsOrThrow("filter").getKindCase()).isEqualTo(Value.KindCase.NULL_VALUE);
        String reorderedPreferences = """
                {"changes":{"preferredCurrency":"UAH",
                  "tableSettings":{"payments":{"filter":null,"compact":true,"pageSize":25,"columns":["amount","date"]}},
                  "timeZone":"Europe/Kyiv","theme":"DARK","language":"en"},"expectedVersion":2}
                """;
        var settingsReplay = request("PATCH", MOBILE + "/settings", ALICE_TOKEN, "settings-one", reorderedPreferences);
        assertThat(settingsReplay.statusCode()).isEqualTo(200);
        assertThat(settingsReplay.body()).isEqualTo(settings.body());

        assertThat(profile(ALICE).version()).isEqualTo(3);
        assertThat(profile(ALICE).personal().get(PersonalField.TIN)).isEqualTo("1234567890");
        assertThat(profile(BOB).version()).isEqualTo(1);
        assertThat(profile(BOB).personal().email()).isEqualTo("bob@example.com");
        assertThat(jdbc.queryForList("SELECT caller FROM user_profile.audit_records WHERE user_id = ? AND version > 1 ORDER BY version",
                String.class, UUID.fromString(ALICE))).containsExactly("http:client:" + ALICE, "http:client:" + ALICE);
        assertThat(auditCount()).isEqualTo(4);
    }

    @Test void rejectsUntrustedIdsUnknownFieldsAndInvalidPatchShapesWithoutMutation() throws Exception {
        List<String> invalidContacts = List.of(
                "{\"expectedVersion\":1,\"actorId\":\"" + BOB + "\",\"changes\":{\"email\":\"other@example.com\"}}",
                "{\"expectedVersion\":1,\"userId\":\"" + BOB + "\",\"changes\":{\"email\":\"other@example.com\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"userId\":\"" + BOB + "\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"firstName\":\"Інше\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"profilePhotoFileId\":\"" + PHOTO + "\"}}",
                "{\"expectedVersion\":1,\"changes\":{}}",
                "{\"changes\":{\"email\":\"other@example.com\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"email\":null}}",
                "{\"expectedVersion\":1,\"changes\":{\"phoneNum\":\"0671234567\"}}",
                "{\"expectedVersion\":1,\"updateMask\":[\"email\"],\"changes\":{\"email\":\"other@example.com\"}}");
        int key = 0;
        for (String body : invalidContacts) {
            var response = request("PATCH", WEB + "/contacts", ALICE_TOKEN, "invalid-contacts-" + key++, body);
            assertThat(response.statusCode()).as("contacts body %s", body).isEqualTo(400);
        }
        List<String> invalidSettings = List.of(
                "{\"expectedVersion\":1,\"changes\":{\"lastCompanyId\":\"" + COMPANY + "\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"tableSettings\":[]}}",
                "{\"expectedVersion\":1,\"changes\":{\"theme\":\"UNKNOWN\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"language\":false}}",
                "{\"expectedVersion\":1,\"changes\":{\"timeZone\":\"unknown/time-zone\"}}",
                "{\"expectedVersion\":1,\"changes\":{\"preferredCurrency\":\"INVALID\"}}");
        for (String body : invalidSettings) {
            var response = request("PATCH", MOBILE + "/settings", ALICE_TOKEN, "invalid-settings-" + key++, body);
            assertThat(response.statusCode()).as("settings body %s", body).isEqualTo(400);
        }
        assertUnchanged();
    }

    @Test void rejectsMissingMalformedAndDuplicateBearerHeaders() throws Exception {
        var missing = http.send(builder("GET", WEB, null).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(missing.statusCode()).isEqualTo(401);
        assertThat(missing.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        for (String value : List.of("Basic " + ALICE_TOKEN, "Bearer", "Bearer ", "Bearer token with spaces")) {
            var response = http.send(builder("GET", WEB, null).header("Authorization", value).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("Authorization %s", value).isEqualTo(401);
        }
        var duplicate = http.send(builder("GET", WEB, null).header("Authorization", "Bearer " + ALICE_TOKEN)
                .header("Authorization", "Bearer " + BOB_TOKEN).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(duplicate.statusCode()).isEqualTo(401);
        assertThat(auth.calls).isEmpty();
        var unknown = request("GET", WEB, "unknown-token", null, null);
        assertThat(unknown.statusCode()).isEqualTo(401);
        assertThat(auth.calls).hasSize(1);
        assertUnchanged();
    }

    @Test void rejectedMutationBeforeControllerIsAuditedAndPlainReadsAreNot() throws Exception {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_outbox WHERE payload::jsonb->>'outcome'='AUDIT_OUTCOME_DENIED'", Integer.class)).isZero();
        assertThat(request("GET", WEB, "unknown-token", null, null).statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_outbox WHERE payload::jsonb->>'outcome'='AUDIT_OUTCOME_DENIED'", Integer.class)).isZero();
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, null,
                "{\"expectedVersion\":1,\"changes\":{\"email\":\"new@example.com\"}}").statusCode()).isEqualTo(400);
        String payload = jdbc.queryForObject("SELECT payload FROM user_profile.audit_outbox WHERE payload::jsonb->>'outcome'='AUDIT_OUTCOME_DENIED'", String.class);
        assertThat(payload).contains("USER_PROFILE_UPDATED", ALICE, "HTTP_400", "AUDIT_ACTOR_TYPE_CUSTOMER_USER").doesNotContain(ALICE_TOKEN, "new@example.com");
        assertUnchanged();
    }

    @Test void requiresSingleIdempotencyKeyAndRejectsStaleVersionAndConflictingReplay() throws Exception {
        String body = "{\"expectedVersion\":1,\"changes\":{\"email\":\"new@example.com\"}}";
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, null, body).statusCode()).isEqualTo(400);
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, " ", body).statusCode()).isEqualTo(400);
        var duplicate = http.send(builder("PATCH", WEB + "/contacts", body)
                .header("Authorization", "Bearer " + ALICE_TOKEN)
                .header("Idempotency-Key", "first").header("Idempotency-Key", "second").build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(duplicate.statusCode()).isEqualTo(400);
        assertUnchanged();
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, "valid", body).statusCode()).isEqualTo(200);
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, "stale", body).statusCode()).isEqualTo(409);
        String conflict = "{\"expectedVersion\":1,\"changes\":{\"email\":\"different@example.com\"}}";
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, "valid", conflict).statusCode()).isEqualTo(409);
        assertThat(profile(ALICE).version()).isEqualTo(2);
        assertThat(profile(ALICE).personal().email()).isEqualTo("new@example.com");
        assertThat(profile(BOB).version()).isEqualTo(1);
        assertThat(auditCount()).isEqualTo(3);
    }

    @Test void authUnauthenticatedAndUnavailableFailClosedBeforeMutation() throws Exception {
        String body = "{\"expectedVersion\":1,\"changes\":{\"email\":\"changed@example.com\"}}";
        auth.failure.set(Status.UNAUTHENTICATED);
        assertThat(request("PATCH", WEB + "/contacts", ALICE_TOKEN, "denied", body).statusCode()).isEqualTo(401);
        auth.failure.set(Status.UNAVAILABLE);
        assertThat(request("PATCH", MOBILE + "/contacts", ALICE_TOKEN, "unavailable", body).statusCode()).isEqualTo(503);
        assertThat(auth.calls).hasSize(2);
        assertUnchanged();
    }

    @Test void rejectsOversizedPatchBeforeWritingData() throws Exception {
        String oversized = "{\"expectedVersion\":1,\"changes\":{\"email\":\"" + "x".repeat(65536) + "@example.com\"}}";
        var response = request("PATCH", WEB + "/contacts", ALICE_TOKEN, "too-large", oversized);
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(auth.calls).hasSize(1);
        assertUnchanged();
    }

    @Test void rejectsMalformedStaleAndCorporateAuthResponsesBeforeMutation() throws Exception {
        var valid = AuthFixture.context(ALICE);
        List<ResolveAccessContextResponse> invalid = List.of(
                valid.toBuilder().setUserId("not-a-uuid").build(),
                valid.toBuilder().setSessionId("").build(),
                valid.toBuilder().setProfileId(COMPANY).setLegalEntityId(COMPANY).build(),
                valid.toBuilder().setAssurancePolicy("").build(),
                valid.toBuilder().clearEvaluatedAt().build(),
                valid.toBuilder().setEvaluatedAt(timestamp(Instant.now().minusSeconds(120))).build(),
                valid.toBuilder().setEvaluatedAt(timestamp(Instant.now().plusSeconds(120))).build());
        String body = "{\"expectedVersion\":1,\"changes\":{\"theme\":\"DARK\"}}";
        int key = 0;
        for (var response : invalid) {
            auth.responseOverride.set(response);
            assertThat(request("PATCH", MOBILE + "/settings", ALICE_TOKEN, "invalid-context-" + key++, body).statusCode())
                    .isEqualTo(503);
        }
        assertUnchanged();
    }

    private void provision(CreateUserRequest request) {
        profiles.create(Caller.workload("spiffe://obs.test/provisioning"), ProfileMessages.key(request.getIdempotencyKey()),
                ProfileMessages.toCreate(request));
    }
    private UserProfile profile(String id) { return queries.get(UserId.parse(id)); }
    private static com.google.protobuf.Timestamp timestamp(Instant instant) {
        return com.google.protobuf.Timestamp.newBuilder().setSeconds(instant.getEpochSecond()).setNanos(instant.getNano()).build();
    }
    private HttpResponse<String> request(String method, String path, String token, String key, String body) throws Exception {
        var builder = builder(method, path, body);
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (key != null) builder.header("Idempotency-Key", key);
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpRequest.Builder builder(String method, String path, String body) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(10))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) builder.header("Content-Type", "application/json");
        return builder;
    }
    private static Map<String, Value> json(HttpResponse<String> response) throws Exception {
        var tree = Struct.newBuilder();
        JsonFormat.parser().merge(response.body(), tree);
        return tree.getFieldsMap();
    }
    private long auditCount() { return jdbc.queryForObject("SELECT count(*) FROM user_profile.audit_records", Long.class); }
    private void assertUnchanged() {
        assertThat(profile(ALICE).version()).isEqualTo(1);
        assertThat(profile(ALICE).personal().email()).isEqualTo("alice@example.com");
        assertThat(profile(ALICE).settings().theme()).isEqualTo("SYSTEM");
        assertThat(profile(BOB).version()).isEqualTo(1);
        assertThat(profile(BOB).personal().email()).isEqualTo("bob@example.com");
        assertThat(auditCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profile.mutation_requests", Long.class)).isEqualTo(2);
    }

    private static final class PeerCertificateRecorder implements ServerInterceptor {
        @Override public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call,
                Metadata headers, ServerCallHandler<ReqT, RespT> next) {
            try {
                var session = call.getAttributes().get(Grpc.TRANSPORT_ATTR_SSL_SESSION);
                auth.peers.add(session == null ? "NO_TLS"
                        : ((X509Certificate) session.getPeerCertificates()[0]).getSubjectX500Principal().getName());
            } catch (Exception ex) { auth.peers.add("NO_VERIFIED_CLIENT_CERTIFICATE"); }
            return next.startCall(call, headers);
        }
    }
    private static final class AuthFixture extends AccessContextServiceGrpc.AccessContextServiceImplBase {
        final ConcurrentLinkedQueue<ResolveAccessContextRequest> calls = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<String> peers = new ConcurrentLinkedQueue<>();
        final AtomicReference<Status> failure = new AtomicReference<>();
        final AtomicReference<ResolveAccessContextResponse> responseOverride = new AtomicReference<>();
        @Override public void resolveAccessContext(ResolveAccessContextRequest request,
                StreamObserver<ResolveAccessContextResponse> observer) {
            calls.add(request);
            if (failure.get() != null) { observer.onError(failure.get().asRuntimeException()); return; }
            if (!request.getExpectedAudience().equals("obs-client-profiles")) {
                observer.onError(Status.PERMISSION_DENIED.asRuntimeException()); return;
            }
            var response = responseOverride.get();
            if (response == null) {
                response = switch (request.getAccessToken()) {
                    case ALICE_TOKEN -> context(ALICE);
                    case BOB_TOKEN -> context(BOB);
                    default -> null;
                };
            }
            if (response == null) { observer.onError(Status.UNAUTHENTICATED.asRuntimeException()); return; }
            observer.onNext(response); observer.onCompleted();
        }
        static ResolveAccessContextResponse context(String userId) {
            return ResolveAccessContextResponse.newBuilder().setUserId(userId).setSessionId(SESSION)
                    .setAssurancePolicy("base").setEvaluatedAt(timestamp(Instant.now())).build();
        }
    }
}
