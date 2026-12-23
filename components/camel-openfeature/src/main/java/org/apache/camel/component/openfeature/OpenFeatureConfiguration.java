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
package org.apache.camel.component.openfeature;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

@UriParams
public class OpenFeatureConfiguration implements Cloneable {

    /**
     * The options that set up the provider of a domain, which all the endpoints of the domain share.
     */
    static final List<String> PROVIDER_OPTIONS
            = List.of("provider", "host", "port", "tls", "certPath", "deadline", "flags", "flagsResource");

    @UriParam(label = "common",
              description = "The flag key of the feature flag to evaluate. The CamelOpenFeatureFlagKey header (or an exchange"
                            + " property of that name) overrides it for a message. One of them must be set.")
    private String flagKey;

    @UriParam(label = "common", defaultValue = "false",
              description = "The default value that the evaluation returns when the flag cannot be evaluated, for example"
                            + " when the flag is not found, has another type, or the provider is not ready; the"
                            + " CamelOpenFeatureErrorCode header then holds the error code. For a boolean evaluation the text"
                            + " is parsed with Boolean.parseBoolean, so any value other than true (ignoring case) is false."
                            + " When no evaluation type is set, true or false (ignoring case) selects a boolean evaluation,"
                            + " and any other value a string evaluation.")
    private String defaultValue = "false";

    @UriParam(label = "common", enums = "boolean,variant,isEnabled",
              description = "The type of flag evaluation, used when the endpoint URI has no evaluationType path: boolean and"
                            + " isEnabled both evaluate a boolean flag (Client.getBooleanDetails), and variant evaluates a"
                            + " string flag (Client.getStringDetails). The CamelOpenFeatureEvaluationType header overrides"
                            + " it. When no type is set, the type follows defaultValue.")
    private String evaluationType;

    @UriParam(label = "producer",
              description = "The name of the exchange property that receives the flag value. When set, the message body is"
                            + " not changed; when not set, the flag value replaces the message body.")
    private String resultProperty;

    @UriParam(label = "common",
              description = "The host name of a remote flagd service, which the flagd provider calls over gRPC for each"
                            + " flag evaluation. Used only when no provider bean is used and neither flags nor flagsResource"
                            + " is set.")
    private String host;

    @UriParam(label = "common", defaultValue = "8013",
              description = "The gRPC port of the remote flagd service set by host.")
    private int port = 8013;

    @UriParam(label = "security", defaultValue = "false",
              description = "Whether the gRPC connection to the remote flagd service set by host uses TLS. When false, the"
                            + " connection is plain text, unless the FLAGD_TLS environment variable enables TLS.")
    private boolean tls;

    @UriParam(label = "security",
              description = "The path of a PEM file with the CA certificates that the TLS connection to the remote flagd"
                            + " service trusts, in place of the default trust store of the JVM. Used only when tls is true; a"
                            + " path to a file that does not exist is ignored.")
    private String certPath;

    @UriParam(label = "common", defaultValue = "500",
              description = "The deadline in milliseconds of the flagd provider. When the endpoint starts, it waits up to"
                            + " twice this time for the provider to be ready (connected to the flagd service, or the flag"
                            + " definitions of flags or flagsResource loaded), and fails to start when it is not. With host,"
                            + " it is also the gRPC deadline of each flag evaluation call. Use a value greater than 0, and a"
                            + " higher value, such as 5000, when the start times out under load.")
    private int deadline = 500;

    @UriParam(label = "common",
              description = "The flag definitions in the flagd JSON format, given inline, for a flagd provider that evaluates"
                            + " the flags in this JVM. The JSON is written to a temporary file that the flagd provider reads"
                            + " in file mode. Used only when no provider bean is used. Cannot be combined with flagsResource,"
                            + " and host is ignored when it is set.")
    private String flags;

    @UriParam(label = "common",
              description = "The location of a file with flag definitions in the flagd JSON format, for a flagd provider that"
                            + " evaluates the flags in this JVM. Any Camel resource location, such as classpath:flags.json or"
                            + " file:/etc/camel/flags.json. A file: location is read by the flagd provider itself, which"
                            + " reloads the file when it changes; other locations are read once when the endpoint starts."
                            + " Used only when no provider bean is used. Cannot be combined with flags, and host is ignored"
                            + " when it is set.")
    private String flagsResource;

    @UriParam(label = "common",
              description = "The name of a FeatureProvider bean in the registry that evaluates the flags (a leading # is"
                            + " optional). When not set, a FeatureProvider bean named flags is used when there is one, and"
                            + " otherwise the endpoint creates a flagd provider from flags, flagsResource or host. The flagd"
                            + " options do not apply to a provider bean. A provider bean, also the bean named flags, belongs to"
                            + " the application: Camel does not shut it down when the component stops. Because of a limitation"
                            + " of the OpenFeature SDK, the events of a provider bean (such as configuration changed or stale)"
                            + " are not forwarded to the OpenFeature API.")
    private String provider;

    @UriParam(label = "common", defaultValue = "false",
              description = "Whether a Map message body is the evaluation context: its entries become the context attributes,"
                            + " and a targetingKey entry the targeting key. A body of another type is ignored. Not used when"
                            + " the CamelOpenFeatureEvaluationContext header (or an exchange property of that name) holds a"
                            + " Map, which takes precedence.")
    private boolean contextFromBody;

    public String getFlagKey() {
        return flagKey;
    }

    /**
     * The flag key of the feature flag to evaluate. The CamelOpenFeatureFlagKey header (or an exchange property of that
     * name) overrides it for a message. One of them must be set.
     */
    public void setFlagKey(String flagKey) {
        this.flagKey = flagKey;
    }

    public String getDefaultValue() {
        return defaultValue;
    }

    /**
     * The default value that the evaluation returns when the flag cannot be evaluated, for example when the flag is not
     * found, has another type, or the provider is not ready; the CamelOpenFeatureErrorCode header then holds the error
     * code. For a boolean evaluation the text is parsed with Boolean.parseBoolean, so any value other than true
     * (ignoring case) is false. When no evaluation type is set, true or false (ignoring case) selects a boolean
     * evaluation, and any other value a string evaluation.
     */
    public void setDefaultValue(String defaultValue) {
        this.defaultValue = defaultValue;
    }

    public String getEvaluationType() {
        return evaluationType;
    }

    /**
     * The type of flag evaluation, used when the endpoint URI has no evaluationType path: boolean and isEnabled both
     * evaluate a boolean flag (Client.getBooleanDetails), and variant evaluates a string flag
     * (Client.getStringDetails). The CamelOpenFeatureEvaluationType header overrides it. When no type is set, the type
     * follows defaultValue.
     */
    public void setEvaluationType(String evaluationType) {
        this.evaluationType = evaluationType;
    }

    public String getResultProperty() {
        return resultProperty;
    }

    /**
     * The name of the exchange property that receives the flag value. When set, the message body is not changed; when
     * not set, the flag value replaces the message body.
     */
    public void setResultProperty(String resultProperty) {
        this.resultProperty = resultProperty;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name of a remote flagd service, which the flagd provider calls over gRPC for each flag evaluation. Used
     * only when no provider bean is used and neither flags nor flagsResource is set.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The gRPC port of the remote flagd service set by host.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public boolean isTls() {
        return tls;
    }

    /**
     * Whether the gRPC connection to the remote flagd service set by host uses TLS. When false, the connection is plain
     * text, unless the FLAGD_TLS environment variable enables TLS.
     */
    public void setTls(boolean tls) {
        this.tls = tls;
    }

    public String getCertPath() {
        return certPath;
    }

    /**
     * The path of a PEM file with the CA certificates that the TLS connection to the remote flagd service trusts, in
     * place of the default trust store of the JVM. Used only when tls is true; a path to a file that does not exist is
     * ignored.
     */
    public void setCertPath(String certPath) {
        this.certPath = certPath;
    }

    public int getDeadline() {
        return deadline;
    }

    /**
     * The deadline in milliseconds of the flagd provider. When the endpoint starts, it waits up to twice this time for
     * the provider to be ready (connected to the flagd service, or the flag definitions of flags or flagsResource
     * loaded), and fails to start when it is not. With host, it is also the gRPC deadline of each flag evaluation call.
     * Use a value greater than 0, and a higher value, such as 5000, when the start times out under load.
     */
    public void setDeadline(int deadline) {
        this.deadline = deadline;
    }

    public String getFlags() {
        return flags;
    }

    /**
     * The flag definitions in the flagd JSON format, given inline, for a flagd provider that evaluates the flags in
     * this JVM. The JSON is written to a temporary file that the flagd provider reads in file mode. Used only when no
     * provider bean is used. Cannot be combined with flagsResource, and host is ignored when it is set.
     */
    public void setFlags(String flags) {
        this.flags = flags;
    }

    public String getFlagsResource() {
        return flagsResource;
    }

    /**
     * The location of a file with flag definitions in the flagd JSON format, for a flagd provider that evaluates the
     * flags in this JVM. Any Camel resource location, such as classpath:flags.json or file:/etc/camel/flags.json. A
     * file: location is read by the flagd provider itself, which reloads the file when it changes; other locations are
     * read once when the endpoint starts. Used only when no provider bean is used. Cannot be combined with flags, and
     * host is ignored when it is set.
     */
    public void setFlagsResource(String flagsResource) {
        this.flagsResource = flagsResource;
    }

    public String getProvider() {
        return provider;
    }

    /**
     * The name of a FeatureProvider bean in the registry that evaluates the flags (a leading # is optional). When not
     * set, a FeatureProvider bean named flags is used when there is one, and otherwise the endpoint creates a flagd
     * provider from flags, flagsResource or host. The flagd options do not apply to a provider bean. A provider bean,
     * also the bean named flags, belongs to the application: Camel does not shut it down when the component stops.
     * Because of a limitation of the OpenFeature SDK, the events of a provider bean (such as configuration changed or
     * stale) are not forwarded to the OpenFeature API.
     */
    public void setProvider(String provider) {
        this.provider = provider;
    }

    public boolean isContextFromBody() {
        return contextFromBody;
    }

    /**
     * Whether a Map message body is the evaluation context: its entries become the context attributes, and a
     * targetingKey entry the targeting key. A body of another type is ignored. Not used when the
     * CamelOpenFeatureEvaluationContext header (or an exchange property of that name) holds a Map, which takes
     * precedence.
     */
    public void setContextFromBody(boolean contextFromBody) {
        this.contextFromBody = contextFromBody;
    }

    public OpenFeatureConfiguration copy() {
        try {
            return (OpenFeatureConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The name of the provider option for an endpoint parameter name (ignoring case), or null when the parameter is not
     * a provider option.
     */
    static String providerOptionName(String parameter) {
        for (String name : PROVIDER_OPTIONS) {
            if (name.toLowerCase(Locale.ROOT).equals(parameter.toLowerCase(Locale.ROOT))) {
                return name;
            }
        }
        return null;
    }

    /**
     * The values of the provider options, in the order of {@link #PROVIDER_OPTIONS}. A value that is not set is null,
     * and the provider bean name has no leading #.
     */
    Map<String, String> providerOptions() {
        Map<String, String> answer = new LinkedHashMap<>();
        answer.put("provider", provider != null && provider.startsWith("#") ? provider.substring(1) : provider);
        answer.put("host", host);
        answer.put("port", String.valueOf(port));
        answer.put("tls", String.valueOf(tls));
        answer.put("certPath", certPath);
        answer.put("deadline", String.valueOf(deadline));
        answer.put("flags", flags);
        answer.put("flagsResource", flagsResource);
        return answer;
    }

    /**
     * Sets the provider options, given with the names and values of {@link #providerOptions()}.
     */
    void applyProviderOptions(Map<String, String> options) {
        for (Map.Entry<String, String> option : options.entrySet()) {
            String value = option.getValue();
            switch (option.getKey()) {
                case "provider" -> provider = value;
                case "host" -> host = value;
                case "port" -> port = Integer.parseInt(value);
                case "tls" -> tls = Boolean.parseBoolean(value);
                case "certPath" -> certPath = value;
                case "deadline" -> deadline = Integer.parseInt(value);
                case "flags" -> flags = value;
                case "flagsResource" -> flagsResource = value;
                default -> throw new IllegalArgumentException("Not a provider option: " + option.getKey());
            }
        }
    }

    void validate() {
        if (flags != null && flagsResource != null) {
            throw new IllegalArgumentException("flags and flagsResource are mutually exclusive");
        }
        if (flagsResource != null && flagsResource.isBlank()) {
            throw new IllegalArgumentException("flagsResource must not be blank");
        }
        if (flags != null && flags.isBlank()) {
            throw new IllegalArgumentException("flags must not be blank");
        }
        if (port <= 0) {
            throw new IllegalArgumentException("port must be positive");
        }
    }
}
