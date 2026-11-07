package com.linagora.sensitivedata.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.util.unit.DataSize;

/**
 * An uploaded file below the size limit is kept in memory: Spring's default (threshold 0) writes
 * every upload to a temporary file on disk, which would contradict "nothing is written to disk".
 */
@SpringBootTest
class UploadsStayInMemoryTest {

    @Autowired
    private MultipartProperties multipart;

    @Autowired
    private LimitsProperties limits;

    @Test
    void theThresholdForWritingToDiskIsTheMaximumFileSize() {
        assertEquals(DataSize.ofMegabytes(limits.maxFileMb()), multipart.getFileSizeThreshold());
        assertEquals(DataSize.ofMegabytes(limits.maxFileMb()), multipart.getMaxFileSize());
    }
}
