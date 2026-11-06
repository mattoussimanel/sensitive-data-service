package com.linagora.sensitivedata.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.linagora.sensitivedata.analysis.AnalysisOptions;
import com.linagora.sensitivedata.analysis.AnalysisService;
import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.config.LimitsProperties;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.redaction.PdfRedactor;
import com.linagora.sensitivedata.redaction.RedactionRefusedException;
import com.linagora.sensitivedata.redaction.RedactionStyle;

/**
 * Removes from a PDF the text found by the rules and the NER, and returns the redacted PDF with
 * the analysis result. The LLM never chooses what is redacted. A document that cannot be
 * redacted safely (truncated, unreadable, rotated page) is refused with 422, never half-redacted.
 */
@RestController
public class RedactController {

    private static final String CRLF = "\r\n";

    private final AnalysisService analysisService;
    private final LimitsProperties limits;
    private final ObjectMapper mapper;

    public RedactController(final AnalysisService analysisService, final LimitsProperties limits,
            final ObjectMapper mapper) {
        this.analysisService = analysisService;
        this.limits = limits;
        this.mapper = mapper;
    }

    @PostMapping(value = "/v1/redact", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<byte[]> redact(
            @RequestPart("file") final MultipartFile file,
            @RequestParam(name = "detectors", required = false) final String detectors,
            @RequestParam(name = "categories", required = false) final String categories,
            @RequestParam(name = "redaction_style", required = false) final String redactionStyle,
            @RequestHeader(name = "X-Request-Id", required = false) final String requestId) throws IOException {
        final RedactionStyle style = style(redactionStyle);
        final Set<DetectorName> requested = detectorsToUse(detectors);
        final Set<Category> requestedCategories = AnalyzeController.parse(categories, "categories", Category.class);

        final String name = AnalyzeController.baseName(file.getOriginalFilename());
        if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported format");
        }
        if (file.getSize() > limits.maxFileMb() * 1024L * 1024L) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "file too large");
        }
        final byte[] pdf = file.getBytes();

        final AnalysisService.Outcome outcome = analysisService.analyzeWithMatches(name, pdf,
                new AnalysisOptions(requested, requestedCategories, true));
        final FileResult result = outcome.result();
        if (result.status() == FileResult.Status.error) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "internal error");
        }
        if (result.status() == FileResult.Status.skipped) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, result.reason());
        }
        if (Boolean.TRUE.equals(result.truncated())) {
            // A half-redacted document is more dangerous than a refusal.
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "truncated");
        }
        final byte[] redacted;
        try {
            redacted = PdfRedactor.redact(pdf, outcome.matches(), style);
        } catch (RedactionRefusedException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        }

        final String boundary = "redact-" + UUID.randomUUID();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("multipart/mixed; boundary=" + boundary))
                .header("X-Request-Id", AnalyzeController.requestIdOrNew(requestId))
                .body(body(boundary, mapper.writeValueAsBytes(result), redacted, name));
    }

    private static RedactionStyle style(final String value) {
        if (value == null || value.isBlank()) {
            return RedactionStyle.black;
        }
        for (final RedactionStyle style : RedactionStyle.values()) {
            if (style.name().equalsIgnoreCase(value.trim())) {
                return style;
            }
        }
        throw new InvalidParameterException("redaction_style");
    }

    /** Rules and NER by default; the LLM is never used to redact, and asking only for it is an error. */
    private static Set<DetectorName> detectorsToUse(final String value) {
        final Set<DetectorName> asked = AnalyzeController.parse(value, "detectors", DetectorName.class);
        if (asked.isEmpty()) {
            return EnumSet.of(DetectorName.rules, DetectorName.ner);
        }
        final Set<DetectorName> usable = EnumSet.copyOf(asked);
        usable.remove(DetectorName.llm);
        if (usable.isEmpty()) {
            throw new InvalidParameterException("detectors");
        }
        return usable;
    }

    private static byte[] body(final String boundary, final byte[] json, final byte[] pdf, final String name)
            throws IOException {
        final String safeName = "redacted-" + name.replaceAll("[^A-Za-z0-9._-]", "_");
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("--" + boundary + CRLF + "Content-Type: application/json" + CRLF
                + "Content-Disposition: form-data; name=\"result\"" + CRLF + CRLF)
                .getBytes(StandardCharsets.UTF_8));
        out.write(json);
        out.write((CRLF + "--" + boundary + CRLF + "Content-Type: application/pdf" + CRLF
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + safeName + "\"" + CRLF + CRLF)
                .getBytes(StandardCharsets.UTF_8));
        out.write(pdf);
        out.write((CRLF + "--" + boundary + "--" + CRLF).getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }
}
