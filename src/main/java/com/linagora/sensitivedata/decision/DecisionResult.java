package com.linagora.sensitivedata.decision;

import java.util.List;

import com.linagora.sensitivedata.domain.Decision;

/** A decision and the stable codes that say why: {@code LEVEL_HIGH}, {@code TYPE_IBAN}, {@code CATEGORY_HEALTH}... */
public record DecisionResult(Decision decision, List<String> reasons) {
}
