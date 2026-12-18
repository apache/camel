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
package org.apache.camel.component.es;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.Credentials;
import org.apache.http.client.CredentialsProvider;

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
    public Credentials getCredentials(AuthScope authScope) {
        HttpHost origin = authScope != null ? authScope.getOrigin() : null;
        if (isNode(schemes, nodes.get(), origin)) {
            return credentials;
        }
        return null;
    }

    /**
     * Whether the host is one of the nodes: the same scheme, host name (in any case) and port, with a scheme that is
     * one of the given schemes.
     */
    static boolean isNode(Set<String> schemes, Collection<HttpHost> nodes, HttpHost host) {
        if (host == null || nodes == null || !schemes.contains(host.getSchemeName().toLowerCase(Locale.ROOT))) {
            return false;
        }
        for (HttpHost node : nodes) {
            if (sameAuthority(node, host)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ignored: the credentials come from the endpoint configuration only. HttpClient calls this for the user info of a
     * request URI.
     */
    @Override
    public void setCredentials(AuthScope authScope, Credentials credentials) {
        // read-only
    }

    @Override
    public void clear() {
        // read-only
    }

    private static boolean sameAuthority(HttpHost node, HttpHost origin) {
        return node.getSchemeName().equalsIgnoreCase(origin.getSchemeName())
                && node.getHostName().equalsIgnoreCase(origin.getHostName())
                && effectivePort(node) == effectivePort(origin);
    }

    private static int effectivePort(HttpHost host) {
        if (host.getPort() >= 0) {
            return host.getPort();
        }
        return "https".equalsIgnoreCase(host.getSchemeName()) ? 443 : 80;
    }
}
