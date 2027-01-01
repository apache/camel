/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkiverse.mcp.server.ToolGuardrails;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.RouteComponents;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.apache.camel.util.SecurityUtils;

/**
 * MCP Tool for static security analysis of Camel route definitions.
 * <p>
 * Scans route content (YAML, XML, or Java DSL) for security anti-patterns defined in the Camel security model
 * ({@code design/security.adoc}). Produces actionable findings with severity, line location, and remediation guidance.
 * <p>
 * With {@code includeContext} it also returns the security-sensitive components of the route (catalog data, risk level,
 * considerations and the options marked as secret or insecure) and the published CVE advisories that affect any
 * component of the route.
 */
@McpSecured
@ApplicationScoped
public class SecurityScanTools {

    /** Upper bound of known-CVE advisories embedded in the context to keep the response focused. */
    private static final int MAX_ADVISORIES = 20;

    private static final Pattern CAMEL_VERSION_NUMBER = Pattern.compile("\\d+\\.\\d+.*");

    private static final Pattern SECRET_IN_URI = Pattern.compile(
            "(?i)(password|passwd|pwd|secret|token|apikey|api[_-]?key|access[_-]?key)\\s*[=:]\\s*(?!\\{\\{)(?!\\$\\{)([^\\s,;}'\"\\]&]+)");

    private static final Pattern CONNECTION_STRING_CREDS = Pattern.compile(
            "(?i)(mongodb(\\+srv)?://|amqp://|redis://|jdbc:)\\S+:\\S+@");

    private static final List<String> CONSUMER_COMPONENTS = List.of(
            "platform-http", "netty-http", "jetty", "undertow", "servlet",
            "cxf", "cxfrs", "rest", "coap", "grpc");

    /**
     * A named parameter of the sql component whose value is an expression, such as :#${body.id}: it is bound, not
     * concatenated.
     */
    private static final Pattern SQL_EXPRESSION_PARAMETER = Pattern.compile(":#(in:)?\\$(simple)?\\{[^}]*}");

    @Inject
    CatalogService catalogService;

    @Inject
    SecurityData securityData;

    @Inject
    AdvisoryService advisoryService;

    @ToolGuardrails(input = McpArgumentGuardrail.class, output = McpArgumentGuardrail.class)
    @Tool(annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false),
          description = "Scan a Camel route for security anti-patterns. "
                        + "Performs static analysis to detect: exposed secrets in URIs, "
                        + "insecure configuration options (trustAllCertificates, allowJavaSerializedObject, etc.), "
                        + "missing Camel* header filters on consumers, unencrypted protocols, "
                        + "and other violations from the Camel security model. "
                        + "Returns findings with severity, line number, and remediation guidance. "
                        + "With includeContext=true also returns the security-sensitive components of the route "
                        + "(risk level, unrated without specific advice, considerations, and securityOptions: the options that the "
                        + "catalog marks as secret or insecure) and the published CVE advisories that affect any component of the "
                        + "route at the given Camel version (advisoriesNote says which version was checked; "
                        + "advisory data from https://camel.apache.org/security/ shipped with the Camel catalog).")
    public SecurityScanResult camel_security_scan(
            @ToolArg(description = "The Camel route content (YAML, XML, or Java DSL)") String route,
            @ToolArg(description = "Route format: yaml, xml, or java (default: yaml)", required = false) String format,
            @ToolArg(description = "If true, add the security-sensitive components and their CVE advisories (default: false)",
                     required = false) Boolean includeContext,
            @ToolArg(description = ToolArgDocs.RUNTIME + " Only with includeContext.", required = false) String runtime,
            @ToolArg(description = ToolArgDocs.CAMEL_VERSION + ". Only with includeContext.",
                     required = false) String camelVersion,
            @ToolArg(description = ToolArgDocs.PLATFORM_BOM + " Only with includeContext.",
                     required = false) String platformBom) {

        if (route == null || route.isBlank()) {
            throw new ToolCallException("Route content is required", null);
        }

        try {
            String resolvedFormat = format != null && !format.isBlank() ? format.toLowerCase(Locale.ROOT) : "yaml";
            String[] lines = route.split("\n", -1);

            List<Finding> findings = new ArrayList<>();

            scanInsecureOptions(lines, findings);
            scanSecretsInUris(lines, findings);
            scanConnectionStringCredentials(lines, findings);
            scanUnencryptedProtocols(lines, findings);
            scanExecComponent(lines, findings);
            RouteEndpoints read = RouteEndpoints.of(route, resolvedFormat, defaultCatalog());
            if (read != null) {
                scanEndpoints(read, lines, findings);
            }
            // what could not be read as endpoints is looked at as text: a false finding is better than a missed one
            List<Finding> inText = new ArrayList<>();
            for (int i = 0; i < lines.length; i++) {
                if (read == null || read.unread().contains(i + 1)) {
                    scanMissingHeaderFilters(lines, i, inText);
                    scanSqlInjection(lines, i, inText);
                    scanFilePathTraversal(lines, i, inText);
                }
            }
            inText.stream().filter(f -> !findings.contains(f)).toList().forEach(findings::add);

            findings.sort((a, b) -> severityRank(a.severity()) - severityRank(b.severity()));

            int critical = (int) findings.stream().filter(f -> "critical".equals(f.severity())).count();
            int high = (int) findings.stream().filter(f -> "high".equals(f.severity())).count();
            int medium = (int) findings.stream().filter(f -> "medium".equals(f.severity())).count();
            int low = (int) findings.stream().filter(f -> "low".equals(f.severity())).count();

            List<SecurityComponent> securityComponents = null;
            List<AdvisoryService.AdvisoryView> knownAdvisories = null;
            String advisoriesNote = null;
            if (Boolean.TRUE.equals(includeContext)) {
                // Failures here must degrade to a note, never break the scan.
                try {
                    CamelCatalog catalog = catalogService.loadCatalog(runtime, camelVersion, platformBom);

                    List<String> componentNames = RouteComponents.of(route, format, catalog);
                    securityComponents = securityComponents(catalog, componentNames.stream()
                            .filter(name -> securityData.isSecuritySensitive(catalog, name))
                            .toList());

                    // a version that is not a number matches no affected range, which would look like no advisories
                    boolean given = camelVersion != null && !camelVersion.isBlank();
                    boolean readable = given && CAMEL_VERSION_NUMBER.matcher(camelVersion.strip()).matches();
                    String effectiveVersion = readable ? camelVersion.strip() : catalog.getCatalogVersion();
                    knownAdvisories = matchAdvisories(
                            advisoryService.advisories(), catalog, componentNames, effectiveVersion);
                    advisoriesNote = "Checked against Camel " + effectiveVersion + ".";
                    if (!given) {
                        advisoriesNote += " Pass camelVersion to check the version the project uses.";
                    } else if (!readable) {
                        advisoriesNote += " The camelVersion " + camelVersion + " is not a version number.";
                    }
                    if (knownAdvisories.size() > MAX_ADVISORIES) {
                        advisoriesNote += " Showing " + MAX_ADVISORIES + " of " + knownAdvisories.size()
                                          + " matched advisories; use the camel_security_advisories tool for the full list.";
                        knownAdvisories = knownAdvisories.subList(0, MAX_ADVISORIES);
                    }
                } catch (Exception e) {
                    String skipped = securityComponents == null
                            ? "Component context and known-CVE advisory check" : "Known-CVE advisory check";
                    advisoriesNote = skipped + " skipped: " + e.getMessage();
                }
            }

            return new SecurityScanResult(
                    resolvedFormat, findings, findings.size(),
                    new SeverityCounts(critical, high, medium, low),
                    securityComponents, knownAdvisories, advisoriesNote);
        } catch (ToolCallException e) {
            throw e;
        } catch (Throwable e) {
            throw new ToolCallException(
                    "Failed to scan route (" + e.getClass().getName() + "): " + e.getMessage(), null);
        }
    }

    private List<SecurityComponent> securityComponents(CamelCatalog catalog, List<String> componentNames) {
        List<SecurityComponent> answer = new ArrayList<>();
        for (String comp : componentNames) {
            ComponentModel model = catalog.componentModel(comp);
            if (model != null) {
                answer.add(new SecurityComponent(
                        comp, model.getTitle(), model.getDescription(), model.getLabel(),
                        securityData.getSecurityConsiderations(comp), securityData.getRiskLevel(comp),
                        securityData.getSecurityOptions(model)));
            }
        }
        return answer;
    }

    /**
     * Match published CVE advisories against the components used by the route, keeping only advisories that affect the
     * given Camel version (advisories whose affected ranges cannot be parsed are kept for the LLM to judge). Components
     * are matched by Maven artifact id where the catalog knows it (e.g. scheme {@code https} maps to
     * {@code camel-http}), with the scheme-derived {@code camel-<name>} as fallback.
     */
    private List<AdvisoryService.AdvisoryView> matchAdvisories(
            List<SecurityAdvisoryModel> advisories, CamelCatalog catalog,
            List<String> componentNames, String camelVersion) {

        Set<String> artifacts = new LinkedHashSet<>();
        for (String name : componentNames) {
            ComponentModel model = catalog.componentModel(name);
            if (model != null && model.getArtifactId() != null) {
                artifacts.add(model.getArtifactId());
            }
            artifacts.add("camel-" + name);
        }

        Map<String, AdvisoryService.AdvisoryView> byCve = new LinkedHashMap<>();
        for (String artifact : artifacts) {
            for (AdvisoryService.AdvisoryView view : AdvisoryService.query(advisories, camelVersion, artifact, null)) {
                byCve.putIfAbsent(view.cve(), view);
            }
        }
        return new ArrayList<>(byCve.values());
    }

    private void scanInsecureOptions(String[] lines, List<Finding> findings) {
        Map<String, SecurityUtils.SecurityOption> securityOptions = SecurityUtils.getSecurityOptions();

        for (int i = 0; i < lines.length; i++) {
            String normalized = lines[i].toLowerCase(Locale.ROOT).replaceAll("[\\s-]", "");
            for (Map.Entry<String, SecurityUtils.SecurityOption> entry : securityOptions.entrySet()) {
                String optionKey = entry.getKey();
                String category = entry.getValue().category();

                String value = extractOptionValue(normalized, optionKey);
                if (value == null) {
                    continue;
                }
                // Delegate the insecure-value decision to SecurityUtils rather than reimplementing string
                // comparison here. That keeps the scanner in sync with the canonical logic — case-insensitive
                // matching, and the sslEndpointAlgorithm case where the *empty*/none/false value is the insecure
                // one — so an empty insecureValue no longer either false-positives on any assignment nor gets
                // skipped entirely.
                if (SecurityUtils.isInsecureValue(optionKey, value)) {
                    findings.add(new Finding(
                            severityForCategory(category),
                            category,
                            "Insecure option: " + optionKey + "=" + value,
                            i + 1,
                            remediationForCategory(category, optionKey)));
                }
            }
        }
    }

    /**
     * Extract the value assigned to {@code optionKey} on a normalized (lowercased, whitespace/dash-stripped) line,
     * covering the URI-query ({@code key=value}) and YAML/JSON ({@code key:value}, {@code "key":value}) forms. Returns
     * {@code null} when the option does not appear with an assignment on the line, or an empty string when it is
     * assigned an empty value — which is itself the insecure case for some options (e.g. sslEndpointAlgorithm).
     */
    private static String extractOptionValue(String normalized, String optionKey) {
        int from = 0;
        while (true) {
            int idx = normalized.indexOf(optionKey, from);
            if (idx < 0) {
                return null;
            }
            // require a token boundary before the key, so a longer identifier that merely ends in the key
            // (isNested, unnested, an unrelated ...nested field) is not treated as this option
            if (idx > 0 && Character.isLetterOrDigit(normalized.charAt(idx - 1))) {
                from = idx + 1;
                continue;
            }
            int after = idx + optionKey.length();
            // a quoted key ("key":value) leaves a closing quote before the separator
            if (after < normalized.length() && normalized.charAt(after) == '"') {
                after++;
            }
            if (after < normalized.length()
                    && (normalized.charAt(after) == '=' || normalized.charAt(after) == ':')) {
                int valStart = after + 1;
                int valEnd = valStart;
                while (valEnd < normalized.length() && "=:,;}'\"]&".indexOf(normalized.charAt(valEnd)) < 0) {
                    valEnd++;
                }
                return normalized.substring(valStart, valEnd);
            }
            from = idx + 1;
        }
    }

    private void scanSecretsInUris(String[] lines, List<Finding> findings) {
        for (int i = 0; i < lines.length; i++) {
            Matcher matcher = SECRET_IN_URI.matcher(lines[i]);
            while (matcher.find()) {
                String key = matcher.group(1);
                findings.add(new Finding(
                        "critical",
                        "secret",
                        "Potential plain-text secret in URI: " + key,
                        i + 1,
                        "Use property placeholders {{" + key + "}} or a secrets management vault "
                               + "(HashiCorp Vault, AWS Secrets Manager, Azure Key Vault)"));
            }
        }
    }

    private void scanConnectionStringCredentials(String[] lines, List<Finding> findings) {
        for (int i = 0; i < lines.length; i++) {
            if (CONNECTION_STRING_CREDS.matcher(lines[i]).find()) {
                findings.add(new Finding(
                        "critical",
                        "secret",
                        "Connection string with embedded credentials",
                        i + 1,
                        "Extract credentials from the connection string and use property placeholders or vault services"));
            }
        }
    }

    private void scanUnencryptedProtocols(String[] lines, List<Finding> findings) {
        for (int i = 0; i < lines.length; i++) {
            String lower = lines[i].toLowerCase(Locale.ROOT);

            if (containsScheme(lower, "http") && !containsScheme(lower, "https")
                    && !lower.contains("platform-http")) {
                findings.add(new Finding(
                        "high",
                        "insecure:ssl",
                        "Using HTTP instead of HTTPS",
                        i + 1,
                        "Use HTTPS with TLS 1.2+ for secure communication"));
            }
            if (containsScheme(lower, "ftp") && !containsScheme(lower, "sftp") && !containsScheme(lower, "ftps")) {
                findings.add(new Finding(
                        "high",
                        "insecure:ssl",
                        "Using plain FTP instead of SFTP/FTPS",
                        i + 1,
                        "Use SFTP or FTPS for encrypted file transfers"));
            }
            if (containsScheme(lower, "ldap") && !containsScheme(lower, "ldaps")) {
                findings.add(new Finding(
                        "medium",
                        "insecure:ssl",
                        "Using LDAP instead of LDAPS",
                        i + 1,
                        "Use LDAPS for encrypted LDAP communication"));
            }
            if (containsScheme(lower, "smtp") && !containsScheme(lower, "smtps")) {
                findings.add(new Finding(
                        "medium",
                        "insecure:ssl",
                        "Using SMTP instead of SMTPS",
                        i + 1,
                        "Use SMTPS for encrypted email communication"));
            }
        }
    }

    /** The catalog the server ships, to resolve the endpoint DSL of a Java route; null when it cannot be loaded. */
    private CamelCatalog defaultCatalog() {
        try {
            return catalogService.loadCatalog(null, null, null);
        } catch (Exception e) {
            return null;
        }
    }

    private void scanEndpoints(RouteEndpoints read, String[] lines, List<Finding> findings) {
        Set<Integer> inputs = read.endpoints().stream().filter(RouteEndpoints.Endpoint::consumer)
                .map(RouteEndpoints.Endpoint::line).collect(Collectors.toSet());
        for (RouteEndpoints.Endpoint e : read.endpoints()) {
            String scheme = e.scheme();
            if (e.consumer() && CONSUMER_COMPONENTS.contains(scheme)
                    && !hasHeaderFilterNearby(lines, e.line() - 1, i -> inputs.contains(i + 1))) {
                findings.add(missingHeaderFilter(scheme, e.line()));
            }
            if (hasScheme(e, "sql") && isSqlFromMessage(e)) {
                findings.add(sqlInjection(e.line()));
            }
            if (hasScheme(e, "file") && isDynamic(e.uri())) {
                findings.add(pathTraversal(e.line()));
            }
        }
    }

    /** Whether the endpoint is of the component, or one of the endpoints when an expression gives several. */
    private static boolean hasScheme(RouteEndpoints.Endpoint e, String scheme) {
        return scheme.equals(e.scheme())
                || e.dynamic() && containsScheme(e.uri().toLowerCase(Locale.ROOT), scheme);
    }

    /** Whether data of the message can be a part of the text of the query, instead of a parameter. */
    private static boolean isSqlFromMessage(RouteEndpoints.Endpoint e) {
        if (e.uri().contains("useMessageBodyForSql=true")) {
            return true;
        }
        // a dynamic uri is evaluated before the sql component sees it, so nothing is left to bind
        return e.dynamic()
                ? isDynamic(e.uri()) || isSqlInCode(e.uri())
                : isDynamic(SQL_EXPRESSION_PARAMETER.matcher(e.uri()).replaceAll("?"));
    }

    /**
     * Whether the text has an expression, which can take data of the message. A value of the Java source that is not
     * known is not one: it comes from the author of the route, who is trusted.
     */
    private static boolean isDynamic(String text) {
        return text.contains("${") || text.contains("$simple{");
    }

    /** Whether a language such as groovy makes the uri from a string of its code, without named parameters. */
    private static boolean isSqlInCode(String text) {
        return (text.contains("\"sql:") || text.contains("'sql:")) && !text.contains(":#") && !text.contains(":?");
    }

    private void scanMissingHeaderFilters(String[] lines, int i, List<Finding> findings) {
        String lower = lines[i].toLowerCase(Locale.ROOT);
        for (String consumer : CONSUMER_COMPONENTS) {
            if (containsScheme(lower, consumer)
                    && !hasHeaderFilterNearby(lines, i, n -> containsAnyConsumerScheme(lines[n].toLowerCase(Locale.ROOT)))) {
                findings.add(missingHeaderFilter(consumer, i + 1));
            }
        }
    }

    private static Finding missingHeaderFilter(String consumer, int line) {
        return new Finding(
                "high",
                "header-injection",
                "Consumer '" + consumer + "' without Camel* header filter",
                line,
                "Add removeHeaders(\"Camel*\") or a HeaderFilterStrategy to prevent "
                      + "external clients from injecting Camel-internal headers "
                      + "(CVE-2025-27636 and related)");
    }

    private boolean hasHeaderFilterNearby(String[] lines, int consumerLine, IntPredicate nextConsumer) {
        int searchEnd = Math.min(lines.length, consumerLine + 20);
        for (int i = consumerLine; i < searchEnd; i++) {
            String lower = lines[i].toLowerCase(Locale.ROOT);
            if (lower.contains("removeheaders") || lower.contains("headerfilter")
                    || lower.contains("\"camel*\"") || lower.contains("'camel*'")) {
                return true;
            }
            if (i > consumerLine && nextConsumer.test(i)) {
                break;
            }
        }
        return false;
    }

    private boolean containsAnyConsumerScheme(String lower) {
        for (String consumer : CONSUMER_COMPONENTS) {
            if (containsScheme(lower, consumer)) {
                return true;
            }
        }
        return false;
    }

    private void scanExecComponent(String[] lines, List<Finding> findings) {
        for (int i = 0; i < lines.length; i++) {
            if (containsScheme(lines[i].toLowerCase(Locale.ROOT), "exec")) {
                findings.add(new Finding(
                        "critical",
                        "command-injection",
                        "Using exec component — high risk for command injection",
                        i + 1,
                        "Validate all inputs strictly. Consider safer alternatives. "
                               + "Never pass untrusted input directly to exec"));
            }
        }
    }

    private void scanSqlInjection(String[] lines, int i, List<Finding> findings) {
        String lower = lines[i].toLowerCase(Locale.ROOT);
        if (containsScheme(lower, "sql") && !lower.contains(":#") && !lower.contains(":?")) {
            findings.add(sqlInjection(i + 1));
        }
    }

    private static Finding sqlInjection(int line) {
        return new Finding(
                "high",
                "sql-injection",
                "SQL query may not use parameterized queries",
                line,
                "Use parameterized queries with named parameters (:#param) or positional (:?)");
    }

    private void scanFilePathTraversal(String[] lines, int i, List<Finding> findings) {
        String lower = lines[i].toLowerCase(Locale.ROOT);
        if (containsScheme(lower, "file") && (lower.contains("${") || lower.contains("$simple{"))) {
            findings.add(pathTraversal(i + 1));
        }
    }

    private static Finding pathTraversal(int line) {
        return new Finding(
                "medium",
                "path-traversal",
                "File path contains dynamic expression — potential path traversal risk",
                line,
                "Validate file paths and restrict to allowed directories using fileName option");
    }

    private static boolean containsScheme(String text, String scheme) {
        int idx = text.indexOf(scheme + ":");
        if (idx >= 0) {
            if (idx == 0 || (!Character.isLetterOrDigit(text.charAt(idx - 1)) && text.charAt(idx - 1) != '-')) {
                return true;
            }
        }
        return text.contains("\"" + scheme + "\"") || text.contains("'" + scheme + "'");
    }

    private static String severityForCategory(String category) {
        return switch (category) {
            case "insecure:serialization" -> "critical";
            case "insecure:ssl" -> "high";
            case "insecure:dev" -> "medium";
            case "secret" -> "critical";
            default -> "medium";
        };
    }

    private static String remediationForCategory(String category, String optionKey) {
        return switch (category) {
            case "insecure:ssl" -> "Remove " + optionKey + " or set it to a secure value. "
                                   + "Configure TLS via SSLContextParameters with proper certificate validation";
            case "insecure:serialization" -> "Remove " + optionKey + " or set it to a secure value. "
                                             + "Java serialization of untrusted input enables remote code execution";
            case "insecure:dev" -> "Disable " + optionKey + " in production. "
                                   + "Development features can expose internal state or enable remote control";
            case "secret" -> "Use property placeholders or vault services instead of plain-text secrets";
            default -> "Review and correct the insecure configuration";
        };
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case "critical" -> 0;
            case "high" -> 1;
            case "medium" -> 2;
            case "low" -> 3;
            default -> 4;
        };
    }

    // Result records

    public record SecurityScanResult(
            String format, List<Finding> findings, int totalFindings,
            SeverityCounts severityCounts, List<SecurityComponent> securitySensitiveComponents,
            List<AdvisoryService.AdvisoryView> knownSecurityAdvisories, String advisoriesNote) {
    }

    public record SecurityComponent(
            String name, String title, String description, String label,
            String securityConsiderations, String riskLevel, Map<String, String> securityOptions) {
    }

    public record Finding(
            String severity, String category, String issue,
            int line, String remediation) {
    }

    public record SeverityCounts(int critical, int high, int medium, int low) {
    }
}
