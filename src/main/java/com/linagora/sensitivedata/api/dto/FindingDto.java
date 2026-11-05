package com.linagora.sensitivedata.api.dto;

import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.EntityType;

/** How many items of a type one detector found. Never the values. */
public record FindingDto(EntityType type, Category category, int count, DetectorName detector) {
}
