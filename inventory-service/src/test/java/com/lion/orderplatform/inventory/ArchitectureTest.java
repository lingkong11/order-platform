package com.lion.orderplatform.inventory;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 架构守护（见 docs/COLA-SPEC.md §1.1）：分层依赖方向与 Executor 命名规则。
 */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.lion.orderplatform.inventory");
    }

    @Test
    @DisplayName("domain 不依赖 Spring / MyBatis / Redis，也不依赖 app / adapter / infrastructure")
    void domainHasNoFrameworkOrOuterLayerDependencies() {
        noClasses().that().resideInAPackage("..inventory.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "org.apache.ibatis..",
                        "com.baomidou..",
                        "..inventory.app..",
                        "..inventory.adapter..",
                        "..inventory.infrastructure..")
                .check(classes);
    }

    @Test
    @DisplayName("adapter 只允许依赖 app（不直接依赖 domain / infrastructure）")
    void adapterOnlyDependsOnApp() {
        noClasses().that().resideInAPackage("..inventory.adapter..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..inventory.domain..",
                        "..inventory.infrastructure..")
                .check(classes);
    }

    @Test
    @DisplayName("app 不依赖 infrastructure，也不直接用 MyBatis / Redis")
    void appDoesNotDependOnInfrastructure() {
        noClasses().that().resideInAPackage("..inventory.app..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..inventory.infrastructure..",
                        "com.baomidou..",
                        "org.apache.ibatis..",
                        "org.springframework.data.redis..")
                .check(classes);
    }

    @Test
    @DisplayName("infrastructure 不依赖 adapter / app")
    void infrastructureDoesNotDependOnOuterLayers() {
        noClasses().that().resideInAPackage("..inventory.infrastructure..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..inventory.adapter..",
                        "..inventory.app..")
                .check(classes);
    }

    @Test
    @DisplayName("命令执行器位于 app.executor.command 且类名以 CmdExe 结尾")
    void commandExecutorsAreNamedCmdExe() {
        classes().that().resideInAPackage("..inventory.app.executor.command..").and().areNotAnonymousClasses()
                .should().haveSimpleNameEndingWith("CmdExe")
                .check(classes);
    }

    @Test
    @DisplayName("查询执行器位于 app.executor.query 且类名以 QryExe 结尾")
    void queryExecutorsAreNamedQryExe() {
        classes().that().resideInAPackage("..inventory.app.executor.query..").and().areNotAnonymousClasses()
                .should().haveSimpleNameEndingWith("QryExe")
                .check(classes);
    }
}
