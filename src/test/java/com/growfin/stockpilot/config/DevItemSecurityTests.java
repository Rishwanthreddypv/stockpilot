package com.growfin.stockpilot.config;

import com.growfin.stockpilot.item.ItemController;
import com.growfin.stockpilot.item.ItemRequest;
import com.growfin.stockpilot.item.ItemResponse;
import com.growfin.stockpilot.item.ItemService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Use the real MVC and security filters with a mock service so these tests need no database.
@WebMvcTest(ItemController.class)
@Import(SecurityConfiguration.class)
@ActiveProfiles("dev")
class DevItemSecurityTests {

    private static final String ITEMS = "/api/items";
    private static final String ITEM = "/api/items/5";
    private static final String ITEM_JSON = """
            {"sku":"LAP-01","name":"Laptop","unit":"each","reorderLevel":5,"reorderQty":10}
            """;
    private static final ItemRequest REQUEST = new ItemRequest("LAP-01", "Laptop", "each", 5L, 10L);
    private static final ItemResponse RESPONSE =
            new ItemResponse(5L, "LAP-01", "Laptop", "each", 0L, 5L, 10L, true, null, null);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ItemService itemService;

    @Test
    void allowsReadingItemsWithoutAuthentication() throws Exception {
        when(itemService.list(null, false, 0, 20)).thenReturn(Page.empty());
        when(itemService.get(5L)).thenReturn(RESPONSE);

        mvc.perform(get(ITEMS)).andExpect(status().isOk());
        mvc.perform(get(ITEM)).andExpect(status().isOk());
    }

    @Test
    void allowsWritingItemsWithoutAuthenticationOrCsrf() throws Exception {
        when(itemService.create(REQUEST)).thenReturn(RESPONSE);
        when(itemService.update(5L, REQUEST)).thenReturn(RESPONSE);

        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isCreated());
        mvc.perform(put(ITEM).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isOk());
        mvc.perform(delete(ITEM)).andExpect(status().isNoContent());
    }

    @Test
    void stillRequiresAuthenticationAndCsrfOutsideItems() throws Exception {
        // The filter protects this URL before MVC checks whether a handler exists for it.
        mvc.perform(get("/api/items-extra").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/items-extra").with(user("tester")))
                .andExpect(status().isForbidden());
    }
}
