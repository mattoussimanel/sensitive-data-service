package com.linagora.sensitivedata.detection.rules;

import java.util.List;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * Detects one entity type with an exact rule. The matched text is never stored: only positions.
 */
public interface Rule {

    EntityType type();

    List<Match> find(PageText page);
}
