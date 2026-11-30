package com.pintland.log.server.db;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Guards the "nothing is ever hard-deleted" rule: the only SQL DELETE or DROP in the plugin
 * must sit between the PURGE-BEGIN and PURGE-END markers in LogRepository.purge.
 */
class PurgeOnlyDeleteTest {

    private static final Pattern DESTRUCTIVE = Pattern.compile("\\b(DELETE\\s+FROM|DROP\\s+TABLE|TRUNCATE)\\b",
            Pattern.CASE_INSENSITIVE);

    @Test
    void onlyPurgeDeletes() throws IOException {
        Path src = Path.of("src/main/java");
        List<String> offenders = new ArrayList<>();
        int allowed = 0;
        try (Stream<Path> files = Files.walk(src)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                boolean inPurge = false;
                List<String> lines = Files.readAllLines(f);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (line.contains("PURGE-BEGIN")) {
                        inPurge = true;
                    } else if (line.contains("PURGE-END")) {
                        inPurge = false;
                    } else if (DESTRUCTIVE.matcher(line).find()) {
                        if (inPurge && f.getFileName().toString().equals("LogRepository.java")) {
                            allowed++;
                        } else {
                            offenders.add(src.relativize(f) + ":" + (i + 1) + "  " + line.trim());
                        }
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), "Destructive SQL outside purge:\n" + String.join("\n", offenders));
        assertTrue(allowed > 0, "purge markers missing, so the test is not checking anything");
    }
}
