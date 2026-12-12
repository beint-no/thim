package no.beint.thim.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Fails on icon files nothing uses. A page draws an icon by name with {@code <ui:icon-NAME/>}, which the compiler's
 * manifest records; code chooses one as {@code Icon.NAME}, which only the compiled classes show. Thim's own renderers
 * name every constant in the {@code <ui:icon>} switch, so classes in the generated package do not count.
 */
@CacheableTask
public abstract class ThimIconUsageCheck extends DefaultTask {
    private static final String MANIFEST_DIRECTORY = "META-INF/thim/icons/";

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getProjectOutputs();

    @OutputFile
    public abstract RegularFileProperty getReportFile();

    @TaskAction
    public void checkUsage() throws IOException {
        var manifests = new ArrayList<Manifest>();
        var classFiles = new ArrayList<Path>();
        for (var output : getProjectOutputs().getFiles()) {
            if (!output.isDirectory()) continue;
            try (var files = Files.walk(output.toPath())) {
                for (var path : files.filter(Files::isRegularFile).sorted().toList()) {
                    var relative = output.toPath().relativize(path).toString().replace('\\', '/');
                    if (path.toString().endsWith(".class")) classFiles.add(path);
                    else if (relative.startsWith(MANIFEST_DIRECTORY) && relative.endsWith(".usage")) manifests.add(Manifest.read(path));
                }
            }
        }

        var chosen = new HashSet<ClassReferences.Member>();
        if (!manifests.isEmpty()) {
            for (var path : classFiles) {
                var references = ClassReferences.read(path);
                if (manifests.stream().anyMatch(manifest -> manifest.owns(references.className()))) continue;
                chosen.addAll(references.fields());
            }
        }

        var failures = new LinkedHashMap<String, List<String>>();
        var report = new StringBuilder();
        for (var manifest : manifests) {
            var unused = manifest.icons().stream()
                    .filter(icon -> !icon.drawnByName()
                            && !(manifest.runtime() && chosen.contains(new ClassReferences.Member(manifest.enumClass(), icon.constant()))))
                    .map(Icon::name)
                    .toList();
            report.append(manifest.enumClass().replace('/', '.')).append('\t').append(manifest.icons().size())
                    .append(" icons\tunused ").append(unused).append('\n');
            if (!unused.isEmpty()) failures.put(manifest.enumClass().replace('/', '.'), unused);
        }
        var reportFile = getReportFile().get().getAsFile().toPath();
        Files.createDirectories(reportFile.getParent());
        Files.writeString(reportFile, report, StandardCharsets.UTF_8);
        if (!failures.isEmpty()) {
            throw new GradleException(failures.entrySet().stream()
                    .map(entry -> "THIM-ICON-UNUSED " + entry.getKey() + ": no template draws " + entry.getValue()
                            + " with <ui:icon-NAME/> and no code chooses them; delete their templates/icons/NAME.svg")
                    .reduce((left, right) -> left + System.lineSeparator() + right)
                    .orElseThrow());
        }
    }

    private record Icon(String name, String constant, boolean drawnByName) {}

    private record Manifest(String enumClass, String generatedPackage, boolean runtime, List<Icon> icons) {
        /** The enum's own class and Thim's generated renderers name every constant without choosing one. */
        boolean owns(String className) {
            return className.equals(enumClass) || className.startsWith(enumClass + "$")
                    || className.startsWith(generatedPackage + "/");
        }

        static Manifest read(Path path) throws IOException {
            var lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            if (lines.isEmpty() || !lines.getFirst().equals("thim-icon-usage\t1")) {
                throw new GradleException("Unsupported Thim icon usage manifest " + path);
            }
            String enumClass = null;
            String generatedPackage = null;
            var runtime = false;
            var icons = new ArrayList<Icon>();
            for (var line : lines.subList(1, lines.size())) {
                if (line.isBlank()) continue;
                var fields = line.split("\t", -1);
                switch (fields[0]) {
                    case "enum" -> enumClass = fields[1];
                    case "generated" -> generatedPackage = fields[1];
                    case "runtime" -> runtime = Boolean.parseBoolean(fields[1]);
                    case "icon" -> icons.add(new Icon(fields[1], fields[2], Boolean.parseBoolean(fields[3])));
                    default -> throw new GradleException("Unknown entry in Thim icon usage manifest " + path + ": " + fields[0]);
                }
            }
            if (enumClass == null || generatedPackage == null) {
                throw new GradleException("Incomplete Thim icon usage manifest " + path);
            }
            return new Manifest(enumClass, generatedPackage, runtime, icons);
        }
    }
}
