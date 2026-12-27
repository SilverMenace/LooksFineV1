package dev.looksfine.judge.bench;

import dev.looksfine.habits.source.JavaMethods;
import dev.looksfine.habits.source.SourceTree;
import dev.looksfine.judge.Docker;
import dev.looksfine.judge.Images;
import dev.looksfine.judge.Sandbox;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The free scanners: Semgrep (registry rule packs baked into its image) and SpotBugs with Find Security Bugs.
 * Each scans the whole planted project in a sandbox with no network; only findings in the case's area files
 * count, so scanners and AI reviewers are judged on the same files. Scanners are deterministic: one run each.
 */
public final class Scanners {

    public static final String STORE = "scanners";
    public static final List<String> NAMES = List.of("semgrep", "spotbugs");
    private static final String BEGIN = "@@LOOKSFINE-SCAN-BEGIN@@";
    private static final String END = "@@LOOKSFINE-SCAN-END@@";
    private static final Duration TIMEOUT = Duration.ofMinutes(10);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Docker docker;
    private final RawStore store;
    private final PrintStream out;

    public Scanners(Docker docker, RawStore store, PrintStream out) {
        this.docker = docker;
        this.store = store;
        this.out = out;
    }

    public int run(List<Cases.Case> cases, String which) {
        List<String> scanners = which.equals("all") ? NAMES : List.of(which);
        if (!NAMES.containsAll(scanners)) {
            out.println("Unknown scanner " + which + ". One of: " + NAMES);
            return 2;
        }
        Sandbox.removeLeftovers(docker);
        try (Sandbox sandbox = Sandbox.open(docker)) {
            for (String scanner : scanners) {
                Map<String, Map<String, Object>> byTree = new HashMap<>();
                int done = 0;
                for (Cases.Case c : cases) {
                    done++;
                    if (store.has(STORE, scanner, c.id(), 1)) {
                        continue;
                    }
                    String treeHash = c.tree().hash();
                    Map<String, Object> scan = byTree.get(treeHash);
                    if (scan == null) {
                        scan = scan(sandbox, scanner, c.tree());
                        byTree.put(treeHash, scan);
                    }
                    if (scan.get("problem") != null) {
                        out.println("Stopped: " + scanner + " failed on " + c.id() + ": " + scan.get("problem"));
                        return 1;
                    }
                    Map<String, Object> record = new LinkedHashMap<>(scan);
                    record.put("case", c.id());
                    store.save(STORE, scanner, c.id(), 1, record);
                    out.printf("  [%d/%d] %-8s %-22s %s findings in the whole project%n", done, cases.size(), scanner, c.id(),
                            ((List<?>) scan.get("findings")).size());
                }
            }
        }
        out.println("Done. Next: ./looksfine bench report");
        return 0;
    }

    private Map<String, Object> scan(Sandbox sandbox, String scanner, SourceTree tree) {
        Instant started = Instant.now();
        Docker.Result result = sandbox.scan(tree, scanner.equals("semgrep") ? Images.SEMGREP : Images.SPOTBUGS, TIMEOUT);
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("scanner", scanner);
        record.put("version", scanner.equals("semgrep") ? "semgrep 1.189.0, packs p/java p/security-audit p/owasp-top-ten"
                : "spotbugs 4.10.5, findsecbugs 1.14.0, effort max, threshold low");
        record.put("startedAt", started.toString());
        record.put("seconds", Duration.between(started, Instant.now()).toMillis() / 1000.0);
        record.put("exitCode", result.exitCode());
        String output = result.output();
        int begin = output.indexOf(BEGIN);
        int end = output.lastIndexOf(END);
        if (result.timedOut() || begin < 0 || end < begin) {
            record.put("problem", result.timedOut() ? "timed out" : "no report; output: "
                    + output.substring(Math.max(0, output.length() - 1500)));
            return record;
        }
        String header = output.substring(0, begin);
        String report = output.substring(begin + BEGIN.length(), end).strip();
        record.put("rules", header.lines().filter(line -> line.startsWith("rules: ")).map(line -> line.substring(7))
                .findFirst().orElse(""));
        try {
            record.put("findings", scanner.equals("semgrep") ? semgrepFindings(report) : spotbugsFindings(report));
        } catch (RuntimeException e) {
            record.put("problem", "could not read the report: " + e.getMessage());
            return record;
        }
        record.put("output", report);
        return record;
    }

    /** Semgrep's JSON: results[] with check_id, path, start.line and metadata. */
    static List<Map<String, Object>> semgrepFindings(String json) {
        List<Map<String, Object>> findings = new ArrayList<>();
        for (JsonNode result : JSON.readTree(json).path("results")) {
            Map<String, Object> finding = new LinkedHashMap<>();
            finding.put("path", SourceTree.ROOT + result.path("path").asString().replaceFirst("^/src/", ""));
            finding.put("line", result.path("start").path("line").asInt());
            finding.put("rule", result.path("check_id").asString());
            JsonNode metadata = result.path("extra").path("metadata");
            finding.put("category", metadata.path("category").asString("") + " " + metadata.path("cwe").toString());
            finding.put("message", result.path("extra").path("message").asString(""));
            findings.add(finding);
        }
        return findings;
    }

    /** SpotBugs' XML: BugInstance elements with type, category, a Method and a SourceLine. */
    static List<Map<String, Object>> spotbugsFindings(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            List<Map<String, Object>> findings = new ArrayList<>();
            NodeList bugs = document.getElementsByTagName("BugInstance");
            for (int i = 0; i < bugs.getLength(); i++) {
                Element bug = (Element) bugs.item(i);
                Element method = child(bug, "Method");
                Element line = child(bug, "SourceLine");
                if (line == null && method != null) {
                    line = child(method, "SourceLine");
                }
                if (line == null && child(bug, "Class") != null) {
                    line = child(child(bug, "Class"), "SourceLine");
                }
                Map<String, Object> finding = new LinkedHashMap<>();
                finding.put("path", line == null ? "" : SourceTree.ROOT + line.getAttribute("sourcepath"));
                finding.put("line", line == null || line.getAttribute("start").isEmpty() ? 0 : Integer.parseInt(line.getAttribute("start")));
                finding.put("rule", bug.getAttribute("type"));
                finding.put("category", bug.getAttribute("category"));
                finding.put("method", method == null ? "" : methodName(method));
                Element message = child(bug, "LongMessage");
                finding.put("message", message == null ? "" : message.getTextContent());
                findings.add(finding);
            }
            return findings;
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    private static String methodName(Element method) {
        String name = method.getAttribute("name");
        if (name.equals("<init>")) {
            String className = method.getAttribute("classname");
            return className.substring(Math.max(className.lastIndexOf('.'), className.lastIndexOf('$')) + 1);
        }
        java.util.regex.Matcher lambda = Pattern.compile("^lambda\\$(\\w+?)\\$\\d+$").matcher(name);
        return lambda.matches() ? lambda.group(1) : name;
    }

    private static Element child(Element parent, String tag) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && element.getTagName().equals(tag)) {
                return element;
            }
        }
        return null;
    }

    /**
     * A saved scan, as findings in the case's area files, graded like an AI reviewer's answer. Informational
     * rules and SpotBugs categories outside correctness and security are left out (see bench/scanner-types.json).
     */
    public static List<Finding> findings(JsonNode record, Cases.Case c) {
        JsonNode config = Cases.readJson("bench/scanner-types.json");
        List<String> ignore = config.path("ignore").valueStream().map(JsonNode::asString).toList();
        List<String> categories = config.path("spotbugsCategories").valueStream().map(JsonNode::asString).toList();
        boolean spotbugs = "spotbugs".equals(record.path("scanner").asString());
        List<Finding> findings = new ArrayList<>();
        for (JsonNode raw : record.path("findings")) {
            String path = raw.path("path").asString();
            String rule = raw.path("rule").asString();
            String category = raw.path("category").asString("");
            if (!c.shown().containsKey(path) || ignore.contains(rule) || (spotbugs && !categories.contains(category))) {
                continue;
            }
            String method = raw.path("method").asString("");
            if (method.isEmpty()) {
                method = JavaMethods.at(c.shown().get(path), raw.path("line").asInt());
            }
            findings.add(new Finding(ReviewPrompt.fileName(path), method, typeOf(config, rule + " " + category), rule));
        }
        return findings;
    }

    static String typeOf(JsonNode config, String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (JsonNode entry : config.path("types")) {
            if (Pattern.compile(entry.path("pattern").asString()).matcher(lower).find()) {
                return entry.path("type").asString();
            }
        }
        return "other";
    }
}
