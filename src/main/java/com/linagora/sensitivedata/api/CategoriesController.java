package com.linagora.sensitivedata.api;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.EntityType;

@RestController
@Tag(name = "service")
public class CategoriesController {

    @GetMapping("/v1/categories")
    @Operation(summary = "Categories and entity types",
            description = "The vocabulary of the service: each category (IDENTITY, CONTACT, FINANCIAL, HR, HEALTH) "
                    + "with the entity types it contains, as used in the findings.")
    public Map<String, Object> categories() {
        final Map<Category, List<EntityType>> byCategory = new EnumMap<>(Category.class);
        for (final EntityType type : EntityType.values()) {
            byCategory.computeIfAbsent(type.category(), key -> new ArrayList<>()).add(type);
        }
        final List<Map<String, Object>> items = new ArrayList<>();
        byCategory.forEach((category, types) -> {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", category);
            item.put("types", types);
            items.add(item);
        });
        return Map.of("categories", items);
    }
}
