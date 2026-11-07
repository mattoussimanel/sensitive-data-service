package com.linagora.sensitivedata.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class WebPageTest {

    private static final List<String> FILES = List.of("/index.html", "/style.css", "/app.js");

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
}
