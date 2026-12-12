package no.beint.thim.gradle;

import com.google.devtools.ksp.gradle.KspAATask;
import com.google.devtools.ksp.gradle.KspExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.api.artifacts.component.ProjectComponentIdentifier;
import org.gradle.api.file.Directory;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.RegularFile;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.language.base.plugins.LifecycleBasePlugin;
import org.gradle.language.jvm.tasks.ProcessResources;

import javax.lang.model.SourceVersion;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

public final class ThimPlugin implements Plugin<Project> {
    private static final Properties TOOL_VERSIONS = toolVersions();
    private static final String KSP_VERSION = TOOL_VERSIONS.getProperty("ksp");
    private static final String KOTLIN_VERSION = TOOL_VERSIONS.getProperty("kotlin");
    private static final String MESSAGE_USAGE_TASK = "thimMessageUsageCheck";
    private static final String ICON_USAGE_TASK = "thimIconUsageCheck";
    private static final String CSS_USAGE_TASK = "thimCssUsageCheck";
    private static final String ID_REFERENCE_TASK = "thimIdReferenceCheck";
    private static final Spec<ComponentIdentifier> PROJECT_COMPONENT_ONLY =
            ProjectComponentIdentifier.class::isInstance;

    @Override
    public void apply(Project project) {
        if (!project.getPlugins().hasPlugin(ThimUsagePlugin.class)) {
            throw new GradleException("Apply no.beint.thim.settings in settings.gradle(.kts) before applying no.beint.thim");
        }
        var extension = project.getExtensions().create("thim", ThimExtension.class);
        extension.getTemplates().convention(project.getLayout().getProjectDirectory().dir("src/main/resources/templates"));
        extension.getMessages().convention(project.getLayout().getProjectDirectory().dir("src/main/resources/i18n"));
        extension.getDefaultLocale().convention("en");
        extension.getSupportedLocales().convention(java.util.List.of());
        extension.getGeneratedPackage().convention(project.provider(() -> generatedPackage(project)));
        extension.getRegistryName().convention("ThimTemplates");
        extension.getModelPackages().convention(project.provider(() -> java.util.List.of(defaultModelPackage(project))));
        extension.getStrictTemplates().convention(true);
        extension.getFailOnUnusedMessages().convention(true);
        extension.getFailOnUnusedFragments().convention(true);
        extension.getValidateRoutes().convention(true);
        extension.getGenerateRoutes().convention(false);
        extension.getRoutesName().convention(extension.getRegistryName().map(name ->
                name.endsWith("Templates") ? name.substring(0, name.length() - "Templates".length()) + "Routes" : name + "Routes"));
        extension.getGenerateMessages().convention(true);
        extension.getMessagesName().convention(extension.getRegistryName().map(name ->
                name.endsWith("Templates") ? name.substring(0, name.length() - "Templates".length()) + "Messages" : name + "Messages"));
        extension.getTrustedPaths().convention(java.util.List.of());
        extension.getStrictModels().convention(true);
        extension.getForbiddenModelAnnotations().convention(java.util.List.of(
                "jakarta.persistence.Entity", "jakarta.persistence.Embeddable", "jakarta.persistence.MappedSuperclass",
                "javax.persistence.Entity", "javax.persistence.Embeddable", "javax.persistence.MappedSuperclass"));
        extension.getCss().convention(project.getLayout().getProjectDirectory().dir("src/main/resources/static"));
        extension.getFailOnUnusedCss().convention(true);
        extension.getRuntimeCssClasses().convention(java.util.List.of("htmx-request", "htmx-indicator"));
        extension.getRuntimeIds().convention(java.util.List.of());
        extension.getFailOnUnusedCssVariables().convention(true);
        extension.getIgnoredCssVariablePrefixes().convention(ThimCssUsageCheck.DEFAULT_IGNORED_CSS_VARIABLE_PREFIXES);
        extension.getCheckedCssClassPrefixes().convention(java.util.List.of());
        extension.getFailOnUnstyledCss().convention(true);
        extension.getFailOnBrokenIdReferences().convention(true);

        ThimUsagePlugin.configureCss(project, extension);
        var cssUsageCheck = ":" + CSS_USAGE_TASK;
        var idReferenceCheck = ":" + ID_REFERENCE_TASK;
        var externalRoutesLocation = project.getLayout().getBuildDirectory().file("thim/external-routes.tsv");
        var extractExternalRoutes = project.getTasks().register("thimExtractExternalRoutes", ThimExtractExternalRoutes.class, task -> {
            task.setGroup("build");
            task.setDescription("Extracts Spring MVC routes from sibling project classes");
            task.getOutputFile().set(externalRoutesLocation);
        });

        project.getPluginManager().withPlugin("org.jetbrains.kotlin.jvm", ignored ->
                configureKotlinProject(project, extension, cssUsageCheck, idReferenceCheck, extractExternalRoutes, externalRoutesLocation));
        project.getPluginManager().withPlugin("java", ignored -> {
            var compileClasspath = project.getConfigurations().named(JavaPlugin.COMPILE_CLASSPATH_CONFIGURATION_NAME);
            var runtimeClasspath = project.getConfigurations().named(JavaPlugin.RUNTIME_CLASSPATH_CONFIGURATION_NAME);
            extractExternalRoutes.configure(task -> {
                task.getProjectClasses().from(compileClasspath.map(ThimPlugin::projectArtifactFiles));
                task.getProjectClasses().from(runtimeClasspath.map(ThimPlugin::projectArtifactFiles));
            });
            configureRuntimeDependencies(project);
            configureResourceFiltering(project, extension);
            project.afterEvaluate(evaluated -> {
                if (!project.getPluginManager().hasPlugin("org.jetbrains.kotlin.jvm")) {
                    configureJavaProject(project, extension, cssUsageCheck, idReferenceCheck, extractExternalRoutes);
                }
            });
        });
    }

    private static FileCollection projectArtifactFiles(Configuration configuration) {
        return configuration.getIncoming().artifactView(view -> {
            view.setLenient(true);
            view.componentFilter(PROJECT_COMPONENT_ONLY);
        }).getFiles();
    }

    private void configureKotlinProject(
            Project project,
            ThimExtension extension,
            String cssUsageCheck,
            String idReferenceCheck,
            TaskProvider<ThimExtractExternalRoutes> extractExternalRoutes,
            Provider<RegularFile> externalRoutesLocation
    ) {
        project.getPluginManager().apply("com.google.devtools.ksp");
        var version = implementationVersion(project);
        project.getDependencies().add("ksp", "no.beint.thim:compiler:" + version);

        var externalRoutesFile = extractExternalRoutes.flatMap(ThimExtractExternalRoutes::getOutputFile);
        var ksp = project.getExtensions().getByType(KspExtension.class);
        ksp.arg("thim.templates", extension.getTemplates().map(directory -> directory.getAsFile().getAbsolutePath()));
        ksp.arg("thim.messages", extension.getMessages().map(directory -> directory.getAsFile().getAbsolutePath()));
        ksp.arg("thim.defaultLocale", extension.getDefaultLocale());
        ksp.arg("thim.supportedLocales", extension.getSupportedLocales().map(locales -> String.join(",", locales)));
        ksp.arg("thim.package", extension.getGeneratedPackage());
        ksp.arg("thim.registry", extension.getRegistryName());
        ksp.arg("thim.modelPackages", extension.getModelPackages().map(packages -> String.join(",", packages)));
        ksp.arg("thim.strictTemplates", extension.getStrictTemplates().map(String::valueOf));
        ksp.arg("thim.failOnUnusedMessages", extension.getFailOnUnusedMessages().map(String::valueOf));
        ksp.arg("thim.failOnUnusedFragments", extension.getFailOnUnusedFragments().map(String::valueOf));
        ksp.arg("thim.validateRoutes", extension.getValidateRoutes().map(String::valueOf));
        ksp.arg("thim.generateRoutes", extension.getGenerateRoutes().map(String::valueOf));
        ksp.arg("thim.routesName", extension.getRoutesName());
        ksp.arg("thim.generateMessages", extension.getGenerateMessages().map(String::valueOf));
        ksp.arg("thim.messagesName", extension.getMessagesName());
        ksp.arg("thim.catalogId", extension.getMessages().map(directory -> catalogId(project, directory.getAsFile())));
        ksp.arg("thim.trustedPaths", extension.getTrustedPaths().map(paths -> String.join(",", paths)));
        ksp.arg("thim.strictModels", extension.getStrictModels().map(String::valueOf));
        ksp.arg("thim.forbiddenModelAnnotations", extension.getForbiddenModelAnnotations().map(names -> String.join(",", names)));
        ksp.arg("thim.externalRoutes", externalRoutesLocation.map(file -> file.getAsFile().getAbsolutePath()));

        var kspKotlinTasks = project.getTasks().withType(KspAATask.class)
                .matching(task -> task.getName().equals("kspKotlin"));
        kspKotlinTasks.configureEach(task -> {
            task.getInputs().files(extension.getTemplates().map(directory -> htmlFiles(project, directory.getAsFile())))
                    .withPropertyName("thimTemplates")
                    .withPathSensitivity(PathSensitivity.RELATIVE);
            task.getInputs().files(extension.getMessages().map(directory -> allFiles(project, directory.getAsFile())))
                    .withPropertyName("thimMessages")
                    .withPathSensitivity(PathSensitivity.RELATIVE);
            task.getInputs().file(externalRoutesFile)
                    .withPropertyName("thimExternalRoutes")
                    .withPathSensitivity(PathSensitivity.NONE);
        });

        var projectDirectory = project.getLayout().getProjectDirectory().getAsFile().toPath();
        // KSP initializes cache options after Kotlin finalizes its compilations.
        project.afterEvaluate(evaluated -> kspKotlinTasks.configureEach(task ->
                task.getKspConfig().getApOptions().putAll(task.getKspConfig().getProcessorOptions().map(options -> {
                    var paths = new java.util.LinkedHashMap<String, String>();
                    for (var key : List.of("thim.templates", "thim.messages", "thim.externalRoutes")) {
                        var value = options.get(key);
                        if (value == null) continue;
                        var path = new File(value).toPath();
                        paths.put(key, (path.isAbsolute() ? projectDirectory.relativize(path) : path)
                                .toString().replace(File.separatorChar, '/'));
                    }
                    return paths;
                }))));
        var messageUsageCheck = ":" + MESSAGE_USAGE_TASK;
        var iconUsageCheck = ":" + ICON_USAGE_TASK;
        project.getTasks().register("thimCheck", task -> {
            task.setGroup("verification");
            task.setDescription("Validates Thim templates with the production compiler");
            task.dependsOn(kspKotlinTasks, messageUsageCheck, iconUsageCheck, cssUsageCheck, idReferenceCheck);
        });
        project.getTasks().named(LifecycleBasePlugin.CHECK_TASK_NAME).configure(task ->
                task.dependsOn(messageUsageCheck, iconUsageCheck, cssUsageCheck, idReferenceCheck));

        var generatedResources = project.getLayout().getBuildDirectory().dir("generated/ksp/main/resources");
        project.getTasks().matching(task -> task.getName().equals("bootRun")).configureEach(task -> {
            task.dependsOn("kspKotlin");
            if (task instanceof JavaExec javaExec) {
                javaExec.classpath(generatedResources);
            }
        });
    }

    private void configureJavaProject(
            Project project,
            ThimExtension extension,
            String cssUsageCheck,
            String idReferenceCheck,
            TaskProvider<ThimExtractExternalRoutes> extractExternalRoutes
    ) {
        if (extension.getGenerateRoutes().get()) {
            throw new GradleException("Thim route builders currently require the Kotlin JVM plugin");
        }
        var version = implementationVersion(project);

        var runner = dependencyConfiguration(project, "thimCompilerRuntime");
        project.getDependencies().add(runner.getName(), "com.google.devtools.ksp:symbol-processing-aa-embeddable:" + KSP_VERSION);
        project.getDependencies().add(runner.getName(), "com.google.devtools.ksp:symbol-processing-common-deps:" + KSP_VERSION);
        project.getDependencies().add(runner.getName(), "com.google.devtools.ksp:symbol-processing-api:" + KSP_VERSION);
        project.getDependencies().add(runner.getName(), "org.jetbrains.kotlin:kotlin-stdlib:" + KOTLIN_VERSION);
        project.getDependencies().add(runner.getName(), "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.11.0");

        var processor = dependencyConfiguration(project, "thimProcessor");
        project.getDependencies().add(processor.getName(), "no.beint.thim:compiler:" + version);

        var sourceSets = project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets();
        var main = sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        var modelSourceDirectories = new ArrayList<>(main.getJava().getSrcDirs());
        var generatedBase = project.getLayout().getBuildDirectory().dir("generated/thim/main");
        var externalRoutesFile = extractExternalRoutes.flatMap(ThimExtractExternalRoutes::getOutputFile);
        var compileThim = project.getTasks().register("compileThim", ThimCompile.class, task -> {
            task.setGroup("build");
            task.setDescription("Compiles typed HTML templates into Java renderers");
            configureThimTask(project, extension, main, modelSourceDirectories, runner, processor, task, generatedBase, "main", externalRoutesFile);
        });
        var checkBase = project.getLayout().getBuildDirectory().dir("generated/thim/check");
        var messageUsageCheck = ":" + MESSAGE_USAGE_TASK;
        var iconUsageCheck = ":" + ICON_USAGE_TASK;
        project.getTasks().register("thimCheck", ThimCompile.class, task -> {
            task.setGroup("verification");
            task.setDescription("Validates Thim templates with the production compiler");
            configureThimTask(project, extension, main, modelSourceDirectories, runner, processor, task, checkBase, "check", externalRoutesFile);
            task.dependsOn(messageUsageCheck, iconUsageCheck, cssUsageCheck, idReferenceCheck);
        });
        project.getTasks().named(LifecycleBasePlugin.CHECK_TASK_NAME).configure(task ->
                task.dependsOn(messageUsageCheck, iconUsageCheck, cssUsageCheck, idReferenceCheck));

        main.getJava().srcDir(compileThim.flatMap(ThimCompile::getJavaOutput));
        main.getResources().srcDir(compileThim.flatMap(ThimCompile::getResourceOutput));

        project.getTasks().named(JavaPlugin.COMPILE_JAVA_TASK_NAME).configure(task -> task.dependsOn(compileThim));
        project.getTasks().named(JavaPlugin.PROCESS_RESOURCES_TASK_NAME).configure(task -> task.dependsOn(compileThim));
    }

    private void configureThimTask(
            Project project,
            ThimExtension extension,
            SourceSet main,
            List<File> modelSourceDirectories,
            Configuration runner,
            Configuration processor,
            ThimCompile task,
            Provider<Directory> generatedBase,
            String purpose,
            Provider<RegularFile> externalRoutesFile
    ) {
        task.getModelSources().from(modelSourceDirectories);
        task.getTemplates().set(extension.getTemplates());
        task.getMessages().set(extension.getMessages());
        task.getDefaultLocale().set(extension.getDefaultLocale());
        task.getSupportedLocales().set(extension.getSupportedLocales());
        task.getRunnerClasspath().from(runner);
        task.getProcessorClasspath().from(processor);
        task.getLibraries().from(main.getCompileClasspath());
        task.getGeneratedPackage().set(extension.getGeneratedPackage());
        task.getRegistryName().set(extension.getRegistryName());
        task.getModelPackages().set(extension.getModelPackages());
        task.getStrictTemplates().set(extension.getStrictTemplates());
        task.getFailOnUnusedMessages().set(extension.getFailOnUnusedMessages());
        task.getFailOnUnusedFragments().set(extension.getFailOnUnusedFragments());
        task.getValidateRoutes().set(extension.getValidateRoutes());
        task.getGenerateMessages().set(extension.getGenerateMessages());
        task.getMessagesName().set(extension.getMessagesName());
        task.getCatalogId().set(extension.getMessages().map(directory -> catalogId(project, directory.getAsFile())));
        task.getTrustedPaths().set(extension.getTrustedPaths());
        task.getStrictModels().set(extension.getStrictModels());
        task.getForbiddenModelAnnotations().set(extension.getForbiddenModelAnnotations());
        task.getExternalRoutes().set(externalRoutesFile);
        task.getModuleName().set(project.getName() + "-" + purpose);
        task.getJdkHome().set(System.getProperty("java.home"));
        task.getProjectBase().set(project.getLayout().getProjectDirectory());
        task.getOutputBase().set(generatedBase);
        task.getJavaOutput().set(generatedBase.map(directory -> directory.dir("java")));
        task.getKotlinOutput().set(generatedBase.map(directory -> directory.dir("kotlin")));
        task.getResourceOutput().set(generatedBase.map(directory -> directory.dir("resources")));
        task.getClassOutput().set(generatedBase.map(directory -> directory.dir("classes")));
        task.getCaches().set(project.getLayout().getBuildDirectory().dir("thim/" + purpose + "/caches"));
        task.getReportFile().set(project.getLayout().getBuildDirectory().file("reports/thim/" + purpose + ".json"));
        task.getEmptyKotlinSources().set(project.getLayout().getBuildDirectory().dir("thim/" + purpose + "/empty-kotlin"));
    }

    private Configuration dependencyConfiguration(Project project, String name) {
        var configuration = project.getConfigurations().create(name);
        configuration.setCanBeConsumed(false);
        configuration.setCanBeResolved(true);
        return configuration;
    }

    private void configureRuntimeDependencies(Project project) {
        var version = implementationVersion(project);
        project.getDependencies().add("implementation", "no.beint.thim:runtime:" + version);
        project.getPluginManager().withPlugin("org.springframework.boot", ignored ->
                project.getDependencies().add("implementation", "no.beint.thim:spring:" + version));
    }

    private String implementationVersion(Project project) {
        var version = ThimPlugin.class.getPackage().getImplementationVersion();
        return version == null ? project.getVersion().toString() : version;
    }

    private FileTree htmlFiles(Project project, java.io.File directory) {
        return project.fileTree(directory, files -> files.include("**/*.html", "icons/*.svg"));
    }

    private FileTree allFiles(Project project, java.io.File directory) {
        return project.fileTree(directory);
    }

    private void configureResourceFiltering(Project project, ThimExtension extension) {
        var messages = extension.getMessages();
        var templates = extension.getTemplates();
        var strictTemplates = extension.getStrictTemplates();
        project.afterEvaluate(evaluated -> {
            var messagesPath = messages.get().getAsFile().toPath().toAbsolutePath().normalize();
            var templatesPath = templates.get().getAsFile().toPath().toAbsolutePath().normalize();
            var excludeTemplates = strictTemplates.get();
            evaluated.getTasks().named(JavaPlugin.PROCESS_RESOURCES_TASK_NAME, ProcessResources.class).configure(task ->
                    task.exclude(element -> {
                        var file = element.getFile().toPath().toAbsolutePath().normalize();
                        if (file.startsWith(messagesPath)) {
                            return true;
                        }
                        return excludeTemplates && file.startsWith(templatesPath);
                    })
            );
        });
    }

    private String catalogId(Project project, File directory) {
        var root = project.getIsolated().getRootProject();
        var relative = root.getProjectDirectory().getAsFile().toPath().relativize(directory.toPath())
                .toString().replace(File.separatorChar, '/');
        return root.getName() + "/" + relative;
    }

    private String generatedPackage(Project project) {
        var group = project.getGroup().toString();
        var prefix = group.matches("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*") ? group + "." : "";
        var projectPath = project.getPath().replaceFirst("^:", "").replace(':', '.');
        if (projectPath.isEmpty()) {
            projectPath = project.getName();
        }
        var identifiers = projectPath.split("\\.");
        var packageName = new StringBuilder(prefix);
        for (var identifier : identifiers) {
            if (!packageName.isEmpty() && packageName.charAt(packageName.length() - 1) != '.') {
                packageName.append('.');
            }
            packageName.append(javaIdentifier(identifier));
        }
        return packageName.append(".thim.generated").toString();
    }

    private String defaultModelPackage(Project project) {
        var group = project.getGroup().toString();
        return group.matches("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*") ? group + ".page" : "page";
    }

    private String javaIdentifier(String value) {
        var output = new StringBuilder(value.length());
        value.toLowerCase(Locale.ROOT).codePoints().forEach(character -> {
            if (Character.isJavaIdentifierPart(character)) {
                output.appendCodePoint(character);
            } else {
                output.append('_');
            }
        });
        if (output.isEmpty() || !Character.isJavaIdentifierStart(output.codePointAt(0)) || SourceVersion.isKeyword(output)) {
            output.insert(0, '_');
        }
        return output.toString();
    }

    private static Properties toolVersions() {
        var versions = new Properties();
        try (var input = ThimPlugin.class.getResourceAsStream("tool-versions.properties")) {
            if (input == null) throw new IllegalStateException("Missing generated Thim tool versions");
            versions.load(input);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read generated Thim tool versions", exception);
        }
        return versions;
    }
}
