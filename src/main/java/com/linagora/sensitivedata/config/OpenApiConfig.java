package com.linagora.sensitivedata.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.tags.Tag;

/** What the Swagger page says about the API as a whole (the routes describe themselves). */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openApi(@Value("${app.version}") final String version) {
        return new OpenAPI()
                .info(new Info()
                        .title("Sensitive data detection service")
                        .version(version)
                        .description("""
                                Reads documents (TXT, CSV, PDF, DOCX) and tells how sensitive they are: a score from 0 \
                                to 100, a level (LOW, MEDIUM, HIGH), the categories found and where.

                                Three detectors work together: exact **rules** (IBAN, card, social security number, \
                                SIRET, phone, e-mail, birth date), an **NER** model (names, addresses, salaries, \
                                health terms) and an **LLM** that can only raise the level. A document that could not \
                                be analysed is never reported as LOW.

                                **Privacy:** the service stores nothing and never returns a detected value: only \
                                types, categories, counts and positions. Errors use `application/problem+json`.""")
                        .license(new License().name("AGPL-3.0-or-later")
                                .url("https://www.gnu.org/licenses/agpl-3.0.html")))
                .addTagsItem(new Tag().name("analysis").description("Score and level of documents"))
                .addTagsItem(new Tag().name("redaction").description("Remove the sensitive text from a PDF"))
                .addTagsItem(new Tag().name("service").description("State, limits and vocabulary of the service"));
    }
}
