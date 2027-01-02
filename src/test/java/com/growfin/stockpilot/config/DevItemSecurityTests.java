package com.growfin.stockpilot.config;

import com.growfin.stockpilot.auth.JwtAccountAuthentication;
import com.growfin.stockpilot.auth.SecurityErrorHandler;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Use the production route rules in this MVC slice. Full integration tests verify actual JWT signatures.
@WebMvcTest(ItemController.class)
@Import({SecurityConfiguration.class, SecurityErrorHandler.class})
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

    @MockitoBean
    private JwtDecoder decoder;

    @MockitoBean
    private JwtAccountAuthentication accounts;

    @MockitoBean
    private UserDetailsService details;

    @Test
    void ignoresBlankCorsOriginEntriesWithoutAllowingOtherOrigins() {
        var cors = new SecurityConfiguration().corsConfigurationSource(" , https://stockpilot.example.test , ");
        var request = new MockHttpServletRequest("POST", "/api/items");
        request.setServletPath("/api/items");
        var config = cors.getCorsConfiguration(request);
        assertThat(config).isNotNull();
        assertThat(config.checkOrigin("https://stockpilot.example.test")).isEqualTo("https://stockpilot.example.test");
        assertThat(config.checkOrigin("https://other.example.test")).isNull();
    }

    @Test
    void requiresAuthenticationForReadingAndWritingInDev() throws Exception {
        mvc.perform(get(ITEMS))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void staffCanReadButCannotWriteInventory() throws Exception {
        var staff = jwt().authorities(new SimpleGrantedAuthority("ROLE_STAFF"));
        when(itemService.list(null, false, 0, 20)).thenReturn(Page.empty());
        when(itemService.get(5L)).thenReturn(RESPONSE);

        mvc.perform(get(ITEMS).with(staff)).andExpect(status().isOk());
        mvc.perform(get(ITEM).with(staff)).andExpect(status().isOk());
        mvc.perform(post(ITEMS).with(staff).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void adminCanWriteWithoutCsrfToken() throws Exception {
        var admin = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        when(itemService.create(REQUEST)).thenReturn(RESPONSE);
        when(itemService.update(5L, REQUEST)).thenReturn(RESPONSE);

        mvc.perform(post(ITEMS).with(admin).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isCreated());
        mvc.perform(put(ITEM).with(admin).contentType(MediaType.APPLICATION_JSON).content(ITEM_JSON))
                .andExpect(status().isOk());
        mvc.perform(delete(ITEM).with(admin)).andExpect(status().isNoContent());
    }
}
