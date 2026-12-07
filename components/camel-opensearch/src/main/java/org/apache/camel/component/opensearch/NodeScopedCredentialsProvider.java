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
package org.apache.camel.component.opensearch;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.Credentials;
import org.apache.hc.client5.http.auth.CredentialsProvider;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.protocol.HttpContext;

/**
 * Offers the configured credentials only to the nodes of the cluster the client talks to: the configured hosts, and the
 * nodes found by the sniffer when it is enabled. A node matches when the scheme, the host name and the port are the
 * same, the default port of the scheme standing in for a missing one, and when its scheme is one of the schemes of the
 * configured hosts.
 */
final class NodeScopedCredentialsProvider implements CredentialsProvider {

    private final Credentials credentials;
    private final Set<String> schemes;
    private final Supplier<? extends Collection<HttpHost>> nodes;

    /**
     * @param credentials the configured credentials
     * @param schemes     the schemes of the configured hosts, in lower case (see {@link #schemesOf(Collection)})
     * @param nodes       the current nodes of the client
     */
    NodeScopedCredentialsProvider(Credentials credentials, Set<String> schemes,
                                  Supplier<? extends Collection<HttpHost>> nodes) {
        this.credentials = credentials;
        this.schemes = schemes;
        this.nodes = nodes;
    }

    /**
     * The schemes of the given hosts, in lower case.
     */
    static Set<String> schemesOf(Collection<HttpHost> hosts) {
        return hosts.stream().map(host -> host.getSchemeName().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Credentials getCredentials(AuthScope authScope, HttpContext context) {
        if (authScope != null
                && isNode(schemes, nodes.get(), authScope.getProtocol(), authScope.getHost(), authScope.getPort())) {
            return credentials;
        }
        return null;
    }

    /**
     * Whether the scheme, host name (in any case) and port are those of one of the nodes, with a scheme that is one of
     * the given schemes.
     */
    static boolean isNode(Set<String> schemes, Collection<HttpHost> nodes, String scheme, String host, int port) {
        if (nodes == null || scheme == null || host == null || !schemes.contains(scheme.toLowerCase(Locale.ROOT))) {
            return false;
        }
        for (HttpHost node : nodes) {
            if (node.getSchemeName().equalsIgnoreCase(scheme)
                    && node.getHostName().equalsIgnoreCase(host)
                    && effectivePort(node.getSchemeName(), node.getPort()) == effectivePort(scheme, port)) {
                return true;
            }
        }
        return false;
    }

    private static int effectivePort(String scheme, int port) {
        if (port >= 0) {
            return port;
        }
        return "https".equalsIgnoreCase(scheme) ? 443 : 80;
    }
}
