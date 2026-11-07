package com.linagora.sensitivedata.detection.llm;

import java.util.EnumSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Level;

/**
 * Accepts the LLM answer only if it has exactly the required format. Anything else (prose, an
 * unknown level or category, a missing or extra field, text around the object) is refused: the
 * document text is data, and an answer that does not follow the format may have been steered by it.
 */
final class LlmResponseParser {

    private static final String INVALID = "invalid answer";

    private static final Set<String> FIELDS = Set.of("level", "categories", "personal_data_is_subject");

    /** A Markdown code fence, which models often put around the JSON (with or without the "json" tag). */
    private static final String FENCE = "```";

    private static final ObjectMapper MAPPER = new ObjectMapper(
            new JsonFactory().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION))
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private LlmResponseParser() {
    }

    static LlmAssessment parse(final String content) throws LlmUnavailableException {
        if (content == null) {
            throw new LlmUnavailableException(INVALID);
        }
        final JsonNode root;
        try {
            root = MAPPER.readTree(withoutFence(content.trim()));
        } catch (JsonProcessingException e) {
            // The parser message quotes the input: never pass it on.
            throw new LlmUnavailableException(INVALID);
        }
        if (root == null || !root.isObject() || !hasExactlyTheRequiredFields(root)) {
            throw new LlmUnavailableException(INVALID);
        }
        return new LlmAssessment(level(root.get("level")), categories(root.get("categories")),
                subject(root.get("personal_data_is_subject")));
    }

    /** Removes one code fence around the whole answer. No regular expression: it was quadratic on hostile input. */
    private static String withoutFence(final String content) {
        if (content.length() < FENCE.length() * 2 || !content.startsWith(FENCE) || !content.endsWith(FENCE)) {
            return content;
        }
        String inner = content.substring(FENCE.length(), content.length() - FENCE.length()).strip();
        if (inner.regionMatches(true, 0, "json", 0, "json".length())) {
            inner = inner.substring("json".length()).strip();
        }
        return inner;
    }

    private static boolean hasExactlyTheRequiredFields(final JsonNode object) {
        int count = 0;
        final Iterator<String> names = object.fieldNames();
        while (names.hasNext()) {
            if (!FIELDS.contains(names.next())) {
                return false;
            }
            count++;
        }
        return count == FIELDS.size();
    }

    private static Level level(final JsonNode node) throws LlmUnavailableException {
        if (!node.isTextual()) {
            throw new LlmUnavailableException(INVALID);
        }
        try {
            return Level.valueOf(node.textValue().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new LlmUnavailableException(INVALID);
        }
    }

    private static Set<Category> categories(final JsonNode node) throws LlmUnavailableException {
        if (!node.isArray()) {
            throw new LlmUnavailableException(INVALID);
        }
        final Set<Category> categories = EnumSet.noneOf(Category.class);
        for (final JsonNode element : node) {
            if (!element.isTextual()) {
                throw new LlmUnavailableException(INVALID);
            }
            try {
                categories.add(Category.valueOf(element.textValue().trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new LlmUnavailableException(INVALID);
            }
        }
        return categories;
    }

    private static boolean subject(final JsonNode node) throws LlmUnavailableException {
        if (!node.isBoolean()) {
            throw new LlmUnavailableException(INVALID);
        }
        return node.booleanValue();
    }
}
