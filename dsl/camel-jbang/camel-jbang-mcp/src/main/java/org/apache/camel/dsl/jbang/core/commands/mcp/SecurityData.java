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

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.tooling.model.ComponentModel;

/**
 * Shared holder for security reference data used by both {@link SecurityScanTools} (MCP Tool) and
 * {@link SecurityResources} (MCP Resources).
 * <p>
 * Contains the curated security-sensitive Camel components with their category, considerations and risk level, and best
 * practices. Any other component is security-sensitive when the catalog marks one of its options as a secret or as
 * insecure.
 */
@ApplicationScoped
public class SecurityData {

    static final String DEFAULT_CONSIDERATIONS
            = "No specific advice for this component. Review the options that the catalog marks as secret or insecure.";

    private static final List<String> SECURITY_BEST_PRACTICES = Arrays.asList(
            "Use TLS/SSL (version 1.2+) for all network communications",
            "Store secrets in vault services (HashiCorp Vault, AWS Secrets Manager, Azure Key Vault, etc.)",
            "Use property placeholders for sensitive configuration values",
            "Enable authentication for all endpoints and services",
            "Validate and sanitize all input data to prevent injection attacks",
            "Use parameterized queries for database operations",
            "Implement proper certificate validation - do not disable SSL verification",
            "Use principle of least privilege for service accounts and IAM roles",
            "Enable audit logging for sensitive operations",
            "Implement proper error handling without exposing internal details",
            "Use HTTPS instead of HTTP for all external communications",
            "Configure appropriate timeouts to prevent resource exhaustion",
            "Validate file paths to prevent path traversal attacks",
            "Use SFTP/FTPS instead of plain FTP");

    private static final Map<String, List<String>> COMPONENTS_BY_CATEGORY;

    static {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("Network/API", Arrays.asList(
                "http", "https", "netty-http", "vertx-http", "vertx-websocket",
                "rest", "rest-api", "platform-http", "servlet", "undertow", "jetty"));
        map.put("Messaging", Arrays.asList(
                "kafka", "jms", "activemq", "amqp", "spring-rabbitmq", "pulsar",
                "aws2-sqs", "aws2-sns", "aws2-kinesis",
                "azure-servicebus", "azure-eventhubs",
                "google-pubsub"));
        map.put("File/Storage", Arrays.asList(
                "file", "ftp", "sftp", "ftps",
                "aws2-s3", "azure-storage-blob", "azure-storage-queue", "azure-files",
                "google-storage", "minio"));
        map.put("Database", Arrays.asList(
                "sql", "jdbc", "mongodb", "couchdb", "cql",
                "elasticsearch", "opensearch", "spring-redis"));
        map.put("Email", Arrays.asList(
                "smtp", "smtps", "imap", "imaps", "pop3", "pop3s"));
        map.put("Remote Execution", Arrays.asList(
                "exec", "ssh", "docker"));
        map.put("Directory Services", Arrays.asList("ldap"));
        map.put("Secrets Management", Arrays.asList(
                "hashicorp-vault", "aws-secrets-manager", "azure-key-vault", "google-secret-manager",
                "cyberark-vault"));
        COMPONENTS_BY_CATEGORY = Collections.unmodifiableMap(map);
    }

    /**
     * The components with their own category and advice. Some of them have no option marked as sensitive in the catalog
     * (such as file, ldap and jdbc), so they cannot be derived from it.
     */
    public List<String> getCuratedComponents() {
        return COMPONENTS_BY_CATEGORY.values().stream().flatMap(List::stream).toList();
    }

    /**
     * Whether the component has its own category and advice.
     */
    public boolean isCurated(String component) {
        return COMPONENTS_BY_CATEGORY.values().stream().anyMatch(c -> c.contains(component));
    }

    /**
     * Whether the component is security-sensitive: it is curated, or the catalog marks one of its options as a secret
     * or as insecure.
     */
    public boolean isSecuritySensitive(CamelCatalog catalog, String component) {
        return isCurated(component) || !getSecurityOptions(catalog.componentModel(component)).isEmpty();
    }

    /**
     * The component and endpoint options that the catalog marks as a secret or as insecure: the option name with its
     * security category (such as secret or insecure:ssl), sorted by name.
     */
    public Map<String, String> getSecurityOptions(ComponentModel model) {
        Map<String, String> answer = new TreeMap<>();
        if (model != null) {
            Stream.concat(model.getComponentOptions().stream(), model.getEndpointOptions().stream()).forEach(o -> {
                if (o.getSecurity() != null && !o.getSecurity().isEmpty()) {
                    answer.put(o.getName(), o.getSecurity());
                } else if (o.isSecret()) {
                    // a catalog before 4.21 has only the secret flag, and does not mark insecure options
                    answer.putIfAbsent(o.getName(), "secret");
                }
            });
        }
        return answer;
    }

    public List<String> getBestPractices() {
        return SECURITY_BEST_PRACTICES;
    }

    public Map<String, List<String>> getComponentsByCategory() {
        return COMPONENTS_BY_CATEGORY;
    }

    /**
     * Get the category for a given component name.
     */
    public String getCategory(String component) {
        for (Map.Entry<String, List<String>> entry : COMPONENTS_BY_CATEGORY.entrySet()) {
            if (entry.getValue().contains(component)) {
                return entry.getKey();
            }
        }
        return "Other";
    }

    /**
     * Get security considerations for a specific component.
     */
    public String getSecurityConsiderations(String component) {
        return switch (component) {
            case "http" ->
                "Prefer HTTPS over HTTP. Validate certificates. Configure appropriate timeouts. Set security headers.";
            case "https" ->
                "Verify TLS version is 1.2 or higher. Enable certificate validation. Configure secure cipher suites.";
            case "kafka" ->
                "Enable SASL authentication (SCRAM-SHA-256/512 or GSSAPI). Use SSL for encryption. Configure ACLs for authorization.";
            case "sql", "jdbc" ->
                "Use parameterized queries to prevent SQL injection. Limit database user privileges. Enable connection encryption.";
            case "file" ->
                "Validate file paths to prevent traversal attacks. Restrict directory access. Set appropriate file permissions.";
            case "ftp" ->
                "INSECURE: Use SFTP or FTPS instead. Plain FTP transmits credentials in cleartext.";
            case "sftp" ->
                "Use key-based authentication. Validate host keys. Configure known_hosts file.";
            case "ftps" ->
                "Enable explicit FTPS. Verify server certificates. Use strong TLS version.";
            case "exec" ->
                "HIGH RISK: Validate and sanitize all inputs to prevent command injection. Consider safer alternatives.";
            case "ssh" ->
                "Use key-based authentication. Validate host keys. Disable password authentication if possible.";
            case "rest", "rest-api", "platform-http" ->
                "Implement authentication (OAuth2, JWT, API keys). Validate all input. Set CORS policies. Add security headers.";
            case "ldap" ->
                "Use LDAPS for encryption and verify server certificates. Escape special characters to prevent LDAP injection. Use service account with minimal privileges.";
            case "mongodb" ->
                "Enable authentication. Use TLS for connections. Limit network exposure. Use SCRAM authentication.";
            case "spring-redis" ->
                "Enable authentication (requirepass or ACL). Use TLS. Limit network exposure. Disable dangerous commands.";
            case "jms", "activemq", "amqp", "spring-rabbitmq" ->
                "Enable authentication. Use SSL/TLS for connections. Configure authorization policies.";
            case "aws2-s3", "aws2-sqs", "aws2-sns", "aws2-kinesis" ->
                "Use IAM roles instead of access keys. Enable server-side encryption. Configure bucket/queue policies.";
            case "aws-secrets-manager" ->
                "Use IAM roles for access. Enable automatic rotation. Audit secret access.";
            case "azure-storage-blob", "azure-storage-queue", "azure-files" ->
                "Use managed identities. Enable encryption at rest. Configure access policies.";
            case "azure-key-vault" ->
                "Use managed identities. Enable soft-delete. Configure access policies and RBAC.";
            case "google-storage", "google-pubsub" ->
                "Use service accounts with minimal permissions. Enable encryption. Configure IAM policies.";
            case "google-secret-manager" ->
                "Use service accounts. Enable automatic rotation. Audit access.";
            case "hashicorp-vault" ->
                "Use AppRole or Kubernetes auth. Configure token TTLs. Enable audit logging.";
            case "azure-servicebus", "azure-eventhubs" ->
                "Use managed identities instead of connection strings. Limit the shared access policies. Configure RBAC.";
            case "cyberark-vault" ->
                "Use the API key of a host with least privilege rather than a password. Verify server certificates. Audit secret access.";
            case "elasticsearch", "opensearch" ->
                "Enable authentication. Use TLS. Configure role-based access control.";
            case "smtp", "smtps", "imap", "imaps", "pop3", "pop3s" ->
                "Use TLS variants (SMTPS, IMAPS, POP3S). Use secure authentication. Store credentials securely.";
            case "vertx-websocket" ->
                "Use WSS (WebSocket Secure). Implement authentication. Validate origin headers.";
            case "docker" ->
                "HIGH RISK: Validate all inputs. Use least privilege. Consider container security policies.";
            case "netty-http", "vertx-http", "undertow", "jetty", "servlet" ->
                "Enable TLS. Implement authentication. Set security headers. Validate input.";
            case "pulsar" ->
                "Enable TLS encryption. Configure authentication (JWT, Athenz). Set authorization policies.";
            case "minio" ->
                "Enable TLS. Use access/secret keys securely. Configure bucket policies.";
            case "couchdb", "cql" ->
                "Enable authentication. Use TLS for connections. Configure role-based access.";
            default -> DEFAULT_CONSIDERATIONS;
        };
    }

    /**
     * Get risk level for a component: critical, high, medium or low, or unrated when nobody rated it.
     */
    public String getRiskLevel(String component) {
        return switch (component) {
            case "exec", "docker" -> "critical";
            case "http", "ftp", "ldap", "sql", "jdbc" -> "high";
            case "file", "ssh", "rest", "rest-api", "platform-http", "kafka", "mongodb", "spring-redis" -> "medium";
            case "https", "netty-http", "vertx-http", "vertx-websocket", "servlet", "undertow", "jetty", "jms",
                    "activemq", "amqp", "spring-rabbitmq", "pulsar", "aws2-sqs", "aws2-sns", "aws2-kinesis",
                    "azure-servicebus", "azure-eventhubs", "google-pubsub", "sftp", "ftps", "aws2-s3",
                    "azure-storage-blob", "azure-storage-queue", "azure-files", "google-storage", "minio",
                    "couchdb", "cql", "elasticsearch", "opensearch", "smtp", "smtps", "imap", "imaps", "pop3",
                    "pop3s", "hashicorp-vault", "aws-secrets-manager", "azure-key-vault", "google-secret-manager",
                    "cyberark-vault" ->
                "low";
            default -> "unrated";
        };
    }
}
