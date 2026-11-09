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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.linagora.sensitivedata.analysis.AnalysisOptions;
import com.linagora.sensitivedata.analysis.AnalysisService;
import com.linagora.sensitivedata.api.dto.AnalyzeResponse;
import com.linagora.sensitivedata.api.dto.FileResult;
import com.linagora.sensitivedata.domain.Category;
import com.linagora.sensitivedata.domain.DetectorName;

@RestController
@Tag(name = "analysis")
public class AnalyzeController {

    private static final String SCHEMA_VERSION = "1";

    private final AnalysisService analysisService;

    public AnalyzeController(final AnalysisService analysisService) {
        this.analysisService = analysisService;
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
            @RequestHeader(name = "X-Request-Id", required = false) final String requestId) {
        final AnalysisOptions options = new AnalysisOptions(
                parse(detectors, "detectors", DetectorName.class),
                parse(categories, "categories", Category.class),
                includeLocations);

        final List<FileResult> results = new ArrayList<>();
        for (final MultipartFile file : files) {
            results.add(analyzeOne(file, options));
        }
        return new AnalyzeResponse(requestIdOrNew(requestId), SCHEMA_VERSION, results);
    }

    private FileResult analyzeOne(final MultipartFile file, final AnalysisOptions options) {
        final String name = baseName(file.getOriginalFilename());
        try {
            return analysisService.analyze(name, file.getBytes(), options);
        } catch (IOException e) {
            return FileResult.error(name, "could not read the uploaded file");
        }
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
