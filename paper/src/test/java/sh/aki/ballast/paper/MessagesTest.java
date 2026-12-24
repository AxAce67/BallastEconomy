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
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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

    /** The console shows a command it cannot click, and no marks that its font may lack. */
    @Test
    void buttonsCarryTheirCommand() {
        String text = "<ok>Asked <who>  <button:'/trade accept <who>':'Accept'>";
        Component c = Messages.render(true, "", "", text, Placeholder.unparsed("who", "Alice"));
        assertEquals("✔ Asked Alice  [Accept]", PlainTextComponentSerializer.plainText().serialize(c));
        assertTrue(c.toString().contains("/trade accept Alice"), c.toString());
        assertEquals("Asked Alice  (/trade accept Alice)", PlainTextComponentSerializer.plainText()
                .serialize(Messages.render(false, "", "", text, Placeholder.unparsed("who", "Alice"))));
    }

    @Test
    void everyMessageParses() throws Exception {
        Pattern left = Pattern.compile("</?(ok|warn|no|info|row|cmd|suggest|button|fill|gray|dark_gray|white|green|red|yellow"
                + "|gold|aqua|b|st|newline)\\b");
        for (String lang : Messages.LANGUAGES) {
            Properties p = new Properties();
            try (InputStream in = MessagesTest.class.getResourceAsStream("/lang/" + lang + ".properties")) {
                p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            for (String key : p.stringPropertyNames()) {
                String text = PlainTextComponentSerializer.plainText()
                        .serialize(Messages.render(true, "", "", p.getProperty(key)));
                assertTrue(!left.matcher(text).find(), lang + " " + key + ": " + text);
            }
        }
    }

    @Test
    void theHelpHasATextForEveryCommand() throws Exception {
        assertEquals(new TreeSet<>(HelpCommand.keys()),
                new TreeSet<>(keys("en").stream().filter(k -> k.startsWith("help.")).toList()));
    }

    @Test
    void everyLanguageHasTheSameKeys() throws Exception {
        assertEquals(new TreeSet<>(keys("en")), new TreeSet<>(keys("ja")));
    }
}
