package no.beint.thim.gradle;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThimSettingsPluginTest {
    @TempDir
    Path project;

    @Test
    void kotlinConsumersCanCompileWithSeparatePluginClasspaths() throws IOException {
        Files.writeString(project.resolve("gradle.properties"), "org.gradle.configuration-cache=true\n");
        var classpath = Arrays.stream(System.getProperty("thim.settingsPluginClasspath").split(File.pathSeparator))
                .map(path -> "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                .collect(Collectors.joining(", "));
        Files.writeString(project.resolve("settings.gradle.kts"), """
                pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
                buildscript { dependencies { classpath(files(%s)) } }
                apply(plugin = "no.beint.thim.settings")
                rootProject.name = "separate-plugin-classpaths"
                include("consumer")
                """.formatted(classpath));
        Files.writeString(project.resolve("build.gradle.kts"), """
                plugins { kotlin("jvm") version "2.5.0" apply false }
                """);
        Files.writeString(project.resolve("gradle.properties"), "kotlin.jvm.target.validation.mode=warning\n");
        Files.createDirectories(project.resolve("consumer/src/main/kotlin"));
        Files.writeString(project.resolve("consumer/build.gradle.kts"), """
                plugins { kotlin("jvm") }
                repositories { mavenCentral() }
                """);
        Files.writeString(project.resolve("consumer/src/main/kotlin/Consumer.kt"), "class Consumer(val message: String)\n");
        var runner = GradleRunner.create().withProjectDir(project.toFile())
                .withArguments(":consumer:classes", "thimMessageUsageCheck", "--isolated-projects", "--stacktrace");

        assertTrue(runner.build().getOutput().contains("BUILD SUCCESSFUL"));
        assertTrue(runner.build().getOutput().contains("Reusing configuration cache"));
        assertTrue(Files.isRegularFile(project.resolve("consumer/build/classes/kotlin/main/Consumer.class")));
    }

    @Test
    void cssParserHandlesOutOfRangeHexEscapesAndEscapedStringNewlines() {
        var parsed = ThimCssUsageCheck.parseCss(".\\ffffff a { color: red; } .\\000000 { color: blue; }");
        assertTrue(parsed.classes().contains("\uFFFDa"));
        assertTrue(parsed.classes().contains("\uFFFD"));

        var important = ThimCssUsageCheck.importantLines("""
                .a {
                    content: "line1\\
                line2";
                    color: red !important;
                }
                """);
        assertEquals(List.of(4), important);

        var tokens = new LinkedHashSet<String>();
        var prefixes = new LinkedHashSet<String>();
        ThimCssUsageCheck.collectLiterals("const s = \"r-row- item- a-b- \\\"quoted\\\" c\"; const u = \"unterminated", tokens, prefixes);
        assertTrue(tokens.contains("r-row-"));
        assertTrue(prefixes.contains("r-row-"));
        assertFalse(prefixes.contains("item-"));
        assertFalse(prefixes.contains("a-b-"));
        assertTrue(tokens.contains("quoted"));
        assertTrue(tokens.contains("unterminated"));
    }
}
