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
package org.apache.camel.component.huaweicloud.obs;

import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;

/**
 * Verifies that the server certificate matches the host that the OBS client connected to.
 * <p/>
 * The OBS SDK installs this verifier on its HTTP client only when strict host name verification is enabled (see
 * {@link OBSEndpoint#buildObsConfiguration()}); without it, the SDK's strict path falls back to a verifier that rejects
 * every connection. The match is made against the certificate's subject alternative names (dNSName and iPAddress), with
 * a single leftmost wildcard label, as the TLS clients do; the common name is not consulted.
 */
final class ObsHostNameVerifier implements HostnameVerifier {

    static final ObsHostNameVerifier INSTANCE = new ObsHostNameVerifier();

    private ObsHostNameVerifier() {
    }

    @Override
    public boolean verify(String hostname, SSLSession session) {
        try {
            if (session.getPeerCertificates().length == 0
                    || !(session.getPeerCertificates()[0] instanceof X509Certificate cert)) {
                return false;
            }
            return matches(hostname, cert);
        } catch (SSLPeerUnverifiedException e) {
            return false;
        }
    }

    /**
     * Whether {@code hostname} matches a subject alternative name of {@code cert}. An IP literal is matched against the
     * iPAddress names, any other host against the dNSName names, with a single leftmost {@code *} label. The common
     * name is ignored, and a wildcard that would cover a whole top-level domain (such as {@code *.com}) is not
     * accepted.
     */
    static boolean matches(String hostname, X509Certificate cert) {
        if (hostname == null || hostname.isBlank() || cert == null) {
            return false;
        }
        String host = hostname.trim().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        boolean ip = isIpLiteral(host);
        Collection<List<?>> names;
        try {
            names = cert.getSubjectAlternativeNames();
        } catch (CertificateParsingException e) {
            return false;
        }
        if (names == null) {
            return false;
        }
        for (List<?> name : names) {
            if (name.size() < 2 || !(name.get(0) instanceof Integer type) || !(name.get(1) instanceof String value)) {
                continue;
            }
            if (ip && type == 7 && host.equals(value.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
            if (!ip && type == 2 && matchesDnsName(host, value.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesDnsName(String host, String pattern) {
        if (pattern.isEmpty()) {
            return false;
        }
        if (!pattern.startsWith("*.")) {
            return host.equals(pattern);
        }
        // a wildcard matches exactly one leftmost label, and never a bare top-level domain such as *.com
        String suffix = pattern.substring(1);
        if (suffix.indexOf('.', 1) < 0) {
            return false;
        }
        if (!host.endsWith(suffix)) {
            return false;
        }
        String label = host.substring(0, host.length() - suffix.length());
        return !label.isEmpty() && label.indexOf('.') < 0;
    }

    private static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true;
        }
        // an IPv4 literal is four dot-separated decimal octets; a host name always has a non-digit label
        return host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
    }
}
