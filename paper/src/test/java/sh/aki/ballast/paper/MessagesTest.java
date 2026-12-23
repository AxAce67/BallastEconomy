package sh.aki.ballast.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class MessagesTest {

    /** Keys in file order; Properties would quietly keep only the last of two equal keys. */
    private static List<String> keys(String lang) throws Exception {
        List<String> out = new ArrayList<>();
        try (InputStream in = MessagesTest.class.getResourceAsStream("/lang/" + lang + ".properties");
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                int eq = line.indexOf('=');
                if (eq > 0 && !line.startsWith("#") && !line.startsWith(" ")) {
                    out.add(line.substring(0, eq).trim());
                }
            }
        }
        return out;
    }

    @Test
    void noKeyIsWrittenTwice() throws Exception {
        for (String lang : Messages.LANGUAGES) {
            Set<String> seen = new HashSet<>();
            List<String> twice = keys(lang).stream().filter(k -> !seen.add(k)).toList();
            assertTrue(twice.isEmpty(), lang + " has these twice: " + twice);
        }
    }

    @Test
    void everyPatternInTheJobsHasAName() throws Exception {
        try (InputStream in = MessagesTest.class.getResourceAsStream("/jobs.yml")) {
            List<String> patterns = Pattern.compile("\"([a-z_]*\\*[a-z_]*)\":").matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .results().map(m -> m.group(1)).filter(p -> !p.equals("*")).toList();
            assertTrue(patterns.contains("*_log"));
            List<String> names = keys("en");
            assertEquals(List.of(), patterns.stream().filter(p -> !names.contains("jobs.target." + p)).toList());
        }
    }

    @Test
    void everyLanguageHasTheSameKeys() throws Exception {
        assertEquals(new TreeSet<>(keys("en")), new TreeSet<>(keys("ja")));
    }
}
