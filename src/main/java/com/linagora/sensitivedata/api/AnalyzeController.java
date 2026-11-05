package com.linagora.sensitivedata.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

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
public class AnalyzeController {

    private static final String SCHEMA_VERSION = "1";
    private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    private final AnalysisService analysisService;

    public AnalyzeController(final AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @PostMapping(value = "/v1/analyze", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AnalyzeResponse analyze(
            @RequestPart("files") final List<MultipartFile> files,
            @RequestParam(name = "detectors", required = false) final String detectors,
            @RequestParam(name = "categories", required = false) final String categories,
            @RequestParam(name = "include_locations", defaultValue = "true") final boolean includeLocations,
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
    private static String baseName(final String filename) {
        if (filename == null) {
            return "";
        }
        return filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1);
    }

    private static String requestIdOrNew(final String requestId) {
        if (requestId != null && SAFE_REQUEST_ID.matcher(requestId).matches()) {
            return requestId;
        }
        return UUID.randomUUID().toString();
    }

    /** Comma-separated enum names, case-insensitive; absent or blank means "no restriction". */
    private static <E extends Enum<E>> Set<E> parse(final String value, final String parameter,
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
