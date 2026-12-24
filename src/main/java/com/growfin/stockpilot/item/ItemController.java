package com.growfin.stockpilot.item;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

// @RestController makes Spring MVC route requests here and serialize return values as JSON.
@RestController
// Every method in this controller shares the /api/items base path.
@RequestMapping("/api/items")
public class ItemController {

    private final ItemService itemService;

    // Spring supplies the service through the constructor. The controller handles HTTP and delegates the business rules.
    public ItemController(ItemService itemService) {
        this.itemService = itemService;
    }

    // POST creates an item. @RequestBody reads the JSON into ItemRequest and @Valid checks its constraints.
    @PostMapping
    public ResponseEntity<ItemResponse> create(@Valid @RequestBody ItemRequest request) {
        ItemResponse item = itemService.create(request);
        // Start with the POST URL and append the generated ID, for example /api/items/5.
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(item.id()).toUri();
        // ResponseEntity sets the HTTP status, Location header, and JSON body for the 201 response.
        return ResponseEntity.created(location).body(item);
    }

    // GET on the base path lists items. @RequestParam pulls options from the URL query string.
    // If paging is omitted, Spring uses page 0 and size 20. The bounds reject invalid page sizes and negative pages.
    @GetMapping
    public PagedModel<ItemResponse> list(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean lowOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        // PagedModel gives the JSON response a content list and a page object with metadata.
        return new PagedModel<>(itemService.list(search, lowOnly, page, size));
    }

    // GET on a specific item reads it. @PathVariable takes the ID from the URL, such as 5 in /api/items/5.
    @GetMapping("/{id}")
    public ItemResponse get(@PathVariable Long id) {
        return itemService.get(id);
    }

    // PUT applies validated configuration from the JSON body to the item identified by the path.
    @PutMapping("/{id}")
    public ItemResponse update(@PathVariable Long id, @Valid @RequestBody ItemRequest request) {
        return itemService.update(id, request);
    }

    // DELETE removes the selected item. A 204 response confirms success with an empty body.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        itemService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
