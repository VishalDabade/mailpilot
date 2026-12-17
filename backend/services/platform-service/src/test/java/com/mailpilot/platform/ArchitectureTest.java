package com.mailpilot.platform;

import com.mailpilot.common.test.arch.MailPilotArchitectureRules;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

/** Shared MailPilot rules, plus: platform-service uses no other service's code. */
@AnalyzeClasses(packages = "com.mailpilot.platform", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchTests MAILPILOT = ArchTests.in(MailPilotArchitectureRules.class);

    @ArchTest
    static final ArchRule OWN_CODE = MailPilotArchitectureRules.onlyOwnServiceCode("platform");
}
