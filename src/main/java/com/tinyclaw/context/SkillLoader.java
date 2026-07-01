package com.tinyclaw.context;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Scans .claw/skills/{@code SKILL.md} recursively and parses YAML-style frontmatter.
 */
public class SkillLoader {
    private static final Logger log = LoggerFactory.getLogger(SkillLoader.class);

    private final Path workDir;

    public SkillLoader(Path workDir) {
        this.workDir = workDir.normalize();
    }

    /**
     * A loaded skill definition.
     */
    public record SkillDef(String name, String description, String content) {}

    /**
     * Load all skills from .claw/skills/ recursively.
     */
    public List<SkillDef> loadSkills() {
        Path skillsDir = workDir.resolve(".claw/skills");
        if (!Files.isDirectory(skillsDir)) {
            return List.of();
        }

        List<SkillDef> skills = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(skillsDir, Integer.MAX_VALUE)) {
            paths.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("SKILL.md"))
                    .forEach(p -> parseSkillFile(p).ifPresent(skills::add));
        } catch (IOException e) {
            log.warn("Failed to walk skills directory: {}", e.getMessage());
        }

        return skills;
    }

    /**
     * Parse a SKILL.md file with optional YAML-style frontmatter:
     * <pre>
     * ---
     * name: skill_name
     * description: Skill description
     * ---
     * Skill content...
     * </pre>
     */
    private java.util.Optional<SkillDef> parseSkillFile(Path path) {
        try {
            String content = Files.readString(path);
            String name = extractDefaultName(path); // default: parent dir name
            String description = "";

            if (content.startsWith("---")) {
                int end = content.indexOf("---", 3);
                if (end != -1) {
                    String frontmatter = content.substring(3, end).trim();
                    content = content.substring(end + 3).trim();

                    for (String line : frontmatter.split("\n")) {
                        line = line.trim();
                        if (line.startsWith("name:")) {
                            name = line.substring(5).trim();
                        } else if (line.startsWith("description:")) {
                            description = line.substring(12).trim();
                        }
                    }
                }
            }

            return java.util.Optional.of(new SkillDef(name, description, content));
        } catch (IOException e) {
            log.warn("Failed to read skill file {}: {}", path, e.getMessage());
            return java.util.Optional.empty();
        }
    }

    /** Extract the parent directory name as the default skill name. */
    private static String extractDefaultName(Path path) {
        Path parent = path.getParent();
        return parent != null ? parent.getFileName().toString() : "Unknown Skill";
    }
}
