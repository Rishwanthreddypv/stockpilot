package com.growfin.stockpilot;

import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.item.ItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Load the application and use MockMvc to run requests through MVC and security without starting a web server.
// TestPropertySource selects the dedicated PostgreSQL database. WithMockUser supplies an authenticated test user.
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource("classpath:application-test.properties")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@WithMockUser(roles = "ADMIN")
class StockpilotApplicationTests {

    private static final String ITEMS = "/api/items";
    private static final String ITEM_JSON = """
            {"sku":"LAP-01","name":"Laptop","unit":"each","reorderLevel":5,"reorderQty":10,"onHand":99}
            """;

    @Autowired
    private MockMvc mvc;

    // A spy delegates to the real repository unless the test replaces a specific call.
    @MockitoSpyBean
    private ItemRepository itemRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // Start each test with an empty items table so test order does not affect its results.
    @BeforeEach
    void clearItems() {
        jdbcTemplate.update("delete from background_jobs");
        jdbcTemplate.update("delete from low_stock_alerts");
        jdbcTemplate.update("delete from stock_movements");
        itemRepository.deleteAllInBatch();
    }

    @Test
    void contextLoads() {
    }

    @Test
    void createsItemWithTimestampsAndZeroStockEvenWhenStockIsSent() throws Exception {
        var result = mvc.perform(post(ITEMS).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.sku").value("LAP-01"))
                .andExpect(jsonPath("$.onHand").value(0))
                .andExpect(jsonPath("$.lowStock").value(true))
                .andExpect(jsonPath("$.lowStockActive").doesNotExist())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andReturn();

        mvc.perform(get(result.getResponse().getHeader("Location")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("LAP-01"))
                .andExpect(jsonPath("$.onHand").value(0));
    }

    @ParameterizedTest
    @CsvSource({
            "lap-01,Laptop,each,5,10,sku",
            "LAP_01,Laptop,each,5,10,sku",
            "' ',Laptop,each,5,10,sku",
            "LAP-01,' ',each,5,10,name",
            "LAP-01,Laptop,' ',5,10,unit",
            "LAP-01,Laptop,each,-1,10,reorderLevel",
            "LAP-01,Laptop,each,5,0,reorderQty",
            "LAP-01,Laptop,each,null,10,reorderLevel",
            "LAP-01,Laptop,each,5,null,reorderQty"
    })
    void validatesItemFields(String sku, String name, String unit, String reorderLevel, String reorderQty,
                             String invalidField) throws Exception {
        String request = """
                {"sku":"%s","name":"%s","unit":"%s","reorderLevel":%s,"reorderQty":%s}
                """.formatted(sku, name, unit, reorderLevel, reorderQty);

        mvc.perform(post(ITEMS).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors." + invalidField).isNotEmpty());
    }

    @Test
    void returnsConflictForDuplicateSkuEvenIfThePrecheckMissesIt() throws Exception {
        saveItem("LAP-01", "Original", 5L);
        // Make only the SKU precheck miss the duplicate. PostgreSQL still enforces the real unique constraint.
        doReturn(false).when(itemRepository).existsBySku("LAP-01");

        mvc.perform(post(ITEMS).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SKU"));
        assertEquals(1L, itemRepository.count());
    }

    @Test
    void updatesConfigurationWithoutChangingExistingStock() throws Exception {
        Long id = saveItem("LAP-01", "Old name", 5L);
        // Seed existing stock and an old timestamp directly in the test database to verify what PUT changes.
        jdbcTemplate.update("update items set on_hand = 7, updated_at = '2000-01-01 00:00:00' where id = ?", id);
        String request = """
                {"sku":"LAP-01","name":"New name","unit":"box","reorderLevel":7,"reorderQty":20,"onHand":99}
                """;

        mvc.perform(put(ITEMS + "/{id}", id).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New name"))
                .andExpect(jsonPath("$.unit").value("box"))
                .andExpect(jsonPath("$.reorderLevel").value(7))
                .andExpect(jsonPath("$.reorderQty").value(20))
                .andExpect(jsonPath("$.onHand").value(7))
                .andExpect(jsonPath("$.lowStock").value(false))
                .andExpect(jsonPath("$.updatedAt").value(not(startsWith("2000-"))));

        mvc.perform(get(ITEMS + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(7));
    }

    @Test
    void deletesExistingItemAndReturnsNotFoundForMissingItems() throws Exception {
        Long id = saveItem("LAP-01", "Laptop", 5L);

        mvc.perform(delete(ITEMS + "/{id}", id).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(ITEMS + "/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));
        mvc.perform(delete(ITEMS + "/{id}", id).with(csrf())).andExpect(status().isNotFound());
    }

    @Test
    void searchesCaseInsensitivelyByNameAndSkuAndCanCombineFilters() throws Exception {
        saveItem("LAP-01", "Notebook", 3L);
        Long nameMatch = saveItem("DEV-02", "Laptop Stand", 4L);
        Long atThreshold = saveItem("LAP-03", "Laptop Adapter", 4L);
        jdbcTemplate.update("update items set on_hand = 4, low_stock_active = true where id = ?", atThreshold);
        saveItem("MOU-01", "Mouse", 1L);

        mvc.perform(get(ITEMS).param("search", "lAp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mvc.perform(get(ITEMS).param("search", "sTAnd"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(nameMatch.intValue()))
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(get(ITEMS).param("search", "lAp").param("lowOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("DEV-02"))
                .andExpect(jsonPath("$.content[1].sku").value("LAP-01"))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mvc.perform(get(ITEMS).param("search", "%"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void usesNewestFirstAndReturnsPageMetadata() throws Exception {
        Long older = saveItem("LAP-01", "Older", 0L);
        Long newer = saveItem("LAP-02", "Newer", 0L);
        // Give both items the same creation time to verify that ID breaks ties across pages.
        jdbcTemplate.update("update items set created_at = '2000-01-01 00:00:00' where id in (?, ?)", older, newer);

        mvc.perform(get(ITEMS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.content[0].sku").value("LAP-02"));
        mvc.perform(get(ITEMS).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].sku").value("LAP-01"))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.page.totalElements").value(2));
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "size,0", "size,101", "page,text"})
    void rejectsInvalidPagination(String parameter, String value) throws Exception {
        mvc.perform(get(ITEMS).param(parameter, value))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void requiresAuthenticationForReadsAndWrites() throws Exception {
        mvc.perform(get(ITEMS).with(anonymous()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/other").with(anonymous()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/movements").with(anonymous()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/alerts").with(anonymous()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(ITEMS).with(anonymous()).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void exposesHealthWithoutAuthentication() throws Exception {
        mvc.perform(get("/actuator/health").with(anonymous()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @WithMockUser(username = "123", roles = "STAFF")
    void recordsTheAuthenticatedMovementActorOutsideDev() throws Exception {
        Long id = saveItem("LAP-01", "Laptop", 5L);
        String request = """
                {"itemId":%d,"type":"IN","quantity":10,"createdBy":"untrusted"}
                """.formatted(id);

        mvc.perform(post("/api/movements").with(csrf()).header("Idempotency-Key", "authenticated-employee")
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdBy").value("123"));
    }

    private Long saveItem(String sku, String name, long reorderLevel) {
        return itemRepository.saveAndFlush(new Item(sku, name, "each", reorderLevel, 10L)).getId();
    }
}
