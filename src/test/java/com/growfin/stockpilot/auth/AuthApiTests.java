package com.growfin.stockpilot.auth;

import com.growfin.stockpilot.alert.AlertNotifier;
import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.job.MovementWorker;
import com.growfin.stockpilot.user.AppUserRepository;
import com.growfin.stockpilot.user.BootstrapAdmin;
import com.growfin.stockpilot.user.CreateUserRequest;
import com.growfin.stockpilot.user.UpdateUserRequest;
import com.growfin.stockpilot.user.UserRole;
import com.growfin.stockpilot.user.UserService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("dev")
@TestPropertySource("classpath:application-test.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AuthApiTests {

    private static final String ADMIN = "admin@example.test";
    private static final String STAFF = "staff@example.test";
    private static final String MANAGER = "manager@example.test";
    private static final String BOOTSTRAP_PASSWORD = UUID.randomUUID().toString();
    private static final String EMPLOYEE_PASSWORD = UUID.randomUUID().toString();
    private static final byte[] TEST_KEY = randomKey();
    private static final String ITEMS = "/api/items";
    private static final String USERS = "/api/users";
    private static final String MOVEMENTS = "/api/movements";
    private static final String ALERTS = "/api/alerts";

    @DynamicPropertySource
    static void enableBootstrapInThisTest(DynamicPropertyRegistry properties) {
        properties.add("stockpilot.admin.enabled", () -> "true");
        properties.add("stockpilot.admin.name", () -> "Initial Admin");
        properties.add("stockpilot.admin.email", () -> ADMIN);
        properties.add("stockpilot.admin.password", () -> BOOTSTRAP_PASSWORD);
        properties.add("stockpilot.jwt.secret", () -> Base64.getEncoder().encodeToString(TEST_KEY));
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private AppUserRepository accounts;
    @Autowired private UserService users;
    @Autowired private ItemRepository items;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwords;
    @Autowired private JwtDecoder decoder;
    @Autowired private JwtSettings jwtSettings;
    @Autowired private SecretKey jwtSigningKey;
    @Autowired private BootstrapAdmin bootstrap;
    @Autowired private MovementWorker worker;
    @MockitoBean private AlertNotifier notifier;

    @BeforeEach
    void prepareAccountsAndInventory() {
        jdbc.update("delete from background_jobs");
        jdbc.update("delete from low_stock_alerts");
        jdbc.update("delete from stock_movements");
        jdbc.update("delete from items");
        jdbc.update("delete from app_users where email <> ?", ADMIN);
        users.create(new CreateUserRequest("Staff", STAFF, EMPLOYEE_PASSWORD, UserRole.STAFF));
        users.create(new CreateUserRequest("Manager", MANAGER, EMPLOYEE_PASSWORD, UserRole.MANAGER));
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void loginReturnsExpectedSignedClaimsWithoutAnExistingToken(UserRole role) throws Exception {
        String email = switch (role) {
            case ADMIN -> ADMIN;
            case STAFF -> STAFF;
            case MANAGER -> MANAGER;
        };
        String password = role == UserRole.ADMIN ? BOOTSTRAP_PASSWORD : EMPLOYEE_PASSWORD;
        var result = login(" " + email.toUpperCase(java.util.Locale.ROOT) + " ", password)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.role").value(role.name()))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andReturn();
        String token = json.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();

        var jwt = decoder.decode(token);
        assertThat(jwt.getSubject()).isEqualTo(id(email).toString());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(jwtSettings.issuer());
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(jwt.getIssuedAt()).isBeforeOrEqualTo(Instant.now());
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(3600));
        assertThat(jwt.getClaimAsString("role")).isEqualTo(role.name());
        assertThat(jwt.getClaims()).doesNotContainKeys("email", "password", "passwordHash");
    }

    @Test
    void wrongPasswordUnknownEmailAndDisabledLoginHaveTheSameResponse() throws Exception {
        String wrong = assertInvalidLogin(STAFF, "wrong");
        assertThat(assertInvalidLogin("missing@example.test", EMPLOYEE_PASSWORD)).isEqualTo(wrong);
        String adminToken = token(ADMIN, BOOTSTRAP_PASSWORD);
        update(adminToken, id(STAFF), STAFF, UserRole.STAFF, false).andExpect(status().isOk());
        assertThat(assertInvalidLogin(STAFF, EMPLOYEE_PASSWORD)).isEqualTo(wrong);
    }

    @Test
    void rejectsInvalidLoginInput() throws Exception {
        login("invalid", " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors.password").isNotEmpty());
        login(STAFF, "é".repeat(40)).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsMissingMalformedExpiredWrongIssuerAlgorithmAndSignatureTokens() throws Exception {
        for (String url : new String[]{ITEMS, MOVEMENTS, ALERTS, USERS}) {
            mvc.perform(get(url)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
        String subject = id(STAFF).toString();
        Instant now = Instant.now();
        var normal = claims(subject, jwtSettings.issuer(), now.minusSeconds(1)).expiresAt(now.plusSeconds(120)).build();
        var expired = claims(subject, jwtSettings.issuer(), now.minusSeconds(120)).expiresAt(now.minusSeconds(1)).build();
        var wrongIssuer = claims(subject, "https://other.example.test", now.minusSeconds(1)).expiresAt(now.plusSeconds(120)).build();
        var missingExpiry = claims(subject, jwtSettings.issuer(), now.minusSeconds(1)).build();
        for (String token : new String[]{
                "not.a.jwt",
                signed(expired, jwtSigningKey, MacAlgorithm.HS256),
                signed(wrongIssuer, jwtSigningKey, MacAlgorithm.HS256),
                signed(missingExpiry, jwtSigningKey, MacAlgorithm.HS256),
                signed(normal, new SecretKeySpec(randomKey(), "HmacSHA256"), MacAlgorithm.HS256),
                signed(normal, new SecretKeySpec(TEST_KEY, "HmacSHA512"), MacAlgorithm.HS512)
        }) {
            mvc.perform(bearer(get(ITEMS), token)).andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void appliesRolePermissionsToInventoryAlertsAndUserManagement() throws Exception {
        String admin = token(ADMIN, BOOTSTRAP_PASSWORD);
        String staff = token(STAFF, EMPLOYEE_PASSWORD);
        String manager = token(MANAGER, EMPLOYEE_PASSWORD);
        String item = """
                {"sku":"AUTH-01","name":"Item","unit":"each","reorderLevel":0,"reorderQty":5}
                """;

        mvc.perform(bearer(get(ITEMS), staff)).andExpect(status().isOk());
        mvc.perform(bearer(get(ITEMS), manager)).andExpect(status().isOk());
        mvc.perform(bearer(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(item), staff))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(bearer(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(item), manager))
                .andExpect(status().isForbidden());
        mvc.perform(bearer(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(item), admin))
                .andExpect(status().isCreated());

        mvc.perform(bearer(get(ALERTS), staff)).andExpect(status().isForbidden());
        mvc.perform(bearer(get(ALERTS), manager)).andExpect(status().isOk());
        mvc.perform(bearer(get(ALERTS), admin)).andExpect(status().isOk());

        mvc.perform(bearer(get(USERS), staff)).andExpect(status().isForbidden());
        mvc.perform(bearer(get(USERS), manager)).andExpect(status().isForbidden());
        mvc.perform(bearer(get(USERS).param("size", "1"), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.page.totalElements").value(3));
    }

    @Test
    void permitsNormalMovementsAndReservesAdjustmentsForManagers() throws Exception {
        String admin = token(ADMIN, BOOTSTRAP_PASSWORD);
        String staff = token(STAFF, EMPLOYEE_PASSWORD);
        String manager = token(MANAGER, EMPLOYEE_PASSWORD);
        Long item = items.saveAndFlush(new Item("AUTH-02", "Item", "each", 0L, 5L)).getId();

        movement(staff, item, "IN").andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdBy").value(id(STAFF).toString()));
        movement(staff, item, "OUT").andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdBy").value(id(STAFF).toString()));
        movement(admin, item, "IN").andExpect(status().isCreated());
        movement(manager, item, "OUT").andExpect(status().isCreated());
        movement(staff, item, "ADJUSTMENT").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        movement(admin, item, "ADJUSTMENT").andExpect(status().isForbidden());
        movement(manager, item, "ADJUSTMENT").andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdBy").value(id(MANAGER).toString()));
        assertThat(jdbc.queryForObject("select count(*) from stock_movements", Long.class)).isEqualTo(5L);
    }

    @Test
    void workerProcessesAuthenticatedSubmissionAndEmailWithoutHttpAuthentication() throws Exception {
        Long item = items.saveAndFlush(new Item("AUTH-03", "Item", "each", 10L, 30L)).getId();
        String staff = token(STAFF, EMPLOYEE_PASSWORD);
        String manager = token(MANAGER, EMPLOYEE_PASSWORD);
        var location = movement(staff, item, "IN").andExpect(status().isCreated()).andReturn()
                .getResponse().getHeader(HttpHeaders.LOCATION);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        worker.runCycle();

        mvc.perform(bearer(get(location), staff)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.createdBy").value(id(STAFF).toString()));
        mvc.perform(bearer(get(ALERTS).param("itemId", item.toString()), manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("SENT"))
                .andExpect(jsonPath("$.content[0].onHand").value(2));
        verify(notifier).send(any());
    }

    @Test
    void adminCreatesAccountsWithBcryptAndCanonicalEmailAndReadsProfiles() throws Exception {
        String admin = token(ADMIN, BOOTSTRAP_PASSWORD);
        String staff = token(STAFF, EMPLOYEE_PASSWORD);
        account(staff, "new@example.test", UserRole.ADMIN).andExpect(status().isForbidden());
        var created = account(admin, "  New@Example.test  ", UserRole.MANAGER).andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("new@example.test"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist()).andReturn();
        assertThat(created.getResponse().getHeader(HttpHeaders.LOCATION)).contains("/api/users/");
        var user = accounts.findByEmail("new@example.test").orElseThrow();
        assertThat(user.getPasswordHash()).startsWith("$2").isNotEqualTo(EMPLOYEE_PASSWORD);
        assertThat(passwords.matches(EMPLOYEE_PASSWORD, user.getPasswordHash())).isTrue();
        mvc.perform(bearer(get("/api/users/{id}", user.getId()), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MANAGER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        account(admin, "NEW@EXAMPLE.TEST", UserRole.STAFF).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_EMAIL"));
        account(admin, "second-admin@example.test", UserRole.ADMIN).andExpect(status().isCreated());
        mvc.perform(bearer(get("/api/users/{id}", Long.MAX_VALUE), admin)).andExpect(status().isNotFound());
    }

    @Test
    void roleChangesAndDisablingRejectPreviouslyIssuedTokens() throws Exception {
        String admin = token(ADMIN, BOOTSTRAP_PASSWORD);
        String oldStaff = token(STAFF, EMPLOYEE_PASSWORD);
        Long staffId = id(STAFF);
        update(admin, staffId, STAFF, UserRole.MANAGER, true).andExpect(status().isOk());
        mvc.perform(bearer(get(ITEMS), oldStaff)).andExpect(status().isUnauthorized());

        String updated = token(STAFF, EMPLOYEE_PASSWORD);
        assertThat(decoder.decode(updated).getSubject()).isEqualTo(staffId.toString());
        mvc.perform(bearer(get(ALERTS), updated)).andExpect(status().isOk());
        update(admin, staffId, STAFF, UserRole.MANAGER, false).andExpect(status().isOk());
        mvc.perform(bearer(get(ITEMS), updated)).andExpect(status().isUnauthorized());
    }

    @Test
    void bootstrapIsIdempotentAndLastEnabledAdminCannotBeDisabledOrDemoted() throws Exception {
        var first = accounts.findByEmail(ADMIN).orElseThrow();
        String hash = first.getPasswordHash();
        bootstrap.run(new DefaultApplicationArguments());
        assertThat(accounts.countByRoleAndEnabledTrue(UserRole.ADMIN)).isEqualTo(1);
        assertThat(accounts.findByEmail(ADMIN).orElseThrow().getPasswordHash()).isEqualTo(hash);
        String admin = token(ADMIN, BOOTSTRAP_PASSWORD);
        update(admin, first.getId(), ADMIN, UserRole.ADMIN, false).andExpect(status().isBadRequest());
        update(admin, first.getId(), ADMIN, UserRole.STAFF, true).andExpect(status().isBadRequest());
    }

    @Test
    void concurrentAdminDemotionsLeaveOneEnabledAdmin() throws Exception {
        Long bootId = id(ADMIN);
        Long other = users.create(new CreateUserRequest("Second admin", "other@example.test",
                EMPLOYEE_PASSWORD, UserRole.ADMIN)).id();
        var gate = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> { gate.await(5, TimeUnit.SECONDS); return tryDemote(bootId, ADMIN); });
            var b = executor.submit(() -> { gate.await(5, TimeUnit.SECONDS); return tryDemote(other, "other@example.test"); });
            assertThat(new boolean[]{a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(true, false);
            assertThat(accounts.countByRoleAndEnabledTrue(UserRole.ADMIN)).isEqualTo(1);
        } finally {
            jdbc.update("update app_users set role = 'ADMIN', enabled = true where id = ?", bootId);
        }
    }

    @Test
    void corsAllowsConfiguredOriginToSendBearerAndIdempotencyHeaders() throws Exception {
        mvc.perform(options(MOVEMENTS).header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));
        mvc.perform(options(MOVEMENTS).header(HttpHeaders.ORIGIN, "https://untrusted.example.test")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden());
    }

    private boolean tryDemote(Long id, String email) {
        try {
            users.update(id, new UpdateUserRequest("Demoted", email, UserRole.STAFF, true));
            return true;
        } catch (com.growfin.stockpilot.error.InvalidUserRequestException failure) {
            return false;
        }
    }

    private ResultActions account(String token, String email, UserRole role) throws Exception {
        return mvc.perform(bearer(post(USERS).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "New employee", "email", email,
                        "password", EMPLOYEE_PASSWORD, "role", role.name()))), token));
    }

    private ResultActions update(String token, Long id, String email, UserRole role, boolean enabled) throws Exception {
        return mvc.perform(bearer(put("/api/users/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new UpdateUserRequest("Employee", email, role, enabled))), token));
    }

    private ResultActions movement(String token, Long item, String type) throws Exception {
        var fields = new java.util.HashMap<String, Object>(
                Map.of("itemId", item, "type", type, "quantity", 2, "createdBy", "spoofed"));
        if (type.equals("ADJUSTMENT")) {
            fields.put("direction", "INCREASE");
            fields.put("reason", "Physical count");
        }
        return mvc.perform(bearer(post(MOVEMENTS).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString()).content(json.writeValueAsString(fields)), token));
    }

    private String assertInvalidLogin(String email, String password) throws Exception {
        return login(email, password).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.accessToken").doesNotExist()).andReturn().getResponse().getContentAsString();
    }

    private String token(String email, String password) throws Exception {
        var result = login(email, password).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asString();
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private Long id(String email) {
        return accounts.findByEmail(email).orElseThrow().getId();
    }

    private MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request, String token) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private JwtClaimsSet.Builder claims(String subject, String issuer, Instant issued) {
        return JwtClaimsSet.builder().subject(subject).issuer(issuer).issuedAt(issued).claim("role", "STAFF");
    }

    private String signed(JwtClaimsSet claims, SecretKey key, MacAlgorithm algorithm) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(algorithm).build(), claims)).getTokenValue();
    }

    private static byte[] randomKey() {
        byte[] key = new byte[64];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
