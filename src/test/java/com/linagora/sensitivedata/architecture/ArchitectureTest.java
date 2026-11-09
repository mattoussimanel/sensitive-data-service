package com.linagora.sensitivedata.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;

/**
 * The structure of the code, checked on every build: if someone makes the domain depend on the web
 * layer, or a detector call a controller, the build fails.
 *
 * <p>Known compromise, not a rule: {@code analysis} returns the DTO {@code api.dto.FileResult}.
 */
@AnalyzeClasses(packages = "com.linagora.sensitivedata", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule theDomainDependsOnNothingOfTheApplication = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("..api..", "..analysis..", "..detection..",
                    "..extraction..", "..scoring..", "..redaction..", "..config..");

    @ArchTest
    static final ArchRule theBuildingBlocksDoNotKnowTheWebOrTheOrchestration = noClasses()
            .that().resideInAnyPackage("..detection..", "..extraction..", "..scoring..", "..redaction..")
            .should().dependOnClassesThat().resideInAnyPackage("..api..", "..analysis..");

    @ArchTest
    static final ArchRule detectorsDoNotDependOnEachOther = noClasses()
            .that().resideInAPackage("..detection.rules..")
            .should().dependOnClassesThat().resideInAnyPackage("..detection.llm..", "..detection.ner..");

    @ArchTest
    static final ArchRule controllersLiveInTheApiPackage = classes()
            .that().areAnnotatedWith(RestController.class)
            .should().resideInAPackage("..api..");

    @ArchTest
    static final ArchRule noFieldInjection = noFields().should().beAnnotatedWith(Autowired.class);

    @ArchTest
    static final ArchRule noPrintToTheConsole = GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
}
