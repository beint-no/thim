package no.beint.thim.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.nio.file.Files;
import java.util.stream.Stream;

@CacheableTask
public abstract class ThimCssRuntimeClasses extends DefaultTask {
    @Input
    public abstract ListProperty<String> getClasses();

    /** The module's templates/icons/*.svg: Thim draws each with class="icon", which no source file spells out. */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getIconFiles();

    @OutputFile
    public abstract RegularFileProperty getOutputFile();

    @TaskAction
    public void writeClasses() throws IOException {
        var output = getOutputFile().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        var icon = getIconFiles().isEmpty() ? Stream.<String>empty() : Stream.of("icon");
        Files.write(output, Stream.concat(getClasses().get().stream(), icon).distinct().sorted().toList());
    }
}
