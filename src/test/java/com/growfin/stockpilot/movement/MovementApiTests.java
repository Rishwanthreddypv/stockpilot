package com.growfin.stockpilot.movement;

import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "123", roles = "MANAGER")
@ActiveProfiles("dev")
@TestPropertySource("classpath:application-test.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MovementApiTests {

    private static final String MOVEMENTS = "/api/movements";
    private static final String KEY_HEADER = "Idempotency-Key";

    @Autowired
    private MockMvc mvc;

    @MockitoSpyBean
    private ItemRepository itemRepository;

    @Autowired
    private StockMovementRepository movementRepository;

    @Autowired
    private BackgroundJobRepository jobRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private Long itemId;

    @BeforeEach
    void prepareInventory() {
        jobRepository.deleteAllInBatch();
        jdbc.update("delete from low_stock_alerts");
        movementRepository.deleteAllInBatch();
        itemRepository.deleteAllInBatch();
        itemId = saveItem("LAP-01");
        jdbc.update("update items set on_hand = 7 where id = ?", itemId);
    }

    @ParameterizedTest
    @CsvSource({"IN,", "OUT,", "ADJUSTMENT,INCREASE", "ADJUSTMENT,DECREASE"})
    void acceptsEachMovementTypeAndQueuesOneJobWithoutChangingStock(String type, String direction) throws Exception {
        String details = direction == null ? "" : ",\"direction\":\"" + direction + "\",\"reason\":\"Physical count\"";
        MvcResult result = mvc.perform(submit("create-" + type, body(itemId, type, "10", details)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.type").value(type))
                .andExpect(jsonPath("$.itemId").value(itemId.intValue()))
                .andExpect(jsonPath("$.sku").value("LAP-01"))
                .andExpect(jsonPath("$.quantity").value(10))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.createdBy").value("123"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.balanceAfter").doesNotExist())
                .andExpect(jsonPath("$.processedAt").doesNotExist())
                .andReturn();

        long movementId = movementId(result);
        assertThat(movementRepository.count()).isEqualTo(1);
        assertThat(jobRepository.count()).isEqualTo(1);
        assertThat(jdbc.queryForMap("select type, status, attempts, reference_id from background_jobs"))
                .containsEntry("type", "PROCESS_MOVEMENT").containsEntry("status", "PENDING")
                .containsEntry("attempts", 0).containsEntry("reference_id", movementId);
        assertThat(jdbc.queryForObject("select available_at is not null from background_jobs", Boolean.class)).isTrue();
        assertThat(itemRepository.findById(itemId).orElseThrow().getOnHand()).isEqualTo(7);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "1.5", "1.0", "1e2", "\"10\"", "9223372036854775808", "null"})
    void rejectsInvalidQuantityInJson(String quantity) throws Exception {
        mvc.perform(submit("invalid", body(itemId, "IN", quantity, "")))
                .andExpect(status().isBadRequest());
        assertThat(movementRepository.count()).isZero();
        assertThat(jobRepository.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"itemId\":%d.0,\"type\":\"IN\",\"quantity\":10}",
            "{\"itemId\":%d,\"type\":0,\"quantity\":10}",
            "{\"itemId\":%d,\"type\":\"ADJUSTMENT\",\"quantity\":10,\"direction\":0,\"reason\":\"Count\"}",
            "{\"itemId\":%d,\"type\":\"ADJUSTMENT\",\"quantity\":10,\"direction\":\"DECREASE\",\"reason\":true}",
            "{\"itemId\":%d,\"type\":\"IN\",\"quantity\":10,\"reference\":123}"
    })
    void rejectsWrongJsonTypesWithoutCoercingThem(String request) throws Exception {
        mvc.perform(submit("wrong-json-type", request.formatted(itemId)))
                .andExpect(status().isBadRequest());
        assertThat(movementRepository.count()).isZero();
    }

    @Test
    void rejectsMissingRequiredFields() throws Exception {
        mvc.perform(submit("no-item", "{\"type\":\"IN\",\"quantity\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.itemId").isNotEmpty());
        mvc.perform(submit("no-type", "{\"itemId\":" + itemId + ",\"quantity\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.type").isNotEmpty());
    }

    @Test
    void rejectsNonexistentItem() throws Exception {
        Long missing = saveItem("REMOVED");
        itemRepository.deleteById(missing);
        mvc.perform(submit("nonexistent", body(missing, "IN", "10", "")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));
    }

    @ParameterizedTest
    @CsvSource({
            "ADJUSTMENT,'',direction",
            "ADJUSTMENT,',\"direction\":\"INCREASE\"',reason",
            "ADJUSTMENT,',\"direction\":\"DECREASE\",\"reason\":\"   \"',reason",
            "IN,',\"direction\":\"INCREASE\"',direction",
            "OUT,',\"direction\":\"DECREASE\"',direction"
    })
    void validatesRulesThatDependOnMovementType(String type, String details, String field) throws Exception {
        mvc.perform(submit("invalid-details", body(itemId, type, "1", details)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors." + field).isNotEmpty());
    }

    @Test
    void rejectsMissingBlankOrOversizedKey() throws Exception {
        for (String key : new String[]{null, "   ", "a".repeat(256)}) {
            mvc.perform(submit(key, body(itemId, "IN", "10", "")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors['Idempotency-Key']").isNotEmpty());
        }
    }

    @Test
    void replaysSameRequestWithCurrentStatusAndRejectsDifferentData() throws Exception {
        String original = body(itemId, "IN", "10", ",\"reference\":\"PO-1001\",\"createdBy\":\"spoofed-user\"");
        MvcResult creation = mvc.perform(submit("replay", original))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdBy").value("123"))
                .andReturn();
        String location = creation.getResponse().getHeader("Location");
        jdbc.update("update stock_movements set status = 'PROCESSING' where id = ?", movementId(creation));

        // Field order and the omission of a null optional field do not change the business request.
        String reordered = """
                {"reference":"PO-1001","quantity":10,"type":"IN","reason":null,"itemId":%d}
                """.formatted(itemId);
        mvc.perform(submit("replay", reordered))
                .andExpect(status().isOk())
                .andExpect(header().string("Location", location))
                .andExpect(jsonPath("$.status").value("PROCESSING"));
        mvc.perform(submit("replay", body(itemId, "IN", "11", ",\"reference\":\"PO-1001\"")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertThat(movementRepository.count()).isEqualTo(1);
        assertThat(jobRepository.count()).isEqualTo(1);
    }

    @Test
    void concurrentRequestsThatBothMissTheKeyStillCreateOneMovementAndJob() throws Exception {
        CountDownLatch bothLookupsMissed = new CountDownLatch(2);
        // Item lookup follows the key lookup. Wait here so both write transactions reach the database
        // unique constraint instead of letting the second request take the ordinary replay path.
        doAnswer(call -> {
            bothLookupsMissed.countDown();
            if (!bothLookupsMissed.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Both write transactions did not reach the item lookup");
            }
            return java.util.Optional.ofNullable(entityManager.find(Item.class, itemId));
        }).when(itemRepository).findById(itemId);

        var executor = Executors.newFixedThreadPool(2);
        try {
            String request = body(itemId, "IN", "10", "");
            var first = executor.submit(() -> mvc.perform(submit("concurrent", request)).andReturn());
            var second = executor.submit(() -> mvc.perform(submit("concurrent", request)).andReturn());
            MvcResult one = first.get(20, TimeUnit.SECONDS);
            MvcResult two = second.get(20, TimeUnit.SECONDS);
            assertThat(new int[]{one.getResponse().getStatus(), two.getResponse().getStatus()})
                    .containsExactlyInAnyOrder(201, 200);
            assertThat(movementId(one)).isEqualTo(movementId(two));
            assertThat(movementRepository.count()).isEqualTo(1);
            assertThat(jobRepository.count()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rollsBackMovementWhenPostgresRejectsTheJobInsert() throws Exception {
        String request = body(itemId, "IN", "10", "");
        // Force a real INSERT failure after the movement insert has already been flushed.
        jdbc.execute("alter table background_jobs add constraint ck_test_reject_job check (attempts < 0)");
        try {
            mvc.perform(submit("rollback", request))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                    .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
            assertThat(movementRepository.count()).isZero();
            assertThat(jobRepository.count()).isZero();
        } finally {
            jdbc.execute("alter table background_jobs drop constraint ck_test_reject_job");
        }
        mvc.perform(submit("rollback", request)).andExpect(status().isCreated());
    }

    @Test
    void readsMovementAndReturnsNotFoundForUnknownId() throws Exception {
        MvcResult creation = mvc.perform(submit("read", body(itemId, "IN", "10", "")))
                .andExpect(status().isCreated()).andReturn();
        mvc.perform(get(creation.getResponse().getHeader("Location")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get(MOVEMENTS + "/{id}", movementId(creation) + 1))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MOVEMENT_NOT_FOUND"));
    }

    @Test
    void filtersAndPaginatesNewestFirstWithIdAsTieBreaker() throws Exception {
        Long otherItem = saveItem("OTHER");
        long oldest = movementId(mvc.perform(submit("one", body(itemId, "IN", "1", "")))
                .andExpect(status().isCreated()).andReturn());
        long next = movementId(mvc.perform(submit("two", body(itemId, "OUT", "1", "")))
                .andExpect(status().isCreated()).andReturn());
        long newest = movementId(mvc.perform(submit("three", body(otherItem, "IN", "1", "")))
                .andExpect(status().isCreated()).andReturn());
        jdbc.update("update stock_movements set created_at = '2000-01-01 00:00:00'");
        jdbc.update("update stock_movements set status = 'COMPLETED' where id = ?", next);

        mvc.perform(get(MOVEMENTS).param("size", "1").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(next))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mvc.perform(get(MOVEMENTS).param("itemId", itemId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[1].id").value(oldest))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(MOVEMENTS).param("type", "IN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(newest))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(MOVEMENTS).param("status", "COMPLETED").param("type", "OUT")
                        .param("itemId", itemId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(next))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void filtersAuditDatesAsInclusiveLocalDaysAndMatchesTheExactEmployee() throws Exception {
        long before = auditMovement("before", "2025-02-09 23:59:59.999999", "123");
        long start = auditMovement("start", "2025-02-10 00:00:00", "123");
        long last = auditMovement("last", "2025-02-10 23:59:59.999999", "123");
        long after = auditMovement("after", "2025-02-11 00:00:00", "123");
        auditMovement("another-actor", "2025-02-10 13:00:00", "1234");
        mvc.perform(get(MOVEMENTS).param("dateFrom", "2025-02-10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(4))
                .andExpect(jsonPath("$.content[0].id").value(after));
        mvc.perform(get(MOVEMENTS).param("dateTo", "2025-02-10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(4))
                .andExpect(jsonPath("$.content[3].id").value(before));
        mvc.perform(get(MOVEMENTS).param("createdBy", "123"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(4));
        mvc.perform(get(MOVEMENTS).param("dateFrom", "2025-02-10").param("dateTo", "2025-02-10")
                        .param("createdBy", "123").param("type", "IN").param("status", "PENDING")
                        .param("itemId", itemId.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(last))
                .andExpect(jsonPath("$.content[1].id").value(start));
        for (String path : java.util.List.of(MOVEMENTS, MOVEMENTS + "/export")) {
            mvc.perform(get(path).param("dateFrom", "2025-02-11").param("dateTo", "2025-02-10"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.dateTo").exists());
            mvc.perform(get(path).param("dateTo", "2025-02-30")).andExpect(status().isBadRequest());
            mvc.perform(get(path).param("createdBy", "0")).andExpect(status().isBadRequest());
        }
    }

    @Test
    void exportsEveryMatchingRecordAcrossBatchesInTheSameOrderAndEscapesText() throws Exception {
        String sql = """
                insert into stock_movements
                (item_id, type, quantity, status, created_by, created_at, idempotency_key, request_fingerprint)
                select ?, 'IN', 1, 'PENDING', '123', timestamp '2025-02-10 00:00:00', 'audit-' || n, 'fixture'
                from generate_series(1, 503) as n
                """;
        jdbc.update(sql, itemId);
        long excluded = auditMovement("another-actor", "2025-02-10 00:00:00", "1234");
        Long newest = jdbc.queryForObject("select max(id) from stock_movements where created_by='123'", Long.class);
        Long oldest = jdbc.queryForObject("select min(id) from stock_movements where created_by='123'", Long.class);
        jdbc.update("update stock_movements set reason = ?, reference = ? where id = ?", "box,\"blue\"\nnext", "  =1+1", newest);
        var response = mvc.perform(get(MOVEMENTS + "/export").with(user("456").roles("STAFF"))
                        .param("createdBy", "123").param("dateTo", "2025-02-10").param("page", "2").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"movements.csv\""))
                .andReturn().getResponse();
        String csv = response.getContentAsString();
        assertThat(csv).startsWith("id,sku,type,direction,quantity,status,createdBy,createdAt,processedAt,balanceAfter,reason,reference,failureReason\r\n"
                        + "\"" + newest + "\",\"LAP-01\",\"IN\"")
                .contains("\"box,\"\"blue\"\"\nnext\",\"'  =1+1\"")
                .doesNotContain("\r\n\"" + excluded + "\",");
        var rows = csv.split("\r\n");
        assertThat(rows).hasSize(504);
        assertThat(rows[503]).startsWith("\"" + oldest + "\",");
        assertThat(java.util.Arrays.stream(rows).skip(1).map(row -> row.split(",", 2)[0]).distinct().count()).isEqualTo(503);
        var empty = mvc.perform(get(MOVEMENTS + "/export").param("createdBy", "999"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(empty).isEqualTo(rows[0] + "\r\n");
        mvc.perform(get(MOVEMENTS + "/export").with(anonymous())).andExpect(status().isUnauthorized());
    }

    private long auditMovement(String key, String timestamp, String employee) {
        return jdbc.queryForObject("""
                insert into stock_movements
                (item_id, type, quantity, status, created_by, created_at, idempotency_key, request_fingerprint)
                values (?, 'IN', 1, 'PENDING', ?, cast(? as timestamp), ?, 'fixture')
                returning id
                """, Long.class, itemId, employee, timestamp, key);
    }

    @Test
    void rejectsInvalidPagination() throws Exception {
        mvc.perform(get(MOVEMENTS).param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get(MOVEMENTS).param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get(MOVEMENTS).param("page", "2147483647")).andExpect(status().isBadRequest());
    }

    @Test
    void blocksItemDeletionWithPendingHistoryAndAllowsItemWithoutHistory() throws Exception {
        Long unusedItem = saveItem("UNUSED");
        mvc.perform(submit("history", body(itemId, "IN", "10", ""))).andExpect(status().isCreated());

        mvc.perform(delete("/api/items/{id}", itemId).with(user("456").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ITEM_HAS_MOVEMENTS"));
        mvc.perform(delete("/api/items/{id}", unusedItem).with(user("456").roles("ADMIN")))
                .andExpect(status().isNoContent());
    }

    private Long saveItem(String sku) {
        return itemRepository.saveAndFlush(new Item(sku, "Laptop", "each", 5L, 10L)).getId();
    }

    private MockHttpServletRequestBuilder submit(String key, String body) {
        var request = post(MOVEMENTS).with(user("123").roles("MANAGER"))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        return key == null ? request : request.header(KEY_HEADER, key);
    }

    private String body(Long item, String type, String quantity, String details) {
        return "{\"itemId\":%d,\"type\":\"%s\",\"quantity\":%s%s}".formatted(item, type, quantity, details);
    }

    private long movementId(MvcResult result) {
        String location = result.getResponse().getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }
}
