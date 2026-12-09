package com.v1.paymenthub.architecture;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.v1.paymenthub")
class HexagonalArchitectureTest {

    @ArchTest
    static final ArchRule domainDoesNotDependOnFrameworks =
            noClasses().that().resideInAPackage("..domain..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..application..", "..adapter..",
                            "org.springframework..", "jakarta..", "org.apache.camel..");

    @ArchTest
    static final ArchRule applicationDoesNotDependOnAdaptersOrFrameworks =
            noClasses().that().resideInAPackage("..application..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..adapter..", "org.springframework..", "jakarta..", "org.apache.camel..");
}
