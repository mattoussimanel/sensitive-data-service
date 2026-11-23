package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.Level;
import com.linagora.sensitivedata.domain.ReasonCode;

@SpringBootTest
@AutoConfigureMockMvc
class WebPageTest {

    private static final List<String> FILES = List.of("/index.html", "/style.css", "/i18n.js", "/app.js");

    @Autowired
    private MockMvc mockMvc;

    private String body(final String path) throws Exception {
        return mockMvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    @Test
    void theHomePageIsHtmlWithAFileInput() throws Exception {
        mockMvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        mockMvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"));

        final String html = body("/index.html");

        assertTrue(html.contains("<title>"));
        assertTrue(html.contains("type=\"file\""));
        assertTrue(html.contains("app.js") && html.contains("style.css"));
    }

    @Test
    void theScriptAndTheStyleAreServed() throws Exception {
        final String scriptType = mockMvc.perform(get("/app.js")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentType();
        assertTrue(scriptType.contains("javascript"), "script type: " + scriptType);
        mockMvc.perform(get("/style.css")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"));
    }

    @Test
    void nothingIsLoadedFromAnotherSite() throws Exception {
        for (final String path : FILES) {
            final String text = body(path);
            assertFalse(text.contains("http://") || text.contains("https://"), path + " has an external URL");
        }
    }

    @Test
    void iconsHaveAnExplicitSizeSoTheyStaySmallEvenWithAnOldOrMissingStyleSheet() throws Exception {
        final String html = body("/index.html");
        int index = html.indexOf("<svg");
        assertTrue(index >= 0, "the page has icons");
        while (index >= 0) {
            final String tag = html.substring(index, html.indexOf('>', index));
            assertTrue(tag.contains("width=\"") && tag.contains("height=\""), "icon without a size: " + tag);
            index = html.indexOf("<svg", index + 1);
        }
    }

    @Test
    void theLinagoraLogoIsServedByTheServiceItselfWithAnAlternativeText() throws Exception {
        final String html = body("/index.html");

        assertTrue(html.contains("src=\"brand/linagora.png\""), "the page shows the logo");
        assertTrue(html.contains("alt=\"Linagora\""), "the logo has an alternative text");
        mockMvc.perform(get("/brand/linagora.png")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/png"));
    }

    @Test
    void thePageCanSendTheOptionalApiKeyWithoutStoringIt() throws Exception {
        final String html = body("/index.html");
        final String script = body("/app.js");

        assertTrue(html.contains("id=\"apikey\"") && html.contains("type=\"password\""));
        assertTrue(script.contains("X-API-Key"));
        assertFalse(script.contains("localStorage") || script.contains("sessionStorage")
                || script.contains("document.cookie"), "the key is kept in memory only");
    }

    @Test
    void theLogoIsOnTheLeftOfTheTitle() throws Exception {
        final String html = body("/index.html");

        assertTrue(html.indexOf("brand/linagora.png") < html.indexOf("<h1"), "the logo comes before the title");
    }

    @Test
    void theBrowserTabShowsALinagoraIcon() throws Exception {
        final String html = body("/index.html");

        assertTrue(html.contains("rel=\"icon\"") && html.contains("href=\"brand/favicon.png\""));
        mockMvc.perform(get("/brand/favicon.png")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/png"));
    }

    @Test
    void theHeaderBackgroundIsAnImageServedByTheServiceItself() throws Exception {
        assertTrue(body("/style.css").contains("brand/network.svg"), "the style sheet uses the background");
        mockMvc.perform(get("/brand/network.svg")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/svg+xml"));
    }

    @Test
    void theBrowserMustRevalidateTheFilesSoAnOldStyleIsNeverMixedWithANewPage() throws Exception {
        for (final String path : FILES) {
            final String cacheControl = mockMvc.perform(get(path)).andReturn().getResponse()
                    .getHeader("Cache-Control");
            assertTrue(cacheControl != null && cacheControl.contains("no-cache"), path + ": " + cacheControl);
        }
    }

    @Test
    void theScriptNeverWritesMarkupFromTheResponse() throws Exception {
        final String script = body("/app.js");

        assertFalse(script.contains("innerHTML"));
        assertFalse(script.contains("outerHTML"));
        assertFalse(script.contains("insertAdjacentHTML"));
        assertFalse(script.contains("document.write"));
        assertFalse(script.contains("eval("));
    }

    // ---- French and English: the page offers both, with the same messages ----------------------------------------

    private static final Pattern MESSAGE = Pattern.compile("^ {4}'([^']+)':\\s*\"(.*)\",?\\s*$");
    private static final Pattern LANGUAGE = Pattern.compile("^ {2}(en|fr): \\{\\s*$");

    /** The two dictionaries of {@code i18n.js}: one message per line, {@code 'key': "text",}. */
    private Map<String, Map<String, String>> dictionaries() throws Exception {
        final Map<String, Map<String, String>> result = new LinkedHashMap<>();
        Map<String, String> current = null;
        for (final String line : body("/i18n.js").split("\n")) {
            final Matcher language = LANGUAGE.matcher(line);
            if (language.matches()) {
                current = new LinkedHashMap<>();
                result.put(language.group(1), current);
                continue;
            }
            final Matcher message = MESSAGE.matcher(line);
            if (current != null && message.matches()) {
                assertFalse(current.containsKey(message.group(1)), "key twice: " + message.group(1));
                current.put(message.group(1), message.group(2));
            }
        }
        return result;
    }

    @Test
    void theHeaderOffersFrenchAndEnglish() throws Exception {
        final String html = body("/index.html");

        assertTrue(html.contains("data-lang=\"fr\"") && html.contains("data-lang=\"en\""));
        assertTrue(html.contains("i18n.js") && html.indexOf("i18n.js") < html.indexOf("app.js"),
                "the messages are loaded before the script that uses them");
    }

    @Test
    void bothLanguagesHaveExactlyTheSameMessages() throws Exception {
        final Map<String, Map<String, String>> all = dictionaries();

        assertTrue(all.containsKey("en") && all.containsKey("fr"), "the two dictionaries are found");
        assertTrue(all.get("en").size() > 40, "the dictionary is not empty: " + all.get("en").size());
        assertEquals(new TreeSet<>(all.get("en").keySet()), new TreeSet<>(all.get("fr").keySet()));
    }

    @Test
    void everyMessageTheCodeAsksForExistsInBothLanguages() throws Exception {
        final Map<String, Map<String, String>> all = dictionaries();
        final Set<String> used = new TreeSet<>();
        final Matcher attribute = Pattern.compile("data-i18n(?:-label)?=\"([^\"]+)\"").matcher(body("/index.html"));
        while (attribute.find()) {
            used.add(attribute.group(1));
        }
        final Matcher call = Pattern.compile("\\bt\\('([^']+)'").matcher(body("/app.js"));
        while (call.find()) {
            used.add(call.group(1));
        }

        assertTrue(used.size() > 25, "the page uses many messages: " + used.size());
        for (final String language : List.of("en", "fr")) {
            for (final String key : used) {
                assertTrue(all.get(language).containsKey(key), language + " lacks the message " + key);
            }
        }
    }

    @Test
    void everyValueTheServiceCanAnswerHasATranslationInBothLanguages() throws Exception {
        final Map<String, Map<String, String>> all = dictionaries();
        final Set<String> needed = new TreeSet<>();
        for (final Level level : Level.values()) {
            needed.add("level." + level.name());
        }
        for (final Category category : Category.values()) {
            needed.add("category." + category.name());
        }
        for (final ReasonCode code : ReasonCode.values()) {
            needed.add("reason." + code.name());
        }
        for (final FileResult.DetectorState state : FileResult.DetectorState.values()) {
            needed.add("state." + state.name());
        }
        for (final FileResult.Status status : FileResult.Status.values()) {
            needed.add("status." + status.name());
        }
        for (final String language : List.of("en", "fr")) {
            for (final String key : needed) {
                assertTrue(all.get(language).containsKey(key), language + " lacks " + key);
            }
        }
    }

    /** What may be the same in both languages: names of detectors and of values of the API, and short words. */
    private static final Set<String> SAME_IN_BOTH = Set.of("col.type", "state.ok", "service", "total", "error.http");

    @Test
    void theFrenchMessagesAreTranslatedNotCopied() throws Exception {
        final Map<String, Map<String, String>> all = dictionaries();

        for (final Map.Entry<String, String> entry : all.get("fr").entrySet()) {
            if (SAME_IN_BOTH.contains(entry.getKey())) {
                continue;
            }
            assertNotEquals(all.get("en").get(entry.getKey()), entry.getValue(),
                    "the French of " + entry.getKey() + " is the English text");
        }
    }

    @Test
    void theMessagesKeepTheirPlaceholdersInBothLanguages() throws Exception {
        final Map<String, Map<String, String>> all = dictionaries();
        final Pattern placeholder = Pattern.compile("\\{\\d\\}");

        for (final String key : all.get("en").keySet()) {
            final Set<String> english = new TreeSet<>();
            final Set<String> french = new TreeSet<>();
            placeholder.matcher(all.get("en").get(key)).results().forEach(m -> english.add(m.group()));
            placeholder.matcher(all.get("fr").get(key)).results().forEach(m -> french.add(m.group()));
            assertEquals(english, french, "placeholders of " + key);
        }
    }

    @Test
    void theLanguageIsNeverStoredNorAskedFromAnotherSite() throws Exception {
        for (final String path : List.of("/app.js", "/i18n.js")) {
            final String text = body(path);
            assertFalse(text.contains("localStorage") || text.contains("sessionStorage")
                    || text.contains("document.cookie"), path + " stores something in the browser");
        }
        assertTrue(body("/app.js").contains("navigator.language"), "without a choice, the browser language is used");
    }
}
