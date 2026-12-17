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
package org.apache.camel.tooling.maven;

import java.util.Objects;

/**
 * Maven GAV model with parsing support and special rules for some names:
 * <ul>
 * <li>{@code camel:core -> org.apache.camel:camel-core}</li>
 * <li>{@code camel@scope:core -> org.apache.camel:camel-core} with the given scope</li>
 * <li>{@code camel-xxx -> org.apache.camel:camel-xxx}</li>
 * <li>{@code camel-quarkus-xxx -> camel-xxx}</li>
 * </ul>
 */
public final class MavenGav {

    private String groupId;
    private String artifactId;
    private String version;
    private String packaging = "jar";
    private String classifier = "";
    private String scope;

    public MavenGav() {
    }

    public static MavenGav parseGav(String gav) {
        return parseGav(gav, null);
    }

    /**
     * Parses a strict {@code groupId:artifactId:version} GAV string. Unlike {@link #parseGav(String)}, this method
     * requires exactly three colon-separated parts and throws if the input does not match.
     *
     * @param  gav                      the GAV string in {@code groupId:artifactId:version} format
     * @return                          a new {@link MavenGav}
     * @throws IllegalArgumentException if the input does not contain exactly three colon-separated parts
     */
    public static MavenGav parseStrictGav(String gav) {
        String[] parts = gav.split(":");
        if (parts.length != 3) {
            throw new IllegalArgumentException(
                    "Expected groupId:artifactId:version, got: " + gav);
        }
        return fromCoordinates(parts[0], parts[1], parts[2], null, null);
    }

    public static MavenGav fromCoordinates(
            String groupId, String artifactId, String version, String packaging,
            String classifier) {
        MavenGav answer = new MavenGav();
        answer.groupId = groupId;
        answer.artifactId = artifactId;
        answer.version = version;
        if (classifier != null && !classifier.isEmpty()) {
            answer.classifier = classifier;
        }
        if (packaging != null && !packaging.isEmpty()) {
            answer.packaging = packaging;
        }
        return answer;
    }

    public static MavenGav parseGav(String gav, String defaultVersion) {
        MavenGav answer = new MavenGav();
        // abbreviated style GAV
        gav = gav.trim();
        if (gav.startsWith("camel@") && gav.indexOf(':') > 0) {
            // camel@scope:name is the same as camel:name but with the given scope
            int pos = gav.indexOf(':');
            String scope = gav.substring("camel@".length(), pos);
            answer = parseGav("camel:" + gav.substring(pos + 1), defaultVersion);
            answer.setScope(scope);
        } else if (gav.startsWith("camel:")) {
            answer.setGroupId("org.apache.camel");
            String a = gav.substring(6);
            // users may mistakenly use quarkus extension, but they should just refer to the vanilla component name
            if (a.startsWith("camel-quarkus-")) {
                a = "camel-" + a.substring(14);
            }
            if (!a.startsWith("camel-")) {
                a = "camel-" + a;
            }
            answer.setArtifactId(a);
            if (defaultVersion != null) {
                answer.setVersion(defaultVersion);
            }
        } else if (gav.startsWith("camel-") && !(gav.contains(":") || gav.contains("/"))) {
            // users may mistakenly use camel-file instead of camel:file
            answer.setGroupId("org.apache.camel");
            String a = gav;
            // users may mistakenly use quarkus extension, but they should just refer to the vanilla component name
            if (a.startsWith("camel-quarkus-")) {
                a = "camel-" + a.substring(14);
            }
            answer.setArtifactId(a);
            if (defaultVersion != null) {
                answer.setVersion(defaultVersion);
            }
        } else if (gav.startsWith("org.apache.camel:")) {
            String[] parts = gav.split(":");
            if (parts.length > 0) {
                answer.setGroupId(parts[0]);
            }
            if (parts.length > 1) {
                answer.setArtifactId(parts[1]);
            }
            if (parts.length > 2) {
                String thirdpart = parts[2];
                // here it handles a single specific case, would be better to handle all packaging types
                if ("pom".equals(thirdpart)) {
                    answer.setPackaging("pom");
                    if (parts.length > 3) {
                        answer.setVersion(parts[3]);
                    } else if (defaultVersion != null) {
                        answer.setVersion(defaultVersion);
                    }
                } else {
                    answer.setVersion(parts[2]);
                }
            } else if (defaultVersion != null) {
                answer.setVersion(defaultVersion);
            }
        } else if (gav.startsWith("agent:")) {
            // special for java agent JARs
            answer = parseGav(gav.substring(6));
            answer.setPackaging("agent");
        } else {
            // for those used to OSGi's pax-url-aether syntax
            String[] parts;
            if (gav.startsWith("mvn@")) {
                answer.setScope(gav.substring("mvn@".length(), gav.indexOf(":")));
                parts = gav.substring(gav.indexOf(":") + 1).split(":");
            } else if (gav.startsWith("mvn:")) {
                parts = gav.substring(4).split(":");
            } else {
                parts = gav.split(":");
            }

            if (parts.length > 0) {
                answer.setGroupId(parts[0]);
            }
            if (parts.length > 1) {
                answer.setArtifactId(parts[1]);
            }
            if (parts.length > 2) {
                // it depends...
                if (parts.length == 3) {
                    answer.setVersion(parts[2]);
                } else if (parts.length == 4) {
                    // packaging type + version
                    answer.setPackaging(parts[2]);
                    answer.setVersion(parts[3]);
                } else if (parts.length == 5) {
                    // packaging type + classifier + version
                    answer.setPackaging(parts[2]);
                    answer.setClassifier(parts[3]);
                    answer.setVersion(parts[4]);
                }
            }
        }

        return answer;
    }

    /**
     * @param  gaecv {@code <groupId>:<artifactId>[:<extension>[:<classifier>]]:<version>}
     * @return       a new {@link MavenGav}
     */
    public static MavenGav parseMavenResolverString(String gaecv) {
        String[] parts = gaecv.split(":");
        switch (parts.length) {
            case 3:
                return MavenGav.fromCoordinates(parts[0], parts[1], parts[2], null, null);
            case 4:
                return MavenGav.fromCoordinates(parts[0], parts[1], parts[3], parts[2], null);
            case 5:
                return MavenGav.fromCoordinates(parts[0], parts[1], parts[4], parts[2], parts[3]);
            default:
                throw new IllegalArgumentException(
                        "Expected <groupId>:<artifactId>[:<extension>[:<classifier>]]:<version>, found :" + gaecv);
        }
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public String getArtifactId() {
        return artifactId;
    }

    public void setArtifactId(String artifactId) {
        this.artifactId = artifactId;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public String getScope() {
        return scope;
    }

    public String getPackaging() {
        return packaging;
    }

    public void setPackaging(String packaging) {
        this.packaging = packaging;
    }

    public String getClassifier() {
        return classifier;
    }

    public void setClassifier(String classifier) {
        this.classifier = classifier;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof MavenGav mavenGav)) {
            return false;
        }

        return groupId.equals(mavenGav.groupId) && artifactId.equals(mavenGav.artifactId)
                && Objects.equals(version, mavenGav.version) && Objects.equals(scope, mavenGav.scope)
                && Objects.equals(packaging, mavenGav.packaging)
                && Objects.equals(classifier, mavenGav.classifier);
    }

    @Override
    public int hashCode() {
        int result = groupId.hashCode();
        result = 31 * result + artifactId.hashCode();
        result = 31 * result + Objects.hashCode(version);
        result = 31 * result + Objects.hashCode(scope);
        result = 31 * result + Objects.hashCode(packaging);
        result = 31 * result + Objects.hashCode(classifier);
        return result;
    }

    /**
     * @return a {@code <groupId>:<artifactId>[:<version>]} {@link String}; note that this representation is not
     *         suitable for Maven Resolver - see {@link #toMavenResolverString()}
     */
    @Override
    public String toString() {
        if (version != null) {
            return groupId + ":" + artifactId + ":" + version;
        } else {
            return groupId + ":" + artifactId;
        }
    }

    /**
     * @return a {@link String} representation {@code <groupId>:<artifactId>[:<extension>[:<classifier>]]:<version>}
     *         suitable for Maven Resolver
     */
    public String toMavenResolverString() {
        StringBuilder result = new StringBuilder()
                .append(groupId)
                .append(':')
                .append(artifactId);
        if (packaging != null && !packaging.isEmpty()) {
            result.append(':').append(packaging);
        }
        if (classifier != null && !classifier.isEmpty()) {
            result.append(':').append(classifier);
        }
        result.append(':').append(Objects.requireNonNull(version, "version"));
        return result.toString();
    }

    public boolean isCompileScope() {
        return this.getScope() == null || "compile".equals(this.getScope());
    }
}
