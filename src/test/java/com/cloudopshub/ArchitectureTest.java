package com.cloudopshub;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Guards package boundaries written in {@code AGENTS.md}. A cross-domain mapper import compiles
 * fine and still breaks the contract, so these are checked separately from feature tests.
 * Test sources are excluded: integration tests legitimately seed data through several domains.
 */
class ArchitectureTest {
	private static final JavaClasses MAIN = new ClassFileImporter()
			.withImportOption(new ImportOption.DoNotIncludeTests())
			.importPackages("com.cloudopshub");
	private static final List<String> DOMAINS = List.of(
			"identity", "tenant", "cloudaccount", "inventory", "sync", "audit");
	private static final Path MAIN_SOURCES = Path.of("src/main/java/com/cloudopshub");

	@Test
	void controllersNeverUseMappersDirectly() {
		noClasses().that().resideInAPackage("..controller..")
				.should().dependOnClassesThat().resideInAPackage("..mapper..")
				.check(MAIN);
	}

	@Test
	void servicesNeverDependOnControllers() {
		noClasses().that().resideInAPackage("..service..")
				.should().dependOnClassesThat().resideInAPackage("..controller..")
				.check(MAIN);
	}

	@Test
	void commonInfrastructureDoesNotDependOnBusinessDomains() {
		for (String domain : DOMAINS) {
			noClasses().that().resideInAPackage("com.cloudopshub.common..")
					.should().dependOnClassesThat().resideInAPackage("com.cloudopshub." + domain + "..")
					.check(MAIN);
		}
	}

	@Test
	void domainsDoNotAccessOtherDomainsMappers() {
		for (String owner : DOMAINS) {
			for (String consumer : DOMAINS) {
				if (owner.equals(consumer)) {
					continue;
				}
				noClasses().that().resideInAPackage("com.cloudopshub." + consumer + "..")
						.and().resideInAPackage("..service..")
						.should().dependOnClassesThat().resideInAPackage("com.cloudopshub." + owner + ".mapper..")
						.check(MAIN);
			}
		}
	}

	@Test
	void errorResponsesUseTheSingleSharedType() {
		long apiErrorCopies = 0;
		long errorResponses = 0;
		for (var type : MAIN) {
			if ("ApiError".equals(type.getSimpleName())) {
				apiErrorCopies++;
			}
			if ("ApiErrorResponse".equals(type.getSimpleName())
					&& "com.cloudopshub.common.web".equals(type.getPackageName())) {
				errorResponses++;
			}
		}
		assertThat(apiErrorCopies).as("private ApiError record copies").isZero();
		assertThat(errorResponses).as("shared ApiErrorResponse in common.web").isEqualTo(1);
	}

	@Test
	void controllersDoNotDeclareTheirOwnIdParsingRule() throws IOException {
		List<String> violations = new ArrayList<>();
		try (var files = Files.walk(MAIN_SOURCES)) {
			for (Path file : files.filter(Files::isRegularFile)
					.filter(path -> path.toString().contains("controller"))
					.filter(path -> path.toString().endsWith(".java")).toList()) {
				String source = Files.readString(file, StandardCharsets.UTF_8);
				if (source.contains("[0-9]+\"") || source.contains("[1-9][0-9]")) {
					violations.add(MAIN_SOURCES.relativize(file).toString());
				}
			}
		}
		assertThat(violations).as("controllers declaring their own ID pattern").isEmpty();
	}
}
