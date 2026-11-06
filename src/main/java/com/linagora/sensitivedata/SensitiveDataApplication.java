package com.linagora.sensitivedata;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.config.LlmProperties;
import com.linagora.sensitivedata.config.NerProperties;
import com.linagora.sensitivedata.config.ScoringProperties;

@SpringBootApplication
@EnableConfigurationProperties({ LimitsProperties.class, ScoringProperties.class,
        LlmProperties.class, NerProperties.class })
public class SensitiveDataApplication {

    public static void main(String[] args) {
        SpringApplication.run(SensitiveDataApplication.class, args);
    }
}
