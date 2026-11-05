package com.linagora.sensitivedata.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * PDF redaction is declared in the API contract but implemented by a later plan. Until then the
 * endpoint answers 501 so the contract is complete and clients get a clear answer.
 */
@RestController
public class RedactController {

    @PostMapping(value = "/v1/redact", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ProblemDetail> redact(
            @RequestPart("file") final MultipartFile file,
            @RequestParam(name = "detectors", required = false) final String detectors,
            @RequestParam(name = "categories", required = false) final String categories,
            @RequestParam(name = "redaction_style", required = false) final String redactionStyle,
            @RequestHeader(name = "X-Request-Id", required = false) final String requestId) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED,
                "PDF redaction is not available yet.");
        problem.setTitle("Not implemented");
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(problem);
    }
}
