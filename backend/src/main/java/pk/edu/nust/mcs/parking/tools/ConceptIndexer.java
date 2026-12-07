package pk.edu.nust.mcs.parking.tools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Scans {@code src/main/java} for {@code // SC:<TAG> - <reason>} annotations and generates
 * {@code docs/JAVA_CONCEPTS.md} with exact file paths, 1-based line numbers, and justifications.
 */
public final class ConceptIndexer {

    /** All 30 Software Construction tags defined in IMPLEMENTATION_PLAN.md §6.2. */
    public static final List<String> REQUIRED_TAGS = List.of(
            "ASSERT",
            "PRECOND",
            "CHECKREP",
            "AF-RI",
            "REP-EXPOSURE",
            "IMMUTABLE",
            "CAST-WIDEN",
            "CAST-NARROW",
            "CAST-UP",
            "CAST-DOWN",
            "CAST-CHECKED",
            "BOXING",
            "PARSE",
            "REUSE",
            "GENERICS",
            "INHERIT",
            "POLY",
            "OVERLOAD",
            "SEALED",
            "ENUM",
            "EQUALS",
            "COMPARE",
            "EXC-CHECKED",
            "EXC-UNCHECKED",
            "TRY-RES",
            "OPTIONAL",
            "STREAMS",
            "CONCURRENCY",
            "ANNOTATION",
            "SPEC"
    );

    private static final Pattern TAG_LINE = Pattern.compile("^\\s*//\\s*SC:([A-Z0-9-]+)\\s*-\\s*(.+)$");

    private ConceptIndexer() {
    }

    /** One indexed occurrence of an {@code // SC:} comment in source code. */
    public record ConceptEntry(String tag, String file, int line, String reason) {
    }

    /**
     * Entry point regenerating {@code docs/JAVA_CONCEPTS.md} from {@code src/main/java}.
     *
     * <p>requires: optional {@code args[0]} source directory and {@code args[1]} output markdown path
     * effects:  scans source files and writes the generated concept index markdown
     */
    public static void main(String[] args) throws IOException {
        Path sourceRoot;
        Path outputFile;
        if (args.length >= 2) {
            sourceRoot = Path.of(args[0]);
            outputFile = Path.of(args[1]);
        } else if (Files.isDirectory(Path.of("src/main/java"))) {
            sourceRoot = Path.of("src/main/java");
            outputFile = Path.of("../docs/JAVA_CONCEPTS.md");
        } else if (Files.isDirectory(Path.of("backend/src/main/java"))) {
            sourceRoot = Path.of("backend/src/main/java");
            outputFile = Path.of("docs/JAVA_CONCEPTS.md");
        } else {
            throw new IllegalStateException("Cannot locate src/main/java from " + Path.of("").toAbsolutePath());
        }

        List<ConceptEntry> entries = generate(sourceRoot, outputFile);
        System.out.println("Indexed " + entries.size() + " concept tags into " + outputFile.normalize());
    }

    /**
     * requires: sourceRoot is an existing directory; outputFile is non-null
     * effects:  scans {@code sourceRoot}, renders markdown, writes {@code outputFile}, and returns entries
     */
    public static List<ConceptEntry> generate(Path sourceRoot, Path outputFile) throws IOException {
        if (sourceRoot == null || !Files.isDirectory(sourceRoot)) {
            throw new IllegalArgumentException("sourceRoot must be an existing directory");
        }
        if (outputFile == null) {
            throw new IllegalArgumentException("outputFile must not be null");
        }
        List<ConceptEntry> entries = scan(sourceRoot);
        String markdown = renderMarkdown(entries);
        Path parent = outputFile.toAbsolutePath().normalize().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(outputFile, markdown, StandardCharsets.UTF_8);
        return entries;
    }

    /**
     * requires: sourceRoot is an existing directory
     * effects:  walks all {@code .java} files under {@code sourceRoot} and returns sorted concept entries
     */
    public static List<ConceptEntry> scan(Path sourceRoot) throws IOException {
        if (sourceRoot == null || !Files.isDirectory(sourceRoot)) {
            throw new IllegalArgumentException("sourceRoot must be an existing directory");
        }
        Path normalizedRoot = sourceRoot.toAbsolutePath().normalize();
        List<Path> javaFiles;
        // SC:TRY-RES - ensures directory walk stream closes deterministically
        try (Stream<Path> walk = Files.walk(normalizedRoot)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .sorted(Comparator.comparing(p -> normalizedRoot.relativize(p).toString().replace('\\', '/')))
                    .toList();
        }

        List<ConceptEntry> entries = new ArrayList<>();
        for (Path file : javaFiles) {
            String relPath = "backend/src/main/java/"
                    + normalizedRoot.relativize(file).toString().replace('\\', '/');
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                Matcher matcher = TAG_LINE.matcher(lines.get(i));
                if (matcher.matches()) {
                    entries.add(new ConceptEntry(
                            matcher.group(1).trim(),
                            relPath,
                            i + 1,
                            matcher.group(2).trim()
                    ));
                }
            }
        }
        entries.sort(Comparator.comparing(ConceptEntry::tag)
                .thenComparing(ConceptEntry::file)
                .thenComparingInt(ConceptEntry::line));
        return List.copyOf(entries);
    }

    /**
     * requires: entries is non-null
     * effects:  renders {@code docs/JAVA_CONCEPTS.md} markdown with coverage summary and full line index
     */
    public static String renderMarkdown(List<ConceptEntry> entries) {
        if (entries == null) {
            throw new IllegalArgumentException("entries must not be null");
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String tag : REQUIRED_TAGS) {
            counts.put(tag, 0);
        }
        for (ConceptEntry entry : entries) {
            counts.merge(entry.tag(), 1, Integer::sum);
        }

        StringBuilder md = new StringBuilder();
        md.append("# Java Software Construction Concept Index\n\n");
        md.append("Generated automatically by `pk.edu.nust.mcs.parking.tools.ConceptIndexer` ");
        md.append("from `// SC:<TAG> - <reason>` comments in `backend/src/main/java`.\n\n");
        md.append("Regenerate from `backend/`:\n\n");
        md.append("```powershell\n");
        md.append(".\\mvnw.cmd -q compile\n");
        md.append("java -cp target\\classes pk.edu.nust.mcs.parking.tools.ConceptIndexer\n");
        md.append("```\n\n");

        long coveredRequired = REQUIRED_TAGS.stream()
                .filter(tag -> counts.getOrDefault(tag, 0) > 0)
                .count();
        md.append("**Required §6.2 tags covered:** ").append(coveredRequired)
                .append(" / ").append(REQUIRED_TAGS.size())
                .append(" (**Total indexed occurrences:** ").append(entries.size()).append(")\n\n");

        md.append("## Concept Tag Summary (§6.2)\n\n");
        md.append("| Tag | Occurrences | Status |\n");
        md.append("|---|---:|---|\n");
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            String status = entry.getValue() > 0 ? "COVERED" : "MISSING";
            md.append("| `").append(entry.getKey()).append("` | ")
                    .append(entry.getValue()).append(" | ").append(status).append(" |\n");
        }

        md.append("\n## Indexed Source Locations\n\n");
        md.append("| Tag | File | Line | Reason |\n");
        md.append("|---|---|---:|---|\n");
        for (ConceptEntry entry : entries) {
            md.append("| `").append(entry.tag()).append("` | `")
                    .append(entry.file()).append("` | ")
                    .append(entry.line()).append(" | ")
                    .append(escapeMarkdownCell(entry.reason())).append(" |\n");
        }
        return md.toString();
    }

    private static String escapeMarkdownCell(String value) {
        return value.replace("|", "\\|");
    }
}
