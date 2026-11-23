package com.linagora.sensitivedata.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.linagora.sensitivedata.analysis.AnalysisOptions;
import com.linagora.sensitivedata.analysis.AnalysisService;
import com.linagora.sensitivedata.api.dto.AnalyzeResponse;
import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.decision.ClientPolicy;
import com.linagora.sensitivedata.decision.ClientRegistry;
import com.linagora.sensitivedata.decision.DecisionEngine;
import com.linagora.sensitivedata.decision.DecisionResult;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;
import com.linagora.sensitivedata.domain.ReasonCode;

@RestController
@Tag(name = "analysis")
public class AnalyzeController {

    private static final String SCHEMA_VERSION = "1";

    private final AnalysisService analysisService;
    private final ClientRegistry clients;

    public AnalyzeController(final AnalysisService analysisService, final ClientRegistry clients) {
        this.analysisService = analysisService;
        this.clients = clients;
    }

    @PostMapping(value = "/v1/analyze", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Analyze one or more files",
            description = "Returns one result per file, in the order sent. The HTTP status is 200 even when a file "
                    + "is skipped (empty, unsupported, scan, corrupted): the file's own `status` and `reason` say so, "
                    + "and a file that was not analysed never has a level. Only types, counts and positions are "
                    + "returned, never the detected values.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "One result per file"),
            @ApiResponse(responseCode = "400", description = "Missing file or invalid parameter",
                    content = @Content(mediaType = "application/problem+json")),
            @ApiResponse(responseCode = "413", description = "The upload is larger than the limit (50 MB per file)",
                    content = @Content(mediaType = "application/problem+json")),
            @ApiResponse(responseCode = "503", description = "Too many documents are being analysed: nothing was "
                    + "analysed, retry after the delay of the Retry-After header",
                    content = @Content(mediaType = "application/problem+json"))})
    public AnalyzeResponse analyze(
            @Parameter(description = "One or more files: TXT, CSV, PDF or DOCX")
            @RequestPart("files") final List<MultipartFile> files,
            @Parameter(description = "Comma-separated detectors to run: rules, ner, llm. Default: all")
            @RequestParam(name = "detectors", required = false) final String detectors,
            @Parameter(description = "Comma-separated categories to keep: IDENTITY, CONTACT, FINANCIAL, HR, HEALTH. "
                    + "Default: all")
            @RequestParam(name = "categories", required = false) final String categories,
            @Parameter(description = "Return the position (page, start, end) of each finding. Default: true")
            @RequestParam(name = "include_locations", defaultValue = "true") final boolean includeLocations,
            @Parameter(description = "Optional identifier echoed in the answer, to follow a request in the logs")
            @RequestHeader(name = "X-Request-Id", required = false) final String requestId,
            @Parameter(description = "Optional identifiers of your own for the files, comma-separated, in the order "
                    + "of the files (1 to 128 characters among letters, digits and . _ : -). Echoed as "
                    + "`document_id` in each result, never written to the logs. Another number of identifiers "
                    + "than files, or an invalid one, is a 400")
            @RequestParam(name = "document_ids", required = false) final String documentIds,
            @RequestAttribute(name = ApiKeyFilter.CLIENT_ATTRIBUTE, required = false) final String client) {
        final AnalysisOptions options = new AnalysisOptions(
                parse(detectors, "detectors", DetectorName.class),
                parse(categories, "categories", Category.class),
                includeLocations);
        final List<String> ids = parseDocumentIds(documentIds, files.size());
        final ClientPolicy policy = clients.policyOf(client);

        final List<FileResult> results = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            final FileResult result = withDecision(analyzeOne(files.get(i), options), policy);
            results.add(ids.isEmpty() ? result : result.withDocumentId(ids.get(i)));
        }
        return new AnalyzeResponse(requestIdOrNew(requestId), SCHEMA_VERSION, results);
    }

    /**
     * Adds what the service recommends for this client (D10). A file that was not analysed has no decision. The
     * decision never depends on the client's identity beyond its policy, and never on the document's content.
     */
    static FileResult withDecision(final FileResult result, final ClientPolicy policy) {
        final DecisionResult decision = DecisionEngine.decide(result, policy);
        return decision == null ? result : result.withDecision(decision.decision(), decision.reasons());
    }

    private FileResult analyzeOne(final MultipartFile file, final AnalysisOptions options) {
        final String name = baseName(file.getOriginalFilename());
        try {
            return analysisService.analyze(name, file.getBytes(), options);
        } catch (IOException e) {
            return FileResult.error(name, ReasonCode.UPLOAD_UNREADABLE);
        }
    }

    /**
     * The identifiers of the caller, one per file and in the same order; empty when none was sent. The value is
     * never put in a message: an invalid list is refused naming only the parameter.
     */
    static List<String> parseDocumentIds(final String value, final int fileCount) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        final String[] tokens = value.split(",", -1);
        if (tokens.length != fileCount) {
            throw new InvalidParameterException("document_ids");
        }
        final List<String> ids = new ArrayList<>();
        for (final String token : tokens) {
            final String id = token.trim();
            if (!RequestIdFilter.isSafe(id)) {
                throw new InvalidParameterException("document_ids");
            }
            ids.add(id);
        }
        return ids;
    }

    /** Keeps only the file name: no directory part, whatever the separator. */
    static String baseName(final String filename) {
        if (filename == null) {
            return "";
        }
        return filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
    }

    static String requestIdOrNew(final String requestId) {
        return RequestIdFilter.current(requestId);
    }

    /** Comma-separated enum names, case-insensitive; absent or blank means "no restriction". */
    static <E extends Enum<E>> Set<E> parse(final String value, final String parameter,
            final Class<E> type) {
        final Set<E> result = EnumSet.noneOf(type);
        if (value == null) {
            return result;
        }
        for (final String token : value.split(",")) {
            final String name = token.trim();
            if (name.isEmpty()) {
                continue;
            }
            result.add(find(name, parameter, type));
        }
        return result;
    }

    private static <E extends Enum<E>> E find(final String name, final String parameter, final Class<E> type) {
        for (final E constant : type.getEnumConstants()) {
            if (constant.name().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) {
                return constant;
            }
        }
        throw new InvalidParameterException(parameter);
    }
}
