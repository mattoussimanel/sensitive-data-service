package com.linagora.sensitivedata.api.dto;

import com.linagora.sensitivedata.domain.EntityType;

/** Position of a detected item. Never the text itself. */
public record LocationDto(EntityType type, int page, int start, int end, double confidence) {
}
