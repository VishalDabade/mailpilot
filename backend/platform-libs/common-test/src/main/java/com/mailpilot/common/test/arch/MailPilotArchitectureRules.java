package com.mailpilot.common.test.arch;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Rules every MailPilot service follows. In each service:
 *
 * <pre>
 * &#64;AnalyzeClasses(packages = "com.mailpilot.identity", importOptions = ImportOption.DoNotIncludeTests.class)
 * class ArchitectureTest {
 *     &#64;ArchTest static final ArchTests mailpilot = ArchTests.in(MailPilotArchitectureRules.class);
 *     &#64;ArchTest static final ArchRule ownCode = MailPilotArchitectureRules.onlyOwnServiceCode("identity");
 * }
 * </pre>
 *
 * Layers (package names): {@code api} → {@code application} → {@code domain}; {@code infrastructure}
 * implements technical concerns and is used by nobody but Spring.
 */
public final class MailPilotArchitectureRules {

    @ArchTest
    public static final ArchRule LAYERS = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .optionalLayer("Api")
            .definedBy("..api..")
            .optionalLayer("Application")
            .definedBy("..application..")
            .optionalLayer("Domain")
            .definedBy("..domain..")
            .optionalLayer("Infrastructure")
            .definedBy("..infrastructure..")
            .whereLayer("Api")
            .mayNotBeAccessedByAnyLayer()
            .whereLayer("Application")
            .mayOnlyBeAccessedByLayers("Api", "Infrastructure")
            .whereLayer("Domain")
            .mayOnlyBeAccessedByLayers("Application", "Infrastructure")
            .whereLayer("Infrastructure")
            .mayNotBeAccessedByAnyLayer();

    @ArchTest
    public static final ArchRule NO_FIELD_INJECTION = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    @ArchTest
    public static final ArchRule NO_JAVA_UTIL_LOGGING = NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;

    @ArchTest
    public static final ArchRule NO_STANDARD_STREAMS = NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

    /**
     * A service uses only its own code and the shared libraries, never another service's classes. Together with
     * the table-name prefixes (coding standards 6.1) this keeps services apart although they share one database.
     */
    public static ArchRule onlyOwnServiceCode(String service) {
        return noClasses()
                .that()
                .resideInAPackage("com.mailpilot." + service + "..")
                .should()
                .dependOnClassesThat(resideInAPackage("com.mailpilot..")
                        .and(not(resideInAPackage("com.mailpilot." + service + "..")))
                        .and(not(resideInAPackage("com.mailpilot.common.."))))
                .because("services share data only through APIs and events, not code or tables");
    }

    private MailPilotArchitectureRules() {}
}
